# Putting Callback on Google Play: step by step

From an empty Play Console to testers installing 1.0.0. The text to paste
is in [play-testing-notes.md](play-testing-notes.md). Checked against
Google's help pages in December 2026; Play Console moves menus around, so
the names may differ slightly.

## 1. Check your developer account

Open https://play.google.com/console.

- If you haven't used it in a while, check the account is still active and
  that the account details, contact email and phone are verified (Play asks
  for identity verification before you can publish).
- **Personal account made after 13 November 2023**: before production you
  need a closed test with at least 12 testers opted in for 14 days in a
  row, then you apply for production access. Organisation accounts and
  older personal accounts don't need this. So start the closed test early.

## 2. Create the app

Home > **Create app**:

| Field | Value |
| --- | --- |
| App name | Callback for Home Assistant |
| Default language | English (United Kingdom) – en-GB |
| App or game | App |
| Free or paid | Free (you can't change free to paid later) |

Tick the Developer Programme Policies and US export laws boxes, then
**Create app**.

The package name isn't asked for here: it's taken from the first bundle you
upload, `com.sushant.ha_callback`, and can never change.

## 3. Build a signed release bundle

Play wants an Android App Bundle (`.aab`), signed with your **upload key**.
Google keeps the real app signing key (Play App Signing, on by default for
new apps). The project has no release signing set up yet.

1. Make an upload key, in your own terminal (it asks you for a password;
   keep the file and password somewhere safe, outside the repo):

   ```bash
   keytool -genkeypair -v -keystore ~/keys/callback-upload.jks -alias upload -keyalg RSA -keysize 2048 -validity 10000
   ```

2. Make sure the real `google-services.json` is in `android/app/` (not the
   placeholder), or calls won't ring.
3. In Android Studio: **Build > Generate Signed App Bundle or APK** >
   Android App Bundle > choose the key from step 1 > **release**. The bundle
   is written to `app/release/app-release.aab` (or
   `app/build/outputs/bundle/release/`).

The app already targets Android 16 (API 36), which is what Play requires
for new apps from 31 August 2026. `versionCode` is 1; every upload after
this needs a higher one.

## 4. Fill in "Set up your app"

The app's Dashboard lists these tasks. Each one is required before a
closed test can go out.

| Task | What to choose |
| --- | --- |
| Privacy policy | Your privacy policy URL (the same as for the App Store) |
| App access | Some functionality is restricted; add the demo login (notes, section 4) |
| Ads | No, the app has no ads |
| Content rating | Start the questionnaire. Category: "All other app types" (or Utility/Productivity/Communication if offered). Answer no to violence, sexual content, gambling and so on. Users don't talk to other people through the app, only to their own Home Assistant. |
| Target audience | 18 and over (avoids the Families rules) |
| News app | No |
| Data safety | See the notes, section 5 |
| Advertising ID | No (the app removes the AD_ID permission) |
| Government app | No |
| Financial features | None |
| Health | None |
| App category | Category: House & home (or Tools); add contact email and website |
| Store listing | Name and descriptions from the notes, section 3, plus the graphics below |

Under **App content** you'll also be asked about:

- **Full-screen intent**: the app uses `USE_FULL_SCREEN_INTENT` for incoming
  calls. Choose the calling use case (notes, section 5).
- **Foreground service permissions**: `phoneCall` and `microphone`, with a
  short video of a call (notes, section 5). Upload the video to YouTube as
  unlisted and paste the link.

**Store listing graphics**:

- App icon: 512 × 512 PNG, up to 1 MB.
- Feature graphic: 1024 × 500 PNG or JPEG.
- Phone screenshots: at least 2 (up to 8), e.g. sign-in, ringing, in a call,
  Calls history. Tablet screenshots are optional.

## 5. Internal test first (your own phones)

Test and release > Testing > **Internal testing**:

1. Testers tab > create an email list with your own Google account(s).
2. Create new release > upload the `.aab` > release notes (notes, section 1)
   > Next > **Save and publish**.
3. Open the opt-in link from the Testers tab on your phone, accept, and
   install from Play. Internal tests are usually available within minutes
   and are the quickest way to check the Play build rings.

This is where you check the release build works end to end: sign in to your
own Home Assistant and press Test call.

## 6. Closed test (the alpha/beta)

Test and release > Testing > **Closed testing** > the "Alpha" track (or
Create track for a "Beta"):

1. **Countries/regions**: pick where testers are (or all).
2. **Testers**: an email list, or a Google Group so people can join
   themselves. Set the **feedback URL or email** (notes, section 6).
3. **Create new release**: add the same bundle from the library (or a new
   one), release notes, Next.
4. **Publishing overview** > **Send changes for review**. The first review
   of a new app can take several days, sometimes a week or more.
5. Once approved, share the opt-in link with testers, with the testing
   guide (notes, section 2).

For the 12-tester rule, the 14 days only count while at least 12 testers
are opted in. Encourage them to actually use the app and send feedback:
Google asks about your testing when you apply for production.

## 7. Production (later)

Personal account: Dashboard > **Apply for production** once the 14 days are
up. You answer questions about the test and what you changed. After that,
Production > Create new release, as above.

## Automatic uploads from GitHub Actions

`.github/workflows/release.yml` builds a signed bundle and uploads it to
Play. Pushing a tag such as `v1.0.1` (matching `versionName` in
`app/build.gradle.kts`) sends it to Internal testing; Actions > **Release
to Google Play** > Run workflow lets you pick internal, alpha or beta. The
release notes come from `distribution/whatsnew/whatsnew-en-GB` (500
characters max). The version code is 100 + the workflow's run number.

The first bundle has to be uploaded by hand (done), because the API can't
create an app. Then set this up once:

**1. A service account Play accepts uploads from**

1. Google Cloud console (https://console.cloud.google.com): pick a project
   (the Firebase one is fine), then APIs & Services > Library > enable
   **Google Play Android Developer API**.
2. IAM & Admin > Service accounts > **Create service account** (e.g.
   `play-upload`). It needs no Cloud roles. Open it > Keys > Add key >
   JSON. A `.json` file downloads; keep it out of the repo.
3. Play Console > **Users and permissions** > Invite new users > the
   service account's email. Under App permissions add Callback and tick
   **Release apps to testing tracks**. No account permissions. Invite.
   It can take a few hours before uploads are accepted.

**2. The repository secrets**, in your own terminal (the password ones ask
you to type the value):

```bash
gh secret set PLAY_SERVICE_ACCOUNT_JSON --repo ha-callback/android < ~/Downloads/<the-key>.json
```

```bash
base64 < ~/keys/callback-upload.jks | gh secret set UPLOAD_KEYSTORE_BASE64 --repo ha-callback/android
```

```bash
gh secret set UPLOAD_KEYSTORE_PASSWORD --repo ha-callback/android
```

```bash
gh secret set UPLOAD_KEY_ALIAS --repo ha-callback/android
```

```bash
gh secret set UPLOAD_KEY_PASSWORD --repo ha-callback/android
```

The alias is the one you chose when making the key (Android Studio's
default is `key0`). Then delete the downloaded `.json` file.
`GOOGLE_SERVICES_JSON` is already set.

**3. Try it**: Actions > Release to Google Play > Run workflow > internal.
If Play answers "Only releases with status draft may be created on draft
app", the app hasn't been through its first review yet: run it with status
**draft** and release it from Play Console until then.

## Things to watch

- **Pre-launch report**: Google runs the app on test devices automatically
  and may sign in with the App access login. It can't ring a phone, so
  ignore "nothing happened" style results; look at crashes.
- **Demo phones**: sign your own phones out of the demo Home Assistant
  before the review, because "Ring my phone" rings every phone signed in.
- **Don't lose the upload key**: if you do, you can ask Google to reset it,
  but it takes time.

## Sources

- [App testing requirements for new personal developer accounts](https://support.google.com/googleplay/android-developer/answer/14151465)
- [Target API level requirements](https://support.google.com/googleplay/android-developer/answer/11926878)
- [Meet Google Play's target API level requirement](https://developer.android.com/google/play/requirements/target-sdk)
