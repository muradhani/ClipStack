<!--
  IMPORTANT - BEFORE PUBLISHING:
  Replace every [BRACKETED] placeholder below, especially the contact email.
  Google Play requires a publicly reachable privacy policy URL on the store
  listing, and the answers here must match your Data Safety declaration.

  This draft was written from what the code actually does, not from a
  boilerplate template. It is not legal advice - have it reviewed before you
  publish.
-->

# ClipStack Privacy Policy

**Last updated: 1 September 2026**

ClipStack ("the app", "we", "us") is a video editing app for Android. This
policy explains exactly what data the app handles, what leaves your device, and
what does not.

The short version: **ClipStack has no accounts, no analytics, and no
advertising. Your videos and projects stay on your device.** The only time your
content leaves your phone is if you explicitly choose the AI captioning option.

---

## 1. Information we do **not** collect

We want to be specific about this, because it is unusual:

- **No user accounts.** There is no sign-up, sign-in, email, or password.
- **No analytics or tracking.** The app contains no analytics, telemetry,
  attribution, or advertising SDKs of any kind.
- **No device or advertising identifiers.** We do not read your Android ID,
  advertising ID, IMEI, MAC address, or any other persistent identifier.
- **No contacts, location, camera, or microphone access.** The app does not
  request these permissions.
- **No personal profile.** We do not build a profile of you and we do not sell,
  rent, or share data with data brokers.

## 2. Information stored on your device

All of the following stays on your device and is never transmitted to us:

| Data | Where it lives | Why |
| --- | --- | --- |
| Your videos and edits | App storage on your device | So you can resume a project |
| Project metadata (titles, trim points, layout, caption text) | App storage | Same |
| App settings (theme, export preferences) | App storage | To remember your choices |
| Downloaded gameplay clips and speech models | App storage | So they work offline |
| Crash logs | App storage | To help diagnose a crash |

**Crash logs are written locally only and are never uploaded.** They exist so
that a crash can be investigated if you choose to send one to us yourself.

We do not have a server, and we cannot see any of the above.

## 3. When data leaves your device

There are four cases, and only the first involves your content.

### 3.1 AI captioning (opt-in, per use)

ClipStack can generate captions in two ways:

- **On-device speech recognition (default).** Captions are produced entirely on
  your phone using a downloaded Vosk speech model. **Your audio never leaves the
  device.**
- **AI captioning.** If — and only if — you specifically select the AI
  captioning option for a video, ClipStack extracts the **audio track** of that
  video and sends it to the **Google Gemini API** to be transcribed. The
  returned text becomes your captions.

  What is sent: the audio of that one video, as an audio file. Nothing else —
  no identifiers, no account, no other files, and not the video picture.

  Google processes this data as an independent provider under its own terms.
  See Google's [Privacy Policy](https://policies.google.com/privacy) and
  [Gemini API Additional Terms](https://ai.google.dev/gemini-api/terms).
  **Do not use AI captioning on recordings that contain confidential or
  sensitive speech.** Choose an on-device language instead — it works offline
  and sends nothing.

### 3.2 Speech model downloads

The first time you use on-device captioning in a given language, the app
downloads that language model from **alphacephei.com** (the Vosk project). This
is an ordinary file download. No information about you or your videos is sent;
as with any web request, that server can see your IP address.

### 3.3 Stock gameplay clips

When you browse or download background gameplay footage, the app requests it
from the **Pixabay API and CDN** (`pixabay.com`). Only your search terms and the
clip you pick are involved. Your own videos are never uploaded. As with any web
request, Pixabay can see your IP address. See
[Pixabay's Privacy Policy](https://pixabay.com/service/privacy/).

### 3.4 Purchases

If you buy ClipStack Pro, the transaction is handled entirely by **Google Play
Billing**. We never see or receive your payment details. The app only receives a
yes/no answer about whether the purchase is active. See Google's
[Privacy Policy](https://policies.google.com/privacy).

## 4. Permissions and why they are needed

| Permission | Why |
| --- | --- |
| `READ_MEDIA_VIDEO` / `READ_EXTERNAL_STORAGE` | To let you pick videos from your gallery to edit. The app reads only the files you choose. |
| `INTERNET` | For the four cases in section 3 only. |
| `FOREGROUND_SERVICE` (and media-processing / data-sync types) | So video export and captioning keep running when you switch apps. |
| `POST_NOTIFICATIONS` | To show export progress and tell you when a video is ready. |

The app does **not** request camera, microphone, location, or contacts access.

## 5. Backups

If you have Android Backup enabled, your **project list** is included in your
Google account backup so you do not lose your work when changing phones. Your
video files, downloaded clips, and speech models are excluded. This backup is
handled by Android and Google, not by us.

## 6. Children's privacy

ClipStack is not directed at children under 13, and we do not knowingly collect
personal information from children. Because the app has no accounts and collects
no personal data, there is nothing for us to delete — but note that AI
captioning sends audio to Google, so we recommend supervision for younger users.

## 7. Data retention and deletion

Because your data lives on your device, **you are in control**:

- Delete an individual project from within the app.
- Clear the app's storage in Android Settings to remove everything, including
  downloaded models and clips.
- Uninstalling ClipStack removes all app data from your device.

Audio sent for AI captioning is retained and deleted according to Google's
policies for the Gemini API, linked in section 3.1. We hold no copy.

## 8. Security

Data stored by the app lives in Android's private per-app storage, which other
apps cannot read. All network requests use HTTPS.

## 9. Changes to this policy

If this policy changes, we will update the "Last updated" date above and publish
the new version at this same address. Material changes will be noted in the app's
release notes.

## 10. Contact

Questions about this policy or about your data:

**[YOUR CONTACT EMAIL]**

[BRACKETED: your name or company, and country of establishment]
