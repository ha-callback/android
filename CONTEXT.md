# CONTEXT: android

Handoff notes for picking this project up in a new session. Read this first,
then `README.md`. The other repos have their own `CONTEXT.md`.

## The project

**Callback for Home Assistant**: Home Assistant phones you. It rings the phone
like a real call (CallKit on Apple, Telecom on Android), speaks with Home
Assistant's text-to-speech, listens with its speech-to-text, and acts on the
answer. It can call one phone, several, or all paired phones.

Four repos in the GitHub org `ha-callback`, all MIT:

| Repo | What | Stack |
| --- | --- | --- |
| `integration` | Home Assistant custom integration, domain `callback` | Python 3.14, Home Assistant 2026.12+ |
| `ios` | One universal app: iPhone, iPad, Apple Vision Pro, plus a native macOS app (not Catalyst) | Swift / SwiftUI, XcodeGen |
| `android` | Android app | Kotlin / Jetpack Compose |
| `relay` | Stateless push relay, so the publisher's APNs/Firebase keys never ship in the apps | Python 3.13, aiohttp, Docker |

The apps are distributed through the App Store and Google Play; the integration
through Home Assistant's Marketplace (core 2026.12, the successor to HACS, which
still reads `hacs.json` and the `hacs/default` catalog).

Brand: "Callback for Home Assistant". URL scheme: `hacallback://`. The
application id is `com.sushant.ha_callback`.

### How a call works

1. An automation runs `callback.announce`, `callback.ask_question` or
   `callback.start_conversation` (shown in the UI as "Call and ask a question
   (AI)"), or the standard `assist_satellite.*` actions on a phone's satellite
   entity.
2. The integration asks the relay to ring the phone: APNs VoIP push (iOS,
   iPadOS, visionOS), APNs time-sensitive alert (macOS), or FCM high-priority
   data message (Android). Relay tokens are the push token AES-GCM-encrypted
   with the relay's secret, so the relay has no database.
3. The phone rings, and connects a WebSocket to
   `/api/callback/calls/{call_id}/ws` on Home Assistant as soon as it rings
   (so other phones can be told "answered elsewhere").
4. On that socket, server to app: `audio_start`, binary 16 kHz 16-bit mono
   PCM (streamed as it's synthesized), `audio_end`, `tone`, `play_url`,
   `listen{tone}`, `stop_listening`, `stream_mic{enabled}`, `stop_playback`,
   `transcript`, `hangup`, `cancel`. App to server: `ringing`, `ready`,
   `played`, `decline{reason}`, `hangup`, `log{message}`, binary microphone
   audio.
5. Barge-in: with `stream_mic` the app streams its mic for the whole call
   (with echo cancellation). Home Assistant runs its micro VAD while audio
   plays. When the caller talks over it, it sends `stop_playback` and starts
   the caller's turn with a 0.6 s pre-roll, then `listen` with `tone: false`.
   Sensitivity is an integration option (1–5, default 2).
6. Audio never goes through the relay.

The protocol is specified in the integration repo: `spec/openapi.yaml` (HTTP)
and `spec/asyncapi.yaml` (WebSocket). `tests/test_spec_contract.py` checks the
code against them. Keep the spec, the integration and both apps in step.

Sign-in: **OAuth** with Home Assistant's own login page (IndieAuth
`client_id` = the Home Assistant origin + `/`, `redirect_uri` =
`<origin>/api/callback/oauth/redirect`, which forwards to
`hacallback://auth-callback`, PKCE S256). QR pairing was removed (integration
0.18, both apps).

### Working conventions

- Commit and push straight to `main` (no PRs so far). CI runs on every push;
  check it went green.
- Don't add model names to commits or code. Commits end with a
  `Co-Authored-By:` trailer.
- Bump the integration's `manifest.json` version for user-visible changes.
- Home Assistant APIs move fast. Check against the installed 2026.12 source,
  not memory (e.g. `async_accept_pipeline_from_satellite(..., context=...)`,
  `helpers.target`, object selector `fields`).

## This repo

Kotlin and Jetpack Compose. minSdk 28, target/compileSdk 36. The application
id is `com.sushant.ha_callback` (committed in `app/build.gradle.kts`).

```bash
./gradlew assembleDebug lintDebug testDebugUnitTest
```

CI (`.github/workflows/build.yml`) runs that on JDK 21.

Coverage: the JetBrains Kover plugin (`kover` in `gradle/libs.versions.toml`,
configured in `app/build.gradle.kts`, which leaves out generated BuildConfig,
R and Compose `ComposableSingletons*` classes). `./gradlew testDebugUnitTest
koverXmlReportDebug` writes `app/build/reports/kover/reportDebug.xml`
(JaCoCo format). CI runs it too, puts the line coverage in the job summary
and, on pushes to `main`, force-pushes `coverage.json` (a shields.io endpoint
file) to the `badges` branch, which the README badge reads. No outside
service. Line coverage was 22% when this was set up (2026-12-21).

Releases: `.github/workflows/release.yml` builds `bundleRelease` and uploads
it to Google Play with `r0adkll/upload-google-play` (pinned to the v1.1.5
commit), on a `v*` tag (Internal testing; the tag must match `versionName`)
or by hand (internal, alpha or beta; completed or draft). Signing uses the
upload key from the environment (`UPLOAD_KEYSTORE_FILE`, `_PASSWORD`,
`UPLOAD_KEY_ALIAS`, `UPLOAD_KEY_PASSWORD` in `app/build.gradle.kts`; CI
writes the keystore from `UPLOAD_KEYSTORE_BASE64`); without them release
builds are unsigned. Google holds the app signing key (Play App Signing).
`versionCode` comes from `VERSION_CODE` (CI: 100 + run number; hand
uploads stay below 100), default 1. Release notes:
`distribution/whatsnew/whatsnew-en-GB`. Setup of the service account and
secrets: `docs/play-console-guide.md`. The Firebase step of both workflows
is `scripts/ci_firebase_config.sh` (`--require` for releases).

Gradle is 9.5.1 so it runs on Java 25 (Android Studio's bundled JBR is 25;
Gradle 8.14 stops at 24). Don't go past 9.5 while the Android Gradle plugin
is 8.x: Gradle 9.6 removed an internal API it uses. Moving to AGP 9 lifts
that, and clears the "multi-string notation" deprecation warnings (from
AGP, not our scripts) before Gradle 10.

Firebase: push (FCM), crash reports (Crashlytics), Analytics (no advertising
ID: the AD_ID and ad-services permissions are removed in the manifest),
no Performance Monitoring, and Remote Config (`status/RemoteFlags.kt`
-> `status/ServiceStatus.kt`: `relay_outage` shows a dialog on launch, a
badge on the Settings tab and a banner at the top of it; real-time updates). Settings >
Debug > "Test crash reporting" crashes on purpose. `app/google-services.json`
in git is a placeholder (package `com.example.hacallback`, `YOUR_API_KEY`);
the user's real one sits on top locally with `git update-index
--skip-worktree`, so never stage it. With the placeholder, Crashlytics,
Analytics collection, Remote Config and the release mapping
upload are off (`hasFirebase` in `app/build.gradle.kts`, also
`BuildConfig.FIREBASE`). The application id is `com.sushant.ha_callback`; an `applicationId` in
`local.properties` overrides it for someone else's build. The namespace (and
the Kotlin packages) stay `com.example.hacallback`. The committed placeholder
still says package `com.example.hacallback`, so a build with it and the default
id (CI without the secret, e.g. forks) fails until its package_name is
changed. Android CI (`scripts/ci_firebase_config.sh`, from both workflows) writes the
real `app/google-services.json` from the repository secret
`GOOGLE_SERVICES_JSON` (base64 of the file), checks it's JSON with
package_name `com.sushant.ha_callback` and not the placeholder, and fails with
a clear error otherwise. Set it with `base64 < app/google-services.json | gh
secret set GOOGLE_SERVICES_JSON --repo ha-callback/android`.

Push, like iOS: when Home Assistant gives a `relay_url` the app registers
with the relay (`push_url` + `relay_token`); otherwise it sends its raw
`fcm_token` and Home Assistant sends FCM itself with the user's Firebase
service account (integration 0.14.0+, own-build mode). Confirmed working on
the user's Samsung (2026-12-08).

```
CallbackApp, MainActivity, CallActivity (lock-screen call UI)
auth/   HaClient (register, relay), LoginApi (token exchange, server
        check), ServerAddress (https-then-http candidates, find), OAuthRequest
        (PKCE), Registration (status text, Retry), HomeStore (the homes this
        phone is signed in to, encrypted in prefs under "homes"; a single
        "session" from before homes is moved into the first home), Http.
        Each Home has the HA session, Home Assistant's instance id (`homeId`,
        pushes carry it as `home_id`), its name, this phone's name and entity
        id there, and the user signed in as. Every HaClient call names its
        home (local id); HaClient.findHome picks an incoming call's home by
        `home_id`, the only home, or by asking each home (`hasCall`: a plain
        GET of the call's socket, 404 = not this home) for pushes from relays
        that drop `home_id`. CallManager keeps that lookup as a Deferred, so
        the call rings at once and connects once its home is known.
debug/  DebugLog (rolling log: logcat + files/callback-debug.log; shared from
        Settings > Debug through a FileProvider), DebugLogBuffer (testable core),
        FullLogging (transcripts are logged as their length unless "Full
        logging for 30 minutes" is on in Debug; end time in prefs "debug")
call/   CallManager (Telecom; incoming, and "Call home" outgoing; the call log
        setting), CallHistory (Calls tab: last 100 calls where the user said
        something, as on iOS; saved through
        CallHistoryStore; line audio through CallAudioStore once the call
        ends; CallSettings), CallStorage (AesGcmSealer with an Android Keystore
        key "call_history", FileCallHistoryStore: files/call-history.sealed,
        FileCallAudioStore: files/call-audio/<line id>.sealed, RecordedAudio),
        SavedAudio (PrefsCallSettings, AacEncoder: MediaCodec AAC-LC in an
        .m4a via a temp file in cacheDir, ClipPlayer: MediaPlayer from memory,
        progress for the bubble's bar), TelecomAccount.java (core-telecom's
        internal phone account), CallService, CallSession (socket),
        CallProtocol (messages; pairs audio with transcript lines like iOS:
        each clip is an assistant line, each listen..stop_listening window a
        user line, whichever comes first waits, a window with no transcript is
        dropped at the next listen; also reports AssistantActivity — listening,
        speaking (clips and play_url, not tones; speaking wins) or idle — and
        SpeechProgress for the line being read out, both ported from iOS
        CallSession), CallAudio (streamed playback, mic; pads anything shorter
        than the AudioTrack buffer with silence, because a streaming track
        doesn't start until its buffer is full and Samsung never played the
        130 ms listening beep; buzz() vibrates with the beep; mic: see
        "Microphone audio" below), MicrophoneGain (boost for faint call
        audio), MicrophoneGaps (spots audio Android dropped), Tone,
        Notifications, CallActionReceiver
push/   PushService (FCM data message, rings via Telecom)
ui/     RootScreen (login; the welcome shows the integration's blue
        house, drawable/brand_icon from ios/design/ha-brand-icon.svg), LoginModel (address prompt, http
        warning), SignedInScreen (Call, Calls and Settings tabs and pushed
        screens), CallTab (a menu to pick the home to call, remembered in
        prefs as selected_home_id, then "Call home"), CallsTab
        (list, swipe left to delete a call, call detail), SettingsTab (outage
        banner, Permissions, call log, call audio, Homes: the list of homes
        with "Add home" under it, which opens LoginScreen in a bottom sheet
        that closes once a home is added; then Debug, and "Version 1.1.2 (build
        104)" from BuildConfig at the bottom: versionText), Permissions
        (notifications, full-screen calls, microphone, and unrestricted
        battery tagged "Optional" with an Open button, since calls ring
        without it (it only stops Samsung-style freezing); each on or off and re-checked on resume; Allow shows Android's
        prompt, or opens the right settings page once Android won't ask
        again; the Settings tab shows a "!" badge while notifications,
        full-screen calls or the microphone are off, as it does for a relay
        outage), HomeDetailScreen (name and entity
        ID saved on keyboard Done via PATCH /api/callback/devices/{id};
        server, connection, signed in as, status + Retry, push relay
        (RegistrationStatus.relay: the relay host, or "None: Home Assistant
        sends calls itself"; hidden until registered); Test call, once
        registered: "Ring me in 30 seconds" asks Home Assistant (POST
        devices/{id}/test_call, integration 1.1+) to ring after
        TEST_CALL_DELAY_SECONDS, then counts down on the button
        (testCallSecondsLeft); sign out of that home),
        DebugScreen, CallFormat, CallScreen (same layout as iOS InCallView:
        dark, timer, listening/speaking, your lines on the right, read-out
        bar; CallActivity draws behind the system bars),
        AppViewModel, Theme
```

## Status: catching up with iOS (2026-12-08)

The user asked for feature parity with the iOS app, in phases:

1. **Calls (done, not yet tried on a phone).** `call/CallProtocol` holds the
   message handling with no Android dependencies, so it's unit tested; it
   drives `CallPlayback` (implemented by `CallAudio`) and `CallSession` wires
   it to the socket. Clips stream: `beginStream` / `append` / `end`, `played`
   once the last sample is heard. `stop_playback` bumps a generation counter
   that cuts off the current item and skips the queue (no `played` for
   them). `stream_mic{enabled}` sends the mic for the whole call;
   `listen{tone:false}` doesn't beep; log lines go to Home Assistant as
   `log{message}` (buffered until the socket opens); the mic's peak level is
   logged every 2 s while listening.
2. **Registration and login (done; tried on the emulator up to Home
   Assistant's login page, not past it).** "Log in with Home Assistant" asks
   for the address; with no scheme `ServerAddress.find` tries https then
   http, moving on only on a network error (an HTTP answer such as 404 stops
   it). `LoginApi.checkServer` hits `/api/callback/oauth/redirect`: 400 means
   the integration is there, 404 that it isn't. http asks first ("Log in
   without encryption?"). The login page opens in a Custom Tab; the pending
   `OAuthRequest` is kept in prefs (`pending_login`) until
   `hacallback://auth-callback` comes back to `MainActivity` →
   `AppViewModel.completeLogin`. The relay is the one Home Assistant gives
   (`relay_url` from `GET /api/callback/devices`), else
   `BuildConfig.RELAY_URL`, which is empty (none) since 2026-12-16; https
   only, and an `example.com` address is ignored. With no relay the phone
   sends its FCM token and Home Assistant pushes itself (own Firebase key).
   A relay that doesn't answer still adds the phone; the status
   says so in red with Retry, and a default-network callback registers
   again when a network comes back.
3. **Screens (done; on the Samsung, tabs not screenshotted yet).** Home,
   Calls and Settings tabs like iOS, each with its own back stack
   (`SignedInScreen`). Home: a big green "Call home" button centred on the
   screen, no title bar (`POST /api/callback/calls`, then an outgoing
   Telecom call). Calls: each row starts with an incoming (Home Assistant
   blue) or outgoing (green) icon from `CallRecord.isOutgoing` (`outgoing`,
   set by `CallHistory.start(outgoing = true)` for "Call home", or for older
   calls `info.trigger == "app"`); colours in `ui/Colours.kt`. Calls: the call in
   progress and earlier calls with what was said; kept in memory only until
   phase 5. Settings: name, entity ID, server, connection (http warning),
   status with Retry, permissions, sign out (asks first, clears Calls); the
   bug button opens Debug (view, share the log). All app logging goes
   through `DebugLog`.
4. **In-call screen (done, 2026-12-09).** Matches iOS InCallView: timer,
   listening/speaking, transcript with your lines on the right, read-out
   progress bar, mute, speaker, hang up. The call detail screen has iOS's
   audio card and call details card (`call_info`, saved encrypted with the
   call as `CallRecord.info`). Still missing next to iOS: the microphone
   row in Settings.
5. **Call history (done, 2026-12-08; on the emulator with a demo call, not
   yet with a real call).** Encrypted history and line audio as on iOS (see
   `call/` above). Settings: "Show calls in call log" (Android 11+, default
   on) and "Save call audio" (default on, with the total saved). A line with
   audio has a play icon; while it plays a bar under the bubble shows
   progress. Call log: core-telecom registers its phone account without
   `PhoneAccount.EXTRA_LOG_SELF_MANAGED_CALLS`, so `CallManager` registers
   the same account again with it set to the setting.
   `TelecomManager.getPhoneAccount` needs READ_PHONE_NUMBERS on Android 17,
   so the account comes from core-telecom through `TelecomAccount.java`. The
   call's address is `hacallback:<caller>`, which is what the call log
   shows. Works on the emulator (Android 17). Samsung (SM-S901E, Android 16,
   One UI 8) doesn't log them: `dumpsys telecom` shows SamsungCallLogManager
   marking each Callback call `okayToLog : false` although the app set the
   extra. Writing the log ourselves would need WRITE_CALL_LOG, which Play
   allows only for default phone apps. Android can't tell an app whether its
   calls will be listed, so `CallLogSupport` goes by maker and version:
   Android 11+, and for Samsung Android 17+ (One UI 9, which reportedly lists
   other apps' calls). Where unsupported, Settings shows the switch off,
   disabled and labelled "Unsupported".

Build and test (needs `ANDROID_HOME`, e.g. `~/Library/Android/sdk`):

```bash
./gradlew testDebugUnitTest assembleDebug lintDebug
```

The emulator can't ring without `google-services.json`; real calls need the
user's Firebase file and phone.

## Icons

Use Material Design Icons (Pictogrammers, `@mdi/svg`), the same set as iOS
and Home Assistant, not the Compose `material-icons` set. Convert the SVGs
from the package into VectorDrawables in `res/drawable` (`mdi_<name>.xml`)
with `scripts/mdi_drawables.py` (usage in the script), and use them with
`painterResource(R.drawable.mdi_<name>)`.

Launcher icon: adaptive (`res/drawable/ic_launcher.xml`), background colour
`ic_launcher_background` (`#03A9F4`), foreground and monochrome layer
`ic_launcher_foreground.xml`: the same mark as iOS (house with the handset
cut out, waves outside the roof; generated by `ios/design/generate_icons.py`),
an even-odd fill plus a stroked path for the waves. The house is centred
and about as big as on iOS; the waves stick out top-right and reach a
32dp radius, just inside the 33dp safe zone.

## Microphone audio (2026-12-13)

Reported: what Home Assistant hears from Android sounds faint and not great
next to iOS. iOS uses voice processing (echo cancellation, noise
suppression and gain control) at the native rate, converted to 16 kHz.
Android records VOICE_COMMUNICATION at 16 kHz mono 16-bit, which already
gets the phone's call processing; on the Samsung S22 the voice-communication
input has the platform AEC attached (vendor audio_effects_sec.xml). The
debug log from real calls showed peaks of 45-90% but runs of exact digital
silence (all-zero samples) between words: noise suppression gating.

Changes in `CallAudio`:
- No longer adds Android's NoiseSuppressor on top of the phone's own
  processing (suppressing twice gates and clips words). Echo canceller is
  still turned on, for barge-in.
- `MicrophoneGain`: software boost. Speech frames move the gain slowly
  towards about -20 dBFS RMS, up to +12 dB; quiet frames (below about
  -40 dBFS) hold it, so noise between words isn't raised; it cuts at once
  rather than go over about -1 dBFS. Applied before sending, so saved line
  audio is what Home Assistant heard.
- Mic thread at THREAD_PRIORITY_URGENT_AUDIO with a 1 s AudioRecord buffer.
- Debug log: a line at start (buffer, echo canceller, whether the phone has
  NS/AGC), "microphone boost now +N dB" on 2 dB changes, "microphone dropped
  about N ms of audio so far" (`MicrophoneGaps`: audio read lagging the
  clock), and the level line adds "N% exact silence" when 5% or more of the
  samples are zero.

Tried on a real call on the S22 (2026-12-13): much better. Samsung also has a per-call "Mic mode"
(Standard / Voice focus) in the quick panel during VoIP calls; Voice focus
suppresses harder. Not tried: the VOICE_RECOGNITION source (better for
speech-to-text, but no echo cancellation, so not with barge-in).

