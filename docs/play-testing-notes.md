# Google Play testing notes: Callback 1.0.0

Drafts to paste into Play Console for the first closed (alpha/beta) test.
Fill in everything in [SQUARE BRACKETS] yourself in Play Console; don't
commit real passwords to this file.

Play has no "What to Test" box like TestFlight. Testers see the release
notes (500 characters) in the Play Store, so the longer testing guide below
goes wherever you invite them (the opt-in email, or a GitHub page linked as
the feedback URL).

---

## 1. Release notes (testing track)

Paste into: Test and release > Testing > Closed testing > Create release >
Release notes (limit 500 characters per language).

```text
<en-GB>
First test release of Callback: Home Assistant rings your phone like a real call, speaks to you and acts on your answer.

Please try: signing in, calls ringing with the phone locked or the app closed, answering and declining, talking to Home Assistant, Call home, and the Calls history.

Problems? Send feedback with Settings > Debug > Share debug log attached.
</en-GB>
```

---

## 2. Testing guide (for testers)

Send with the invite, or put it on a page linked as the track's feedback URL.

```text
Thanks for testing Callback, the first release. Callback lets Home Assistant ring your phone like a real call, speak to you and act on your answer.

You need a Home Assistant with the Callback integration (from Home Assistant's Marketplace) and an Assist pipeline with speech-to-text and text-to-speech. Android 9 or newer.

SETTING UP
- Press "Log in with Home Assistant", enter your address and sign in on Home Assistant's own login page. Try two-factor codes if you use them.
- Try an address without https://, and a local http:// address (you should be warned that it isn't encrypted).
- The app asks for notifications, full-screen calls (Android 14+) and the microphone. Was each step clear?
- Add a second home with Add home on the Settings tab, rename this phone in a home, and sign out of one home.

RINGING
- Press the "Test call" button for your phone in Home Assistant, or run callback.announce from an automation.
- Try it with the app open, in the background, closed (swiped away), with the screen locked, and after the phone has been idle for a while.
- Answer, decline, and let it ring out. Does the subject (e.g. "Question") show while it rings?
- Answer from a Bluetooth headset, car or watch.
- With two phones signed in, run callback.announce with no target: both ring, and when you answer one, the other should stop ("answered elsewhere").
- On Xiaomi, Huawei, OnePlus and similar phones: does it ring without setting battery usage to Unrestricted?

TALKING
- Run callback.ask_question with a yes/no question and answer it. Did Home Assistant hear you clearly and do the right thing?
- Try callback.start_conversation if you have an AI conversation agent.
- Talk over Home Assistant while it's speaking a long message: it should stop and listen.
- The "your turn" beep and buzz should only come when Home Assistant asks for it.
- Try Mute and Speaker. Does your voice sound quiet or cut out to Home Assistant? Please tell us your phone model.

CALLING HOME
- On the Call tab, press "Call home" and ask something like "How many lights are on?". The call stays open until you hang up or stay quiet.

CALL HISTORY AND SETTINGS
- The Calls tab lists each call with what was said. Tap a line to hear it again (Settings > Save call audio, on by default). Swipe left to delete a call.
- Settings > Show calls in call log: calls appear in the Phone app (not on Samsung before One UI 9).

IF SOMETHING GOES WRONG
Send feedback through Google Play or to [FEEDBACK EMAIL], and say:
- what you did, what you expected and what happened
- your phone model and Android version, and your Home Assistant and Callback integration versions
- how you reach Home Assistant (Home Assistant Cloud, your own https address, or local only)
Settings > Debug > Share debug log helps a lot. It has no passwords or tokens, and only says how long each spoken line was, not the words. If a call wasn't understood, turn on Full logging (30 minutes) first.
```

---

## 3. Store listing

Paste into: Grow users > Store presence > Main store listing. Needed before
a closed test can be published.

**App name** (30 characters max):

```text
Callback for Home Assistant
```

**Short description** (80 characters max):

```text
Home Assistant rings your phone, speaks to you and acts on your answer.
```

**Full description** (4,000 characters max):

```text
Callback lets your Home Assistant phone you.

When an automation needs you, Home Assistant rings your phone like a real call, even when it's locked. Answer, and it speaks to you with Home Assistant's own text-to-speech, listens to your reply with its speech-to-text, and acts on what you say.

"Nobody is home and the living room air conditioning is still on. Should I turn it off?" "Yes please." Done.

- Rings with a full-screen call screen, on the lock screen too
- Answer from Bluetooth headsets, cars and watches
- Announcements, yes/no questions and open conversations with your Home Assistant's assistant (including AI conversation agents)
- Call one phone, several, or everyone; the first to answer gets the call
- Call your Home Assistant yourself from the app and ask it anything it can do
- Call history with what was said, and optional recordings kept encrypted on your phone
- Several homes in one app

Sign in with Home Assistant's own login page, so the app never sees your password. Audio goes straight between your phone and your Home Assistant.

Needs Home Assistant 2026.12 or newer with the free Callback integration (from Home Assistant's Marketplace) and a voice assistant with speech-to-text and text-to-speech.

Callback is an independent, open-source project and isn't made by or affiliated with Home Assistant or the Open Home Foundation.
```

---

## 4. App access (for Google's reviewer)

Paste into: Policy and programs > App content > App access > "All or some
functionality is restricted" > Add instructions.

- **Name**: Demo Home Assistant
- **Username**: [REVIEWER USERNAME]
- **Password**: [REVIEWER PASSWORD]
- **Any other information required to access your app**:

```text
Callback needs a Home Assistant server. Use our demo, which has fake devices.

SIGN IN
1. Press "Log in with Home Assistant" and enter: callback-demo.clouddotdot.com
2. Home Assistant's login page opens. Sign in with the username and password above.
3. Allow notifications, full-screen calls and the microphone when asked.

SEE A CALL
1. In Chrome, open https://callback-demo.clouddotdot.com and sign in with the same account.
2. Open the "Try Callback" dashboard and press "Ring my phone".
3. The phone rings with a full-screen call screen (lock it first to see it on the lock screen). Answer: Home Assistant speaks a message and hangs up. The call then shows on the Calls tab.

CALL HOME
On the Call tab, press "Call home" and ask "How many lights are on?".
```

---

## 5. Declarations

**Full-screen intent** (App content > Full-screen intent): choose the
calling use case ("Calling and receiving calls" or the nearest option) and
say:

```text
Callback is a calling app: Home Assistant rings the user's phone with an incoming call, which shows full screen so it can be answered from the lock screen, like a normal phone call.
```

**Foreground service permissions** (App content > Foreground service
permissions): tick `phoneCall` and `microphone`, and add [VIDEO LINK]
(a short video of a call ringing, being answered and hung up).

```text
phoneCall: keeps an incoming or outgoing call with Home Assistant running while the user is on it, registered with Android Telecom so headsets, cars and other calls work correctly. It starts when the user answers or presses Call home, and stops when the call ends.

microphone: records the user's voice during a call they answered, so Home Assistant can hear their reply. Only while a call is active; audio goes straight to the user's own Home Assistant.
```

**Data safety** (App content > Data safety), to match the privacy policy:

- The relay receives the phone's Firebase push token and IP address to ring it.
- Firebase Crashlytics and Analytics: crash logs, diagnostics, app
  interactions (no advertising ID).
- Audio and transcripts go only to the user's own Home Assistant; saved call
  audio stays encrypted on the phone. They aren't collected by you.
- Data is encrypted in transit.

**Privacy policy URL**: [PRIVACY POLICY URL]

---

## 6. Testers and feedback

- **Feedback URL or email** (closed testing track > Testers): [FEEDBACK EMAIL]
  or a page with the testing guide, e.g. a GitHub Discussions thread in
  https://github.com/ha-callback/android.
- **Website** (store settings > contact details): https://github.com/ha-callback

## Before sending for review

- Sign your own phones out of the demo Home Assistant: "Ring my phone" rings
  every phone signed in there, including iPhones.
- Check the reviewer account rings a Play build (needs the real
  `google-services.json` in the release build).
- If this is a personal developer account made after November 2023, Play
  needs a closed test with at least 12 testers opted in for 14 days in a
  row before you can apply for production.
