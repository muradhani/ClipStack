package com.example.clipstack

import android.app.Application
import com.example.clipstack.core.renderer.CompositionEngine
import com.example.clipstack.core.renderer.EditorEngine
import com.example.clipstack.core.renderer.VideoEngine
import com.example.clipstack.data.BillingManager
import com.example.clipstack.data.ProjectRepository
import com.example.clipstack.data.SettingsRepository
import com.example.clipstack.feature.export.ExportViewModel
import org.koin.android.ext.koin.androidApplication
import org.koin.android.ext.koin.androidContext
import org.koin.core.context.startKoin
import org.koin.dsl.module

val appModule = module {
    // Use CompositionEngine for multi-track rendering
    single { CompositionEngine(get()) }
    single<VideoEngine> { get<CompositionEngine>() }
    single<EditorEngine> { get<CompositionEngine>() }

    single { ProjectRepository(get()) }
    single { SettingsRepository(get()) }
    single { BillingManager(androidContext(), get()) }
    factory { ProjectSessionCoordinator(get(), get(), androidApplication().contentResolver) }

    factory { ExportViewModel(androidApplication(), get(), get(), get()) }
}

class ClipStackApp : Application() {
    override fun onCreate() {
        super.onCreate()
        // Installed first so failures during startup are captured too.
        CrashReporter.install(this)
        startKoin {
            androidContext(this@ClipStackApp)
            modules(appModule)
        }
    }
}
