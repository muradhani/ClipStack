package com.example.clipstack.data

import android.app.Activity
import android.content.Context
import android.util.Log
import com.android.billingclient.api.AcknowledgePurchaseParams
import com.android.billingclient.api.BillingClient
import com.android.billingclient.api.BillingClientStateListener
import com.android.billingclient.api.BillingFlowParams
import com.android.billingclient.api.BillingResult
import com.android.billingclient.api.PendingPurchasesParams
import com.android.billingclient.api.ProductDetails
import com.android.billingclient.api.Purchase
import com.android.billingclient.api.QueryProductDetailsParams
import com.android.billingclient.api.QueryPurchasesParams
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.lang.ref.WeakReference

/**
 * Wraps Google Play Billing for the one-time "ClipStack Pro" unlock.
 *
 * Entitlement is mirrored into [SettingsRepository.isProUser] so the rest of the
 * app can observe Pro status without depending on the billing library.
 */
class BillingManager(
    context: Context,
    private val settingsRepository: SettingsRepository
) {

    private val appContext: Context = context.applicationContext
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /** Localized price of the Pro product, or null until Play responds. */
    private val _proPrice = MutableStateFlow<String?>(null)
    val proPrice: StateFlow<String?> = _proPrice.asStateFlow()

    /** Last user-facing billing message (error or restore result), or null. Call [clearError] after showing it. */
    private val _billingError = MutableStateFlow<String?>(null)
    val billingError: StateFlow<String?> = _billingError.asStateFlow()

    private var proProductDetails: ProductDetails? = null

    @Volatile
    private var reconnectAttempts = 0
    /**
     * Held only while a purchase was requested before product details finished
     * loading. Weak so a rotated/destroyed Activity is never leaked.
     */
    private var pendingActivity: WeakReference<Activity>? = null

    private val billingClient: BillingClient = BillingClient.newBuilder(appContext)
        .setListener { billingResult, purchases -> onPurchasesUpdated(billingResult, purchases) }
        .enablePendingPurchases(
            PendingPurchasesParams.newBuilder()
                .enableOneTimeProducts()
                .build()
        )
        .build()

    init {
        connect()
    }

    // region Connection

    private fun connect() {
        if (billingClient.isReady) return
        runCatching {
            billingClient.startConnection(object : BillingClientStateListener {
                override fun onBillingSetupFinished(billingResult: BillingResult) {
                    if (billingResult.responseCode == BillingClient.BillingResponseCode.OK) {
                        reconnectAttempts = 0
                        queryProProduct()
                        restorePurchases()
                    } else {
                        Log.w(TAG, "Billing setup failed: ${billingResult.debugMessage}")
                        failPendingPurchase("Play Store billing unavailable")
                    }
                }

                override fun onBillingServiceDisconnected() {
                    Log.w(TAG, "Billing service disconnected")
                    scheduleReconnect()
                }
            })
        }.onFailure { e ->
            Log.e(TAG, "Unable to start billing connection", e)
        }
    }

    /**
     * Play can drop the connection at any time (e.g. the Play Store app is
     * updated). Without a retry, Pro status and purchases would stay broken
     * until the process restarts.
     */
    private fun scheduleReconnect() {
        if (reconnectAttempts >= MAX_RECONNECT_ATTEMPTS) return
        val delayMs = (RECONNECT_BASE_DELAY_MS shl reconnectAttempts).coerceAtMost(RECONNECT_MAX_DELAY_MS)
        reconnectAttempts++
        scope.launch {
            delay(delayMs)
            connect()
        }
    }

    // endregion

    // region Public API

    /**
     * Launches the Play purchase flow for ClipStack Pro.
     *
     * Safe to call at any time: if the product details are not loaded yet the
     * request is queued and the flow starts as soon as Play responds.
     */
    fun purchasePro(activity: Activity) {
        val details = proProductDetails
        if (details != null && billingClient.isReady) {
            launchBillingFlow(activity, details)
            return
        }

        pendingActivity = WeakReference(activity)
        if (billingClient.isReady) queryProProduct() else connect()
    }

    /**
     * Re-syncs entitlement from Play (e.g. after reinstall or on a new device).
     *
     * When [userInitiated] the result is always reported through [billingError]
     * so the Restore button gives feedback instead of silently doing nothing.
     */
    fun restorePurchases(userInitiated: Boolean = false) {
        if (!billingClient.isReady) {
            if (userInitiated) _billingError.value = "Play Store billing unavailable. Please try again."
            connect()
            return
        }
        val params = QueryPurchasesParams.newBuilder()
            .setProductType(BillingClient.ProductType.INAPP)
            .build()

        billingClient.queryPurchasesAsync(params) { billingResult, purchases ->
            if (billingResult.responseCode == BillingClient.BillingResponseCode.OK) {
                val owned = purchases.any { purchase ->
                    purchase.products.contains(PRO_PRODUCT_ID) &&
                        purchase.purchaseState == Purchase.PurchaseState.PURCHASED
                }
                if (owned) {
                    purchases.forEach { handlePurchase(it) }
                    if (userInitiated) _billingError.value = "Pro restored"
                } else {
                    setProUser(false)
                    if (userInitiated) _billingError.value = "No previous purchase found"
                }
            } else {
                Log.w(TAG, "queryPurchases failed: ${billingResult.debugMessage}")
                if (userInitiated) _billingError.value = "Could not restore purchases. Please try again."
            }
        }
    }

    fun clearError() {
        _billingError.value = null
    }

    /** Releases the Play connection. Call from Application/process teardown. */
    fun release() {
        pendingActivity = null
        runCatching { billingClient.endConnection() }
    }

    // endregion

    // region Internals

    private fun queryProProduct() {
        val params = QueryProductDetailsParams.newBuilder()
            .setProductList(
                listOf(
                    QueryProductDetailsParams.Product.newBuilder()
                        .setProductId(PRO_PRODUCT_ID)
                        .setProductType(BillingClient.ProductType.INAPP)
                        .build()
                )
            )
            .build()

        billingClient.queryProductDetailsAsync(params) { billingResult, productDetailsList ->
            if (billingResult.responseCode != BillingClient.BillingResponseCode.OK) {
                Log.w(TAG, "queryProductDetails failed: ${billingResult.debugMessage}")
                failPendingPurchase("Could not load the Pro upgrade. Please try again.")
                return@queryProductDetailsAsync
            }

            val details = productDetailsList.firstOrNull { it.productId == PRO_PRODUCT_ID }
            if (details == null) {
                Log.w(TAG, "Product '$PRO_PRODUCT_ID' not found in Play Console")
                failPendingPurchase("The Pro upgrade is not available right now.")
                return@queryProductDetailsAsync
            }

            proProductDetails = details
            _proPrice.value = details.oneTimePurchaseOfferDetails?.formattedPrice

            // A purchase was requested while details were still loading.
            pendingActivity?.get()?.let { activity ->
                pendingActivity = null
                if (!activity.isFinishing && !activity.isDestroyed) {
                    launchBillingFlow(activity, details)
                }
            }
        }
    }

    private fun launchBillingFlow(activity: Activity, details: ProductDetails) {
        val flowParams = BillingFlowParams.newBuilder()
            .setProductDetailsParamsList(
                listOf(
                    BillingFlowParams.ProductDetailsParams.newBuilder()
                        .setProductDetails(details)
                        .build()
                )
            )
            .build()

        val result = billingClient.launchBillingFlow(activity, flowParams)
        if (result.responseCode != BillingClient.BillingResponseCode.OK) {
            Log.w(TAG, "launchBillingFlow failed: ${result.debugMessage}")
            _billingError.value = "Could not start the purchase. Please try again."
        }
    }

    private fun onPurchasesUpdated(billingResult: BillingResult, purchases: List<Purchase>?) {
        when (billingResult.responseCode) {
            BillingClient.BillingResponseCode.OK -> {
                purchases?.forEach { handlePurchase(it) }
            }

            BillingClient.BillingResponseCode.USER_CANCELED -> {
                // User backed out — not an error worth surfacing.
            }

            BillingClient.BillingResponseCode.ITEM_ALREADY_OWNED -> {
                setProUser(true)
            }

            else -> {
                Log.w(TAG, "Purchase failed: ${billingResult.debugMessage}")
                _billingError.value = "Purchase failed. Please try again."
            }
        }
    }

    private fun handlePurchase(purchase: Purchase) {
        if (!purchase.products.contains(PRO_PRODUCT_ID)) return
        if (purchase.purchaseState != Purchase.PurchaseState.PURCHASED) return

        setProUser(true)

        if (!purchase.isAcknowledged) {
            val params = AcknowledgePurchaseParams.newBuilder()
                .setPurchaseToken(purchase.purchaseToken)
                .build()
            billingClient.acknowledgePurchase(params) { result ->
                if (result.responseCode != BillingClient.BillingResponseCode.OK) {
                    Log.w(TAG, "acknowledgePurchase failed: ${result.debugMessage}")
                }
            }
        }
    }

    private fun setProUser(isPro: Boolean) {
        scope.launch {
            runCatching { settingsRepository.setProUser(isPro) }
                .onFailure { Log.e(TAG, "Failed to persist Pro status", it) }
        }
    }

    private fun failPendingPurchase(message: String) {
        if (pendingActivity?.get() != null) {
            _billingError.value = message
        }
        pendingActivity = null
    }

    // endregion

    companion object {
        private const val TAG = "BillingManager"

        /** Product ID of the one-time Pro unlock as configured in the Play Console. */
        const val PRO_PRODUCT_ID = "clipstack_pro_unlock"

        private const val MAX_RECONNECT_ATTEMPTS = 5
        private const val RECONNECT_BASE_DELAY_MS = 1_000L
        private const val RECONNECT_MAX_DELAY_MS = 30_000L
    }
}





