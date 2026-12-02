# Project memory

## Product intent & audience

- **Dot Phone**: an Android dialer in the dot-matrix style — a keypad, recents, contacts and stars,
  with every name, photo and call rendered as dots.
- A contact's photo becomes a spinning **dot record** on the call screen; the record dissolves middle
  outward when a call ends and hands over to an end card.
- Part of a family of "Dot"-prefixed apps. The repository and the release are named `dotphone`; the
  Android package id is still `com.dotmusic.app` and deliberately so — changing it would install as a
  different app and break in-place updates.

## Screens

- `DialerActivity` — the whole phone in one screen: header with the missed-count pill, four pages
  (Keypad, Recents, People, Stars), an A–Z rail, a floating dock, and the contact card as a
  full-page overlay with notes, ringtone, block, photos and per-number history.
- `DotCallActivity` — the in-call screen: dot record, dots-as-buttons controls, keypad, audio routes,
  hold/swap/merge, recording, and the end card.
- `DotInCallService` / `DotScreeningService` — the Telecom in-call service and the spam/block screen.
- `FakeCallActivity` + `FakeCallPlanActivity` + `FakeAlarm` — practice calls: ring yourself as anyone,
  now or at a chosen minute, optionally reading a reminder back once you answer.
- `OnboardingActivity` — the welcome tour, five steps: intro, be the phone app, permissions, look,
  practice calls. No skip button; it is the only way into the dialer on first run, and Settings can
  replay it.
- `VideoCallActivity` — opens a configured meeting address in a WebView with camera and microphone.
- `SettingsActivity` — glass rows for the phone app role, look, contacts, practice calls, recordings,
  blocked numbers, video address, announcements, missed calls and updates.

## Visual design & UX direction

- One gutter (18dp) edge to edge on every screen; headers read their top inset from
  `ScreenEdges.top(insets)`, never from the deprecated `systemWindowInsetTop` fields, which read zero
  once the window is laid out under the status bar.
- Exactly **one** red, `Glass.RED`, for brand marks, missed calls and destructive actions. The dots
  themselves stay white unless the user turns White dots off.
- `Glass` holds the typography and glass primitives (panels, fills, DOTO labels, `tap`, `buzz`);
  `DotRecord`, `DotMatrix`, `AuraBackdrop`, `LiquidGlassView` and `DotArt` draw the dot work;
  `Motion` holds the shared easing; `DotToast` is the app's own toast pill.
- All UI is built in Kotlin; there are no XML layouts. Drawables are only icons and the launcher.

## Decisions, constraints & rationale

- **Stack**: Kotlin, Android. AGP 8.13.2, Kotlin 2.3.10, compileSdk 36, minSdk 26, targetSdk 35,
  Gradle 8.13, JDK 17. No third-party runtime dependencies: no coroutines, no Compose, no AndroidX
  beyond test artifacts. Background work uses `Updates.background`'s single-thread executor or a
  plain `Thread`.
- **Strings**: every user-visible string lives in `res/values/strings.xml`, including plurals.
- **Builds happen only in CI**: there is no local JDK, Gradle, Android SDK or emulator. GitHub Actions
  runs `:app:testDebugUnitTest :app:assembleRelease` plus instrumented tests on an emulator, and the
  publish job writes `update.json` and uploads `dotphone.apk` to the rolling `latest` release.
- **Updates**: `Updates` reads `update.json` from the release, and takes the APK's file name from that
  file too, so renaming a release's asset needs no app change. The installer session is handed to the
  system installer, which always asks the user.
- **Practice calls**: scheduled ones are exact alarms with one request code per minute so several can
  wait at once; the plans are remembered in the `dot_practice_times` prefs so Settings can list and
  cancel them. `FakeCallActivity` is `singleTask` so answering cannot stack two ring screens.
- **Signing**: one fixed release key from CI secrets, so a new APK installs over the old one.
- **Version**: `versionCode`/`versionName` come from the workflow run number (`1.0.<run>`).

## Open questions & assumptions

- Nothing in the app has been visually verified on a device; CI's build, unit tests and emulator run
  are the only proof a change works.
- Call recording depends on the phone's own policy: some Android builds only allow microphone capture,
  which the app reports instead of hiding.
