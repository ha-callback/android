<p align="center">
  <img src="docs/readme-icon.svg" alt="Callback app icon" width="240">
</p>

<h1 align="center">Callback for Android</h1>

<p align="center">
  <a href="https://github.com/ha-callback/android/actions/workflows/build.yml"><img src="https://github.com/ha-callback/android/actions/workflows/build.yml/badge.svg?branch=main" alt="Build and test"></a>
  <a href="https://github.com/ha-callback/android/actions/workflows/build.yml"><img src="https://img.shields.io/endpoint?url=https%3A%2F%2Fraw.githubusercontent.com%2Fha-callback%2Fandroid%2Fbadges%2Fcoverage.json" alt="Coverage"></a>
  <a href="https://github.com/ha-callback/android/actions/workflows/release.yml"><img src="https://github.com/ha-callback/android/actions/workflows/release.yml/badge.svg" alt="Release to Google Play"></a>
  <a href="https://github.com/ha-callback/android/releases/latest"><img src="https://img.shields.io/github/v/release/ha-callback/android?label=version" alt="Latest version"></a>
  <img src="https://img.shields.io/badge/Android-9%2B-3ddc84?logo=android&logoColor=white" alt="Android 9+">
  <a href="LICENSE"><img src="https://img.shields.io/github/license/ha-callback/android" alt="MIT licence"></a>
</p>

The Android app for [Callback](https://github.com/ha-callback/integration):
Home Assistant calls you, speaks, and listens to your answer.

Kotlin, Jetpack Compose and Material 3. Android 9 (API 28) or newer.

- **Ringing**: an FCM high-priority data message from the relay shows a
  full-screen incoming-call screen (`CallStyle` notification). The call is also
  registered with Android Telecom through `androidx.core:core-telecom`, so
  Bluetooth headsets, cars and watches can answer and hang up, and other calls are
  handled correctly.
- **Call screen**: laid out like the iOS app's, with a timer, whether Home
  Assistant is listening or speaking, what's been said, and a bar under the
  line being read out. When it's your turn the phone beeps and vibrates.
- **Audio**: `VOICE_COMMUNICATION` microphone with echo cancellation and noise
  suppression, 16 kHz mono PCM both ways over the call WebSocket. Earpiece by
  default, with a speaker toggle.
- **Sign-in**: Home Assistant's own login page (with two-factor). The session
  is stored encrypted with an Android Keystore key.
- Connects to Home Assistant while ringing, so the ringing stops ("answered
  elsewhere") when another device answers first.
- **Debug log**: what's said on calls isn't logged, only how long each line
  was, unless you turn on **Full logging** in Settings > Debug for 30 minutes.
- **Calls tab**: the last 100 calls with what was said (calls where you
  said nothing aren't kept), stored on the phone
  encrypted with AES-256-GCM (key in the Android Keystore). With **Save call
  audio** on (the default), each line's audio is kept too, as AAC encrypted
  with the same key. Tap a line to hear it again. Recordings are deleted with
  their call. Swipe a call to the left to delete it, or use **Clear** to
  delete them all.
- **Call log**: with **Show calls in call log** on (the default, Android 11+),
  calls with Home Assistant also appear in the Phone app. Samsung's Phone
  app only lists other apps' calls from One UI 9 (Android 17), so on older
  Samsung phones the switch is off and marked **Unsupported**.

Implements the integration's protocol spec (`spec/openapi.yaml` and
`spec/asyncapi.yaml` in ha-callback/integration) and the relay API (ha-callback/relay).

## Build

1. The application id is `com.sushant.ha_callback`. For your own build, put
   yours in `local.properties` (not committed), e.g.
   `applicationId=com.yourname.callback`. The push relay comes from Home
   Assistant (Callback > Reconfigure); `RELAY_URL` in `app/build.gradle.kts`
   is only a fallback for when it sends none, empty by default.
2. Firebase console → add an Android app with that package name → download
   `google-services.json` over the placeholder in `app/`, and keep it out of
   commits:

   ```bash
   git update-index --skip-worktree app/google-services.json
   ```

   With the placeholder the app builds and signs in, but can't receive calls,
   and Firebase Crashlytics, Analytics (active users, crash-free stats;
   without the advertising ID) and Remote Config stay off.
   Release builds upload their R8 mapping to Crashlytics. To check crash
   reports end to end, use Settings > Debug > Test crash reporting, then
   open the app again.

   Remote Config parameters:

   | Key | Type | Effect |
   | --- | --- | --- |
   | `relay_outage` | Boolean | `true`: a dialog when the app opens ("Calls may not ring"), a badge on the Settings tab and the same message at the top of it. Open apps pick up changes within seconds. |
3. Build:

```bash
./gradlew assembleDebug
```

```bash
./gradlew lintDebug
```

## Permissions the user grants

The home screen walks through these:

- **Notifications** (Android 13+)
- **Full-screen calls** (Android 14+; *Settings → Apps → Special app access*)
- **Microphone**
- If calls don't ring on some brands (Xiaomi, Huawei, OnePlus...), set the
  app's battery usage to **Unrestricted**.

## Releases

Pushing a tag like `v1.0.1` builds a signed bundle and uploads it to Google
Play's Internal testing track (`.github/workflows/release.yml`); Actions >
Release to Google Play uploads to other testing tracks. It needs the upload
key and a Play service account as repository secrets: see
[docs/play-console-guide.md](docs/play-console-guide.md).

## Google Play checklist

- **Full-screen intent**: declare the calling use case in Play Console
  (*App content → Full-screen intent*). Calling apps are allowed it.
- **Foreground service types**: declare `phoneCall` and `microphone` with a
  short video of a call (*App content → Foreground service permissions*).
- **Review needs a working server**: give reviewers a demo Home Assistant instance with the
  integration installed and a test user.
- **Privacy**: the Data safety form and privacy policy must say that the relay
  receives the FCM token and IP address. Audio never touches your servers;
  saved call audio stays encrypted on the phone.
- **Name and branding**: Home Assistant is a trademark of the Open Home
  Foundation. Don't present the app as official.
- Replace the placeholder icon in `res/drawable/ic_launcher.xml`.

## License

[MIT](LICENSE)
