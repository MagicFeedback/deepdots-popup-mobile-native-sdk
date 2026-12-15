# Changelog

All notable changes to the Deepdots Popup SDK are documented in this file.

## Unreleased

## 0.9.2 - 2026-12-15

Survey SDK supported: 2.2.38, 2.2.39, 2.2.44, 2.2.48 (survey frontend 3.4.1, 3.6.0, 3.12.2, 3.14.2, 3.14.6); bundled: 2.2.48.

### Changed

- **Tracking off now deletes the stored identity (DD-1273).** Turning tracking off
  (`setTrackingEnabled(false)`, or `init` with `trackingEnabled = false`) now also deletes the
  anonymous id and the first seen date the SDK stored on the device. Turning tracking back on
  starts a new anonymous id. Host `metadata` still travels with every survey response, so for an
  anonymous popup set `trackingEnabled = false`, turn geolocation off and put no identity
  (`userId`, email, name) in `metadata`.

## 0.9.1 - 2026-12-14

Survey SDK supported: 2.2.38, 2.2.39, 2.2.44, 2.2.48 (survey frontend 3.4.1, 3.6.0, 3.12.2, 3.14.2, 3.14.6); bundled: 2.2.48.

### Fixed

- **Release notes: 0.9.0 survey line.** The "Survey SDK supported" line of 0.9.0 did not list survey frontend 3.14.6, which the release gate checks against the registry, so the 0.9.0 release was blocked. The line now lists it. Release tooling only, no change in the SDK.

## 0.9.0 - 2026-12-11

Survey SDK supported: 2.2.38, 2.2.39, 2.2.44, 2.2.48 (survey frontend 3.4.1, 3.6.0, 3.12.2, 3.14.2, 3.14.6); bundled: 2.2.48.

### Added

- **Automatic lifecycle, context, screens and Kotlin crashes: the host only calls `init`.**
  Step 3 of the common auto-detection contract. New `InitOptions.autoTrack`
  (`AutoTrack(lifecycle, screens, scroll, clicks, errors)`, all `true`) and
  `InitOptions.screenName` (rename a detected screen; `null` keeps it).
  - Lifecycle: Android `ProcessLifecycleOwner` (`ON_START` → foreground, `ON_STOP` → background,
    new dependency `androidx.lifecycle:lifecycle-process`), iOS `NotificationCenter`
    (`willEnterForeground` / `didEnterBackground`; `willResignActive` only flushes, never ends
    the session).
  - Context: the Activity on screen (`ActivityLifecycleCallbacks`, registered by
    `DeepdotsInitProvider`) and the key window's root view controller on iOS. A popup triggered
    with nothing on screen waits for the next one.
  - Screens: Activity / Fragment class names (Fragments only if the app has `androidx.fragment`)
    and `viewDidAppear` on iOS, as `/<ClassName>`. Compose helper `TrackDeepdotsScreen(sdk, name)`
    and a SwiftUI modifier snippet in the README.
  - iOS: uncaught Kotlin exceptions through `setUnhandledExceptionHook`, chained to any previous
    hook. `autoTrack.errors = false` now also skips the existing crash handlers.
  - A manual call wins per signal: `onForeground`/`onBackground` turn automatic lifecycle off,
    `setPath` turns automatic screens off (dropping the detected screen without a `page_view` or
    `exit` trigger) and `attachContext` pins the context. Existing hosts send the same data.
  - A secondary `InitOptions` constructor keeps the 0.8.x parameter list (through `key`), so Swift
    hosts that pass every argument still compile. `autoTrack` and `screenName` go last.

## 0.8.2 - 2026-12-10

Survey SDK supported: 2.2.38, 2.2.39, 2.2.44, 2.2.48 (survey frontend 3.4.1, 3.6.0, 3.12.2, 3.14.2); bundled: 2.2.48.

### Changed
- **The SDK's anonymous id is marked in `GET /sdk/{key}/popups` (DD-1060).** When the host passes no `userId` (in `metadata` or `setUserId()`), the request carries `anonymous=true` next to the filter. The API then serves the popups without creating a CRM contact for that device; the contact is created on the first popup event. Before, every phone that opened the app became a contact (`Contact <uuid>`), even if no popup was ever shown (Lemu: 7.3k in a week). An older API ignores the parameter. `PopupsService.fetchPopupsResponse(publicKey, filter, anonymous)` is new, with a default that calls the two-argument one, so custom services keep compiling. Same behaviour as the web SDK. Needs MagicFeedback_API (DD-1060).

## 0.8.1 - 2026-12-09

Survey SDK supported: 2.2.38, 2.2.39, 2.2.44, 2.2.48 (survey frontend 3.4.1, 3.6.0, 3.12.2, 3.14.2); bundled: 2.2.48.

### Added
- **"Collect analytics" switch per app (DD-828).** The SDK reads the app's switch from the `X-Deepdots-Collect-Analytics` header of `GET /sdk/{key}/popups`. When it is `false` nothing goes to `POST /sdk/feedback` (sessions, screens, events, metrics, crashes) and the IP geolocation lookup is skipped; popups, their answers and contacts keep working. The value is remembered, so the next start sends nothing until the API confirms; when it is turned on again, what was held is sent. No header (older API) means on. `PopupsService.fetchPopupsResponse` is new, with a default built on `fetchPopups`, so custom services keep compiling. Same behaviour as the web SDK. Needs MagicFeedback_API#1055.

## 0.8.0 - 2026-12-03

Survey SDK supported: 2.2.38, 2.2.39, 2.2.44, 2.2.48 (survey frontend 3.4.1, 3.6.0, 3.12.2, 3.14.2); bundled: 2.2.48.

- `InitOptions.key`: one app key for analytics, popups and contacts (DD-592). The app key of an Analytics integration replaces `popupOptions.publicKey` and `analytics` (`AnalyticsKeys(publicKey, integration)`). `InitOptions(key = "...")` is enough. The old keys keep working and win when passed. Swift apps keep compiling: a secondary constructor keeps the previous parameter list. Needs the API that resolves the app key (MagicFeedback_API#963) in production before release.

- **page_view carries the right mini-service (DD-674).** A `deepdots_page_view` is tagged with the mini-service that was active when its screen was **entered**, not when it is written (on leaving the screen). If the host calls `enterMiniService`/`exitMiniService` before `setPath()`, the screen before a mini-service got its tag and the service's own last screen lost it. A mini-service entered partway through a screen is counted from the next screen. Other events keep the mini-service active when they happen. Same change as the web popup SDK.

- **Survey shown and completed go to analytics (DD-633).** With `analytics` set and tracking on, a popup that is really shown sends `deepdots_survey_shown` and a finished survey sends `deepdots_survey_completed`, both with `survey_id` and `popup_id`, so App Analytics can compute survey participation (completed / shown). Before, they only went as SHOWED/COMPLETED to the popups API. Not sent with tracking off; the popups API post is unchanged. Same change as the web popup SDK.

- **Release notes list every supported version (DD-654).** The "Survey SDK supported" line (`scripts/release/survey-compat.mjs`, checked by the release gate) printed the first and last version, so "2.2.38–2.2.48" read as if 2.2.40 to 2.2.47 worked too. It now lists them: `2.2.38, 2.2.39, 2.2.44, 2.2.48 (survey frontend 3.4.1, 3.6.0, 3.12.2, 3.14.2)`. The 0.7.15 line is corrected here; older entries keep the line they were released with. Tooling only, no change in the SDK. Same change as the web popup SDK.

- **Popup answered after login left no impression (DD-714).** `setUserId()` now fetches the
  popups again with the new id. The backend creates the user's popup sessions on that GET; without
  it, SHOWED / PARTIAL / COMPLETED of a user who logged in after `init()` got 406 "Popup session
  not found", so the Admin showed no impressions and the server cooldown never started. Triggers
  fired while the GET is in flight are kept and replayed, a late response of the previous fetch is
  ignored, and auto-launch timers are re-armed with the new definitions.

## 0.7.15 - 2026-11-30

Survey SDK supported: 2.2.38, 2.2.39, 2.2.44, 2.2.48 (survey frontend 3.4.1, 3.6.0, 3.12.2, 3.14.2); bundled: 2.2.48.

### Added

- **Popup size (DD-334).** `style.size: "small"` caps the card at 300dp; `regular` (the default)
  keeps 420dp as before. The survey Style width can't widen a small card.
- **Popup that doesn't block the app (DD-334).** `style.blockPage: false` with a position other
  than `center`: no scrim, and touches outside the card reach the app (the card and its buttons
  keep theirs). `true`, `center`, or no `blockPage` keep blocking as before. On iOS such a popup is
  mounted over the top view controller instead of presented as a full-screen modal, which takes
  every touch. New positions `top` and `bottom` (centred horizontally), as in the Admin and web.

### Changed

- **Surveys SDK 2.2.47** (`@magicfeedback/native`, from 2.2.44), vendored on Android and from the
  CDN on iOS (`MAGICFEEDBACK_VERSION`), also accepted when the Admin assigns it. A page's jump
  rules are now checked in the order set in the Admin, with "Otherwise" last (DD-483); before, the
  oldest rule won when two matched. Also 2.2.45 (dynamic surveys: email check, base question
  settings, exclusive answers) and 2.2.46 (open-question follow-up asked while typing). The survey
  stylesheet stays on popup-sdk 1.22.0 (`POPUP_SDK_CSS_VERSION`, the 2.2.44 sheet): 2.2.45–2.2.47
  only add the long-word wrap (already in this SDK, see below) and the field-level error spacing
  of dynamic surveys.
- **Surveys SDK 2.2.48** (from 2.2.47), vendored and from the CDN, also accepted when the Admin
  assigns it. The AI follow-up question now carries the survey language, and matrix questions
  show translated rows (DD-495). Prod survey frontend 3.12.2 is built with 2.2.48. No CSS change,
  so the stylesheet stays on popup-sdk 1.22.0. 2.2.47 leaves the accepted list: no prod survey
  release uses it (only DEV 3.13.2), and popup-sdk 1.22.0 has no 2.2.47 sheet, so it could not
  load as assigned anyway. A survey assigned to 2.2.47 is drawn with the vendored 2.2.48.

### Fixed

- **Long words wrap inside the survey.** A word or URL with no spaces in a question title,
  subtitle or info page now breaks onto the next line instead of running off the right side of
  the card (Lemvigh-Müller, step 5 of their QA survey). Only a word that does not fit is broken.

- **Popup exclusions by email, domain or attribute on the first screen (DD-561).** `init()` with
  `contactAttributes` sent the contact (`POST /sdk/popups/contact`) at the same time as the popups
  request, so on a user's first screen the server could not apply the DD-333 exclusions by email,
  domain or attribute yet. When the attributes are new or changed, the popups request now waits for
  the contact POST, at most 1.5 s (`CONTACT_SYNC_TIMEOUT_MS`); a slow or failed POST never blocks
  the popups. Unchanged attributes or no `contactAttributes`: no wait. Same as web.

## 0.7.14 - 2026-11-23

Survey SDK supported: 2.2.38–2.2.44 (survey frontend 3.4.1–3.6.0); bundled: 2.2.44.

### Added

- **The progress bar can count answered questions (DD-210).** With `style.progressMode:
  "completed"` the bar starts at 0 %, shows "2 of 5 answered" on question 3, does not move while
  an AI follow-up is open, and shows 100 % ("5 of 5 answered") on the thank-you screen. Missing or
  `"current"` keeps today's bar. Same rules as the web popup and the survey link.

### Fixed

- **The question stays in view with the keyboard open on small phones.** With the survey fitted
  to the card (see below), centring the focused text field pushed the question text out of
  view on a 360x640 screen. The survey now scrolls the question block (question text and the
  first line of the field) to the top, and only the field when even that does not fit.
- **The end of the survey is no longer hidden when the popup has a logo.** The survey area took
  72 % of the card without counting the logo, progress bar, message or error banner. With a logo
  the middle of the card overflowed and scrolled on its own, but a finger on the survey only
  scrolls the WebView, so the bottom of the survey stayed under the footer: the last number of a
  0-10 list, the last option of a question, and on iPhone the text field with the keyboard open
  (Lemvigh-Müller, Galaxy S21/S25 and iPhone 17). The survey now gets the height that is left in
  the card and scrolls inside. Android and iOS.
- **The logo folds away while the keyboard is open.** On text questions the card shrinks with the
  keyboard and the logo kept its space, so the question text went out of view. The logo comes back
  when the keyboard closes. Android and iOS.
- **iPads are reported as iOS.** On iPad `UIDevice.systemName` is "iPadOS", so `deepdots_sdk`
  said `android@<version>` and analytics batches had `platform: android`. Both now say `ios`.

### Tests

- **Key popup checks on real devices (DD-273).** Open popup, X / Send / Back with a finger-like
  tap, keyboard over the text question and the survey filling its slot on a tablet, as Android
  instrumented tests with the real WebView (`shared/src/androidInstrumentedTest`) and as XCUITest
  on NORDLY (`test-apps/ios/NordlyDeviceChecks`). New workflow `testlab.yml` runs them in Firebase
  Test Lab on a fixed device list (`testlab/devices.json`) only on release PRs and by hand, with a
  10 min timeout, no retries and the billed minutes in the job summary. No change to the SDK
  itself: the build only gains the instrumented test set-up.

## 0.7.13 - 2026-11-19

Survey SDK supported: 2.2.38–2.2.44 (survey frontend 3.4.1–3.6.0); bundled: 2.2.44.

### Added

- **Light / dark popup and survey from the app (DD-240).** New `InitOptions.appearance`
  (`Appearance.System`, `Light`, `Dark`) and `DeepdotsPopups.setAppearance()` / `getAppearance()`.
  `null` (default) keeps today's behaviour: the survey Style colours decide (DD-246). `System`
  follows the device (Android `uiMode`, iOS `traitCollection`); the popup frame also recolours
  while it is open, the survey takes the mode when the popup opens. In dark the card, primary
  button and progress bar use the Style's optional `dark` colours (DD-239), else the Style colour
  if it is already dark, else a default dark palette (light primary button with dark text). The
  survey gets the mode (`mode` option of the survey SDK, DD-238; older survey SDKs ignore it) and
  iOS no longer forces a light WebView when the mode is dark. `appearance` is the last
  `InitOptions` parameter and the previous full constructor stays, so existing Swift
  `InitOptions(...)` calls keep compiling. Asked by Danske Spil (DD-236).

### Changed

- **Surveys SDK 2.2.44** (`@magicfeedback/native`, from 2.2.39), vendored on Android and from the
  CDN on iOS (`MAGICFEEDBACK_VERSION`), also accepted when the Admin assigns it. It brings the
  survey dark palette (DD-238): a dark Style, the forced mode from `appearance` (DD-240) or the
  Style's `dark` colours (DD-239) render the questions dark. Also Catalan, star colour, subtitle
  alignment, end screens (2.2.40–2.2.43). The survey stylesheet comes from popup-sdk 1.22.0
  (`POPUP_SDK_CSS_VERSION`, from 1.19.0), the first one with the 2.2.44 CSS: **publish popup-sdk
  1.22.0 before releasing this**, or the WebView asks for a stylesheet that does not exist yet.

### Fixed

- **Band above the survey on a dark card (DD-248).** On iOS the page behind the survey kept its
  default colour (white, or black when the app forces dark), so a strip showed above the first
  question on a dark card. The page and the WebView background now follow the card colour.
- **Thank-you text on a dark card (DD-248).** The default "Thank you for your feedback!" kept the
  survey's light-mode grey on a dark card. It now takes the survey's text colours (light on dark).

- **Popup text follows the Style background, not the theme (DD-246).** Title, close X, progress
  text and the progress track now pick black or white from the luminance of the final card
  background (dark below WCAG luminance 0.2, the same cut the survey uses since DD-238). A dark
  `boxBackgroundColor` with theme Light used to give black text on dark.
  `style.theme` only sets the default background when the Style has none.

### Tests

- **UI tests on the JVM, no emulator (DD-269, DD-270).** Robolectric + Compose UI test + Roborazzi
  in `androidUnitTest`. The X, Send and Back of the popup are tapped like a real finger (down, a
  small move, up): with the backdrop of 0.7.2–0.7.11 these taps were lost (DD-209), and the tests
  fail on that code. The survey must fill its whole slot (the 520 dp fixed height left white space
  on tablets), and the popup is compared with reference screenshots on a small phone, a tall phone
  and a tablet in portrait and landscape. CI runs `verifyRoborazziDebug`. No SDK behaviour change;
  the backdrop modifier is now `internal` so the tests can use it.

## 0.7.12 - 2026-11-17

Survey SDK supported: 2.2.38–2.2.39 (survey frontend 3.4.1–3.6.0); bundled: 2.2.39. Compatibility table: docs.deepdots.com/popup-native/reference/survey-compatibility/.

### Added

- **Catalan (`ca`) popup texts.** Buttons, progress, aria-labels and error notices in Catalan;
  `ca`/`ca-ES` resolve to it. Same strings as the web SDK. Catalan is not an official EU language;
  asked for in the v2.2.29 review.

### Fixed

- **The popup's X, Send, Back and Start respond to a real finger again.** Since 0.7.2 the dimmed
  backdrop consumed every touch so it would not reach the host app. The card with the buttons is
  a child of that backdrop, and when a parent consumes the small movements a finger always makes
  between pressing and lifting, the button cancels the click. On real phones the native buttons
  often did nothing (the survey itself, in the WebView, still answered), so the popup could not
  be closed or moved past a page that needs Send. Automated taps have no movement, which is why
  the test suites did not see it. The backdrop now receives the touches without consuming them:
  they still stop at the popup (the host app does not get them) and the buttons work. Both
  Android and iOS. Reported by Lemvigh-Müller on Galaxy S25 (Android 16 and 17).
- **Tablets: the survey uses the whole height the popup gives it.** The survey's WebView had a
  fixed height of 520dp. On a tablet the popup has more room than that, so the survey stopped at
  520dp, a 0-10 scale shown as a list was cut in the middle (it had to be scrolled inside) and a
  band of white space stayed between it and Send. The WebView now fills its area, up to the
  popup's maximum height as before. Phones were not affected (their area is below 520dp). Both
  Android and iOS. Reported by Lemvigh-Müller on a Samsung tablet.
- **The text box stays in view when the keyboard opens.** With the keyboard open the popup is
  lifted above it and its survey area gets shorter; a text question under a long title (small
  phones, large font sizes) was left below the visible part, so the user typed without seeing
  the text. The survey now scrolls the focused field into view when its area shrinks or a field
  gets focus. Both Android and iOS.

## 0.7.11 - 2026-11-07

Survey SDK supported: 2.2.38–2.2.39 (survey frontend 3.4.1); bundled: 2.2.39. Compatibility table: docs.deepdots.com/popup-native/reference/survey-compatibility/.

0.7.10 was tagged but never published (the release workflow stopped before publishing because
of a release-gate bug, fixed below), so this version is the first with these changes on Maven
Central and SPM. Upgrade from 0.7.9 straight to it.

### Added

- **Popups follow the survey version assigned in the Admin (DD-70).** `GET /sdk/{publicKey}/popups`
  sends `surveyFrontend.sdkVersion` per popup (latest or pinned). When it is one of
  `SUPPORTED_SURVEY_SDK_VERSIONS` (2.2.38, 2.2.39; also `release/compatibility.json` →
  `surveyRenderer.assignedVersions`) and differs from `MAGICFEEDBACK_VERSION`, the WebView first
  loads that version's survey CSS (the popup-sdk's vendored `survey-css/<v>.css` at
  `POPUP_SDK_CSS_VERSION`, in place of the usual stylesheet) and then that exact
  `@magicfeedback/native` from jsDelivr, then unpkg. If the CSS or the JS fails, the usual CSS and
  the vendored JS come back together (the per-version sheets exist from popup-sdk 1.19.0). An
  invalid version is always logged, the choice only with `debug`.
  New `PopupDefinition.surveySdkVersion` (last parameter, default null).
- **Release gate for the assignable survey SDK versions (DD-70).** Every version of
  `SUPPORTED_SURVEY_SDK_VERSIONS` other than `MAGICFEEDBACK_VERSION` has a Maestro flow
  `test-apps/maestro/flows/survey-sdk-<v>.yaml` and a DEV scenario `survey-sdk-<v>` (survey pinned
  in the Admin to a MagicSurvey release built with that version); `scripts/release/rules.mjs`
  requires both. The flow answers the survey with that version, and `run-maestro.sh` fails it
  unless the device log has `[MagicFeedback] survey-sdk <v> assigned` (the SDK logs it, println /
  NSLog, once
  that version's CSS and JS are in). It runs in the full suite of the release PR (`local`).

- **The popup's own texts in the 24 official EU languages (DD-67).** `DefaultLabels` (buttons,
  progress counter, follow-up badge, accessibility descriptions and notices) now translates
  bg, cs, el, et, ga, hr, hu, it, lt, lv, mt, nl, pl, ro, sk and sl too, 28 locales in all. A
  Polish survey used to show the native Back/Send buttons in English. Machine-translated, pending
  native review (`DD-67-native-review.md`). Mirror of the Web SDK's `src/i18n/labels.ts`.

- **The closing batch survives the app dying (DD-55, parity with Web 1.17).** With storage (the
  default), the batch that closes a session (`completed:true`, `deepdots_session_end`) is stored
  before it is sent. If iOS suspends or kills the app with that request in flight, or it fails
  with a network error or 5xx, the next `init()` resends it to its own record (its `sessionId`).
  A failed closing batch no longer goes back to the event buffer, where it left with the next
  session and in its record. Delivered or rejected (4xx) batches are removed; up to 50 are kept,
  for at most 24 h. The background task around the closing request (iOS) stays as before.

- **The SDK identifies itself on the data it sends (DD-3, Collection dashboard).** Every popup
  response now carries `deepdots_channel=popup` and `deepdots_sdk=android@<version>` /
  `ios@<version>` in its survey metadata, also with tracking off, so a response that came through
  a popup can be told apart from a MagicSurvey link and attributed to an SDK version (same keys as
  the Web SDK). Every analytics batch carries `deepdots_sdk` too. A wrapper declares itself with
  `SdkIdentity.setWrapper(name, version)` before `init` (the Flutter plugin does): `deepdots_sdk`
  becomes `flutter@<version>` and the native core goes in `deepdots_sdk_core`. The version is
  generated at build time from `PUBLISHING_VERSION` (`generateSdkBuildInfo` in
  `shared/build.gradle.kts`), never kept by hand; `SdkIdentity.version` exposes it to hosts.

### Changed

- **Surveys SDK 2.2.39** (`@magicfeedback/native`, from 2.2.31), vendored on Android and from the
  CDN on iOS (`MAGICFEEDBACK_VERSION`). With it the popup shows "Please enter a valid email
  address." for an email with a typo (`INVALID_EMAIL`), the survey reports send failures apart
  from an empty required question (`SEND_FAILED`, 2.2.37), and it gets the survey changes since
  2.2.31: the 24 official EU languages, the email `Option/Alt + 2` shortcut, typed submit
  errors, rating and choice layout options. The survey stylesheet now comes from popup-sdk
  1.19.0 (`POPUP_SDK_CSS_VERSION`, from 1.10.0), the copy of the 2.2.39 CSS, so the email @ button
  (`assets.atButton`) is styled too.

### Fixed

- **Error notices in the survey's language (DD-67).** The required-answer, invalid-email and
  submit-error notices stayed in the language the host gave at start-up (`provideLang`, English
  without it), while the buttons and the close label already followed the survey: a Danish survey
  showed "Luk pop op" next to "Please answer the required question to continue.". The WebView
  bridge kept the first event handler, from before the survey's language arrived; it now always
  calls the current one (`rememberUpdatedState`, Android and iOS).

- **The popup understands the survey's error codes.** The surveys SDK (`@magicfeedback/native`
  2.2.37+) sends a `code` with each submit error; the popup only looked at the text, so any
  error containing "No response" read as "required question" (also a send the API did not
  save) and every other error showed the generic message. The popup now reads the code, like the
  Web SDK: `REQUIRED` shows the required message, the new `INVALID_EMAIL` (2.2.39) shows "Please
  enter a valid email address." (translated in all 28 locales), and the rest show the submit
  error. Without a code it keeps matching the text. Asked by Lemvigh-Müller: an email with a typo
  showed "Please answer the question".
- **A failed popups download is retried instead of losing the popup for the session.** At
  start-up the SDK downloads the popups of the public key; taps and events that arrive before
  are kept and replayed. If that request failed once (for example a brief loss of signal at
  start-up), the SDK dropped them and never tried again, so no popup showed until the next app
  start. The request is now retried twice (after 2 s and 5 s) and the pending taps and events
  are kept until the last attempt. Found while investigating the release validation on Android 8.

- **The "Delay (seconds)" set in the Admin is honoured for every trigger type** (reported by
  MOM: an event trigger with a 60 s delay showed the popup at once). `event`, `click`, `scroll`
  and `time_on_page` ignored `trigger.delaySeconds`, and `exit` read its delay from `value`, which
  the Admin saves as 0 (the delay lives in `delaySeconds`), so exit popups made in the Admin never
  waited. Now the delay counts from the moment the trigger fires (for `time_on_page`, after the
  time on page; for `exit`, on the next screen as before). Exit popups made before `delaySeconds`
  existed, with the delay in `value`, keep working. While a popup waits: firing the same trigger
  again neither restarts nor duplicates it; `setPath()` to another screen or `onBackground()`
  cancels it; and when it is due everything is checked again (segments, language, cooldowns), it
  is dropped if the same popup was shown in the meantime, and if another popup is open it is
  skipped without effects, as before. 0 or no delay = at once, as before. Pending delays live in
  memory only. Parity with web 1.19.0. `Trigger.TimeOnPage`, `Scroll`, `Event` and `Click` gain a
  `delaySeconds` property; their old constructors stay (also from Swift). Tests:
  `TriggerDelayTest`, `TriggerDelayApiPayloadTest`; Maestro `rate-delay` and `rate-delay-cancel` (DEV scenario `rate-delay`,
  event + 8 s).

- **Release gate: a skipped check no longer hides the result that was tested.** Editing a release
  pull request after it was merged starts the release check again with its jobs skipped, and the
  publish workflow took that skipped "Release dry run" as the result. The gate now takes the
  latest run that was not skipped (`latestRun` in `scripts/release/metadata.mjs`).

## 0.7.9 - 2026-11-04

### Fixed

- **iOS: a survey taller than its box can be scrolled again.** The survey's WebView sat inside
  the popup's scrollable middle with the default (cooperative) touch handling: the middle took
  every vertical drag, could not move because its content already fitted, and the WebView never
  scrolled. On a small iPhone (SE) the 0–10 scale, shown as a vertical list there, could not be
  scrolled past 3, so 4–10 could not be chosen. The survey now gets its touches directly and
  scrolls its own content; its content stays available to VoiceOver. The console bridge of the
  iOS WebView also drops optional chaining (iOS 13.0–13.3).

- **iOS: the keyboard no longer covers the popup's Back and Send.** The SDK relied on the Compose
  view controller to move the focused field above the keyboard, but the survey's text field lives
  in a WKWebView, which Compose does not see as focused: nothing moved, and on a free-text page
  (focused on its own after Next) the keyboard covered the footer until it was dismissed. Seen on
  every iPhone in the device matrix (iPhone SE to iPhone 17). The popup now keeps itself above the
  keyboard with the IME inset, as on Android, and the view controller no longer shifts the view on
  focus, so it is not moved twice.

- **The close button (X) stays visible when the survey does not fit.** With a tall survey page,
  the whole card scrolled, and after a "required" message it scrolled to the bottom on its own:
  the title and the X went out of view, so the popup could not be closed without scrolling back
  up. The title row and the buttons now stay fixed and only the content in between scrolls.
  Found by the end-to-end tests on iOS.
- **The popup's Send, Back, close and Start work on older WebViews.** The native buttons ran
  `window.DeepdotsActions?.send()` in the survey; a WebView older than Chrome 80 (Android 8–10
  phones whose WebView was never updated) and iOS 13.0–13.3 reject optional chaining with a
  `SyntaxError`, so the button did nothing and pages that need Send never moved on (the rating
  page worked because it advances by itself). The calls are now plain ES5, and a test fails if
  the survey's scripts use `?.` or `??` again. Found by the local device matrix on Android 8.
- **Android 8–10: the keyboard no longer covers the popup's Back and Send.** The popup is mounted
  on the window's decor view, outside the content the Activity resizes, and before Android 11 the
  keyboard was not reported to it as an inset, so `imePadding()` was 0 and the footer stayed
  under the keyboard. On those versions the popup now measures the keyboard from the window's
  visible frame and moves above it; Android 11+ keeps using the IME inset.

- **iOS: a popup at the top no longer goes under the status bar.** With a top position and a tall
  survey, the card was laid out from the very top of the screen: the title sat on the clock and
  the close button (X) under the battery icon, where it could not be tapped. The card now stays
  inside the safe area (status bar, Dynamic Island / notch, home indicator); the dimmed backdrop
  still covers the whole screen. Found by the new end-to-end tests.

## 0.7.8 - 2026-11-03

### Fixed

- **A time-on-screen popup is scheduled once, not twice.** Every popup was normalised twice when
  it was loaded, and the second pass added its trigger again: a `time_on_page` trigger that the
  API sends once started two timers that fired together. Up to 0.7.5 this could show the same
  popup twice at app start (one under the other); 0.7.6 and 0.7.7 already hid the second one
  with the "one popup at a time" check, and now it is not requested at all. Display conditions were duplicated
  the same way (without effect).

## 0.7.7 - 2026-11-03

### Fixed

- **iOS: a popup triggered at app start is no longer lost.** When an event fired right after
  `init()` (or a queued event was replayed when the popups arrived) before the host's view
  controller was in a window, UIKit refused the presentation silently while the popup was already
  counted as shown, so it was not shown again. The popup now waits until the view controller is in
  a window, as it already did for a host alert.
- **No Back button on the first screen after a failed Send.** Tapping Send on the first screen
  without answering a required question (or when the send failed) switched the footer to Back +
  Send, with a Back that led nowhere, and the "required" message disappeared at once. A failed
  send does not change page any more, so the footer stays as it was and the message stays
  visible. Same behaviour as the web and React Native popups. Reported on iOS with 0.7.5 / 0.7.6.

## 0.7.6 - 2026-11-02

### Fixed

- **A tap aimed at the X no longer answers the survey when the survey loads late.** When the
  survey takes longer than the 1.2 s reveal ceiling (cold WebView, slow network), the popup opens
  with the spinner on a small card; when the survey arrives the card grows and re-centres, so the
  X moves away from under the user's finger. A tap meant for the X could land on a rating option,
  which moves on by itself: the popup sent an answer the user never gave, went to the next page
  and, if that page was a free-text question, opened the keyboard. Seen on an iPad (A16) / iOS 18
  simulator in the test-apps matrix. A survey that arrives after the popup is already visible now
  ignores touches for 600 ms; surveys that load before the popup opens are not affected. Both
  Android and iOS (the survey HTML is shared).
- **One popup at a time: a trigger that arrives while a popup is open no longer shows it again.**
  The SDK had no "a popup is already open" check. An event, click or exit trigger that matched
  while its popup was on screen drew the same popup a second time on top of it, and reported
  `PopupShown` and `SHOWED` twice. Back-to-back triggers were already merged by the queue; the
  ones that arrived after the popup opened were not. Now, while a popup of the SDK is open (or
  waiting for a host dialog to close), other shows are skipped without side effects: no
  `PopupShown`, no `SHOWED`, no cooldown spent. The check looks at the window itself (the
  popup's container on Android, its view controller on iOS), so a popup that went away without
  its actions (Activity destroyed, `close()`) never blocks later ones. Same rule as the web SDK
  since 1.17.2. Found by the native functional regression suite (MF-3246).
- **Android: the popup survives a rotation.** The popup is mounted on the Activity's window. When
  the Activity was recreated by a configuration change (rotating the phone, resizing the window in
  split screen, switching dark mode) the window went away with it and the popup disappeared
  without being closed: `SHOWED` was already counted and the survey was lost. The SDK now follows
  the Activity and mounts the same popup again on the recreated one, with the same callbacks: it
  is not a new popup (no second `PopupShown` or `SHOWED`). The survey starts again from its first
  question, since the WebView state does not survive. A popup closed by its actions or by
  `close()`, or an Activity that finishes for good, is not followed. iOS was not affected. Found by
  the native functional regression suite (MF-3246).
- **A popup whose title wraps to two lines shows its close (X) button again.** The title took
  the whole width of the header row and the X was drawn 0 px wide, so it disappeared. Its touch
  area stayed in place, so a tap where the X should be still closed the popup, but nobody could
  see it; on iOS, with no system Back and taps outside doing nothing since 0.7.2, the popup
  looked impossible to close without finishing the survey. It showed on any platform as soon as the title
  wrapped (a long title, a narrow screen or a large system font); the native test apps found it
  on iOS with "Tell us what you think of this product". The title now takes the space the X
  leaves and wraps there.

## 0.7.5 - 2026-10-29

### Fixed

- **iOS 16 and older: closing a popup no longer crashes the app when accessibility is on.**
  Compose Multiplatform 1.9.1 cleared an iOS 17-only accessibility property
  (`automationElements`) when the popup's UI was disposed, without checking the iOS version. On
  iOS 13–16, with VoiceOver, Switch Control, Voice Control or UI test automation active, the app
  terminated with `-[AccessibilityElement setAutomationElements:]: unrecognized selector` when a
  popup closed. Found by the native test-apps matrix on an iOS 16.4 simulator. The SDK now uses
  Compose Multiplatform 1.9.3, which checks the version
  ([compose-multiplatform-core#2541](https://github.com/JetBrains/compose-multiplatform-core/pull/2541)).
  iOS 17 and later, and users without accessibility features, were not affected.

## 0.7.4 - 2026-10-29

### Added

- **Every release says what it is compatible with, and what exactly was published.** The
  GitHub Release of each version now carries, next to the AAR, the XCFramework zip, its
  `SHA256SUMS`, the compatibility manifest (`release/compatibility.json`: Android `minSdk`,
  iOS minimum, the `@magicfeedback/native` version the survey runs, the configuration
  schema, known issues) and `release.json` (commit, sha256 of each artifact, where it was
  published, the checks that passed and who approved it). A release without a version bump,
  release notes or a valid manifest is no longer published. See `docs/VERSIONING.md`, which
  also states which versions are supported.

### Fixed

- **Popups segmented by language (`segments.lang`) are only shown to that language.** The SDK
  read the list from the API but never applied it, so a popup configured for, say, Danish users
  was shown to everyone, and two popups on the same trigger for different languages were both
  queued. The current language is the one the SDK already reports to analytics: the app's
  `provideLang`, or the device locale when that returns nothing. It matches by prefix and
  ignores case (`en-US` matches `en`), the same rules as the web SDK. A popup without a
  language list is shown to everyone, as before, and so is every popup when no language can be
  resolved.
  **Behaviour change:** a popup with `segments.lang` no longer reaches users whose app or device
  language is not in its list. If your app passes no `provideLang`, the device language decides.

## 0.7.3 - 2026-10-23

### Fixed

- **`setContactAttributes()` retries after a failed send.** The SDK only sends contact
  attributes when they change, and a non-2xx response from `POST /sdk/popups/contact` still
  recorded them as sent, so they were not sent again until a value changed. Now they are only
  recorded once the API accepts them, and the next call retries. `setContactAttributes()`
  returns `false` when the send fails.
- **Contact attributes are sent for every user on a shared device.** The "last sent" record
  did not include the user, so after `setUserId()` a second user with the same attributes as
  the previous one never sent theirs. After upgrading, each user's attributes are sent once
  more on the next call.

## 0.7.2 - 2026-10-23

### Fixed

- **A popup whose survey cannot load can be closed again.** Two problems added up. On
  Android the survey `WebView` had no size of its own, so while the survey had not drawn
  anything (loading, or failed) it measured 0 px high, and a 0 px `WebView` painted its white
  background over the popup header, X included. And when `@magicfeedback/native` reported a
  failed load (unknown key or product, no network) the survey HTML forwarded it as a normal
  load, so the popup showed a Send button over an empty survey. Now the `WebView` fills its
  slot, a failed load reaches the popup as an error, and the popup shows a translated notice
  ("We couldn't load this survey.") with the X and a Cancel button, both closing it. Before,
  on Android the only way out was the system Back. The Cancel button and
  the survey's own close no longer depend on the API sending `actions.decline`: without it they
  did nothing.
- **Taps outside the popup no longer reach the app underneath.** The dimmed backdrop looked
  modal but let touches through, so with a popup open the user could press host buttons behind
  it. The backdrop now swallows them; taps on the popup itself are unchanged.
- **Android: a popup no longer opens under a host dialog or bottom sheet.** The popup is drawn
  in the Activity window, and a dialog, bottom sheet or picker is another window on top of it,
  so a popup triggered while one was open showed up under its scrim and could not be used. When
  the Activity window does not have the focus (a host modal is open), the popup now waits and
  opens as soon as the modal closes. `close()` / `Deepdots.dismiss` also cancel a popup that is
  waiting.
- **Android: the system Back with the keyboard open only hides the keyboard.** The popup's
  predictive-back callback is registered with `PRIORITY_OVERLAY`, which also outranks the
  keyboard's, so a single Back while typing in the survey hid the keyboard and closed the popup
  (counted as declined, the text lost). Now, with the keyboard visible, Back hides it and the
  popup stays; the next Back closes it as before.
- **Android: the keyboard no longer covers the popup's buttons.** The popup lives in the
  `decorView`, outside the content the Activity resizes, so while typing the footer (Send) was
  under the keyboard. The card is now laid out in the space above it. iOS is unchanged (Compose
  already moves the focused content there).
- **iOS: the popup no longer crashes the app when `Info.plist` lacks
  `CADisableMinimumFrameDurationOnPhone`.** Compose Multiplatform checks that key when the popup's
  view controller is created and throws an uncaught exception if it is missing or `false`, on any
  iPhone. The SDK now turns that check off: without the key the popup animates at 60 Hz on
  ProMotion screens instead of 120 Hz. Adding the key is still recommended, but no longer required.
- **iOS: a popup is no longer lost when the host is presenting something.** The popup was presented
  from the context's view controller (usually the window's root). If that controller was already
  presenting a sheet or a full-screen screen, UIKit refused silently: the popup counted as shown
  (`PopupShown`, the report to the backend, the cooldown) and nobody saw it. It is now presented
  from the top of the presented chain, so it shows over sheets and full-screen screens; with a host
  alert on top, it waits until the alert is closed. `close()` / `Deepdots.dismiss` cancel a popup
  that is waiting.
- **Android: apps that minify their release build (R8) compile again.** The AAR shipped without
  consumer ProGuard rules (the file existed at the repo root but was not wired to the module),
  and R8 failed with `Missing class org.slf4j.impl.StaticLoggerBinder`, pulled in by Ktor. The
  rules now travel inside the AAR: they keep the SDK classes and silence that optional slf4j
  binder.

## 0.7.1 - 2026-10-19

### Added

- **`deepdots_page_view` carries the real `path`** next to the normalised `screen`
  (`/orders/42` where `screen` says `/orders/:id`), the same values as the web SDK. A move
  between two items of the same screen (`/orders/1` → `/orders/2`) is now a visit of its own;
  only a change in the query is still ignored.

### Fixed

- **Android: the popup no longer stays invisible and blocks the screen.** When the survey
  loaded before the 1.2 s reveal ceiling (a fast device, or a WebView already warm), its
  `ready` message arrived on the WebView's `JavaBridge` thread and the SDK showed the popup
  container from there. Android threw `CalledFromWrongThreadException` half-way: the container
  was left `VISIBLE` (eating every touch) but never redrawn, so the user saw nothing until
  something else forced a redraw. Survey bridge events are now handled on the main thread, and
  the container is shown with `post`.
- **Android: the survey now runs the `@magicfeedback/native` version the SDK pins (2.2.31).**
  The survey HTML loads the vendored bundle first and only falls back to the CDN, and on
  Android the vendored one always loads; it was still 2.2.4. Among other things, the numeric
  rating put the scale text inside the first and last chips ("1 = Very bad") instead of below
  the row. The vendored bundle (Android and iOS) is updated and a test keeps it in sync with the
  CDN version.

- **The last screen of a session is no longer lost when the session never closes.**
  `deepdots_page_view` goes out when the user *leaves* a screen or `onBackground()` closes the
  session, and the 5-minute heartbeat only sent `deepdots_user_engagement`, which carried no
  screen. When the close never arrives (the app is killed in the foreground: a crash, an OOM,
  or swiped away from the iOS app switcher without going through the background; or the
  system suspends it before the closing request goes out), the backend closes the record
  with only what it has, so a one-screen visit had no page view at all and a longer one lost
  its last screen. Every heartbeat `deepdots_user_engagement` now also carries the screen the
  user is on: `screen` and `path` (the same values its page view will carry) and
  `screen_seconds` (time on that screen so far, measured like the page view's
  `duration_seconds`); the three come together or not at all. The engagement sent while
  closing the session carries none of them, because that screen has just got its page view.
  No extra page views are emitted, so nothing is counted twice; the event name and its
  `engagement_time_msec` are unchanged. Same params and rules as the web SDK; the journey
  builder uses them to add the missing screen.
- **The screen the user comes back to from the background is counted again.**
  `onBackground()` closed the current screen, but `onForeground()` did not resume it, so the
  screen the app returned to had no page view and, on the next `setPath()`, the new screen
  was taken as the first one. The new session now resumes the last `setPath()` screen,
  counted from the moment it opens, and emits its page view when the user leaves it or the
  app goes to the background again. The same applies after `setUserId()` and
  `setTrackingEnabled(true)`. Same as the web SDK's `restart()`.
- **iOS: the closing batch asks for time to finish.** The request with the page view of the
  last screen and the `session_end` goes out in `onBackground()`, and iOS could suspend the
  app before it completed. It now runs inside a `UIApplication` background task that ends
  as soon as the request finishes (or fails). Android is unchanged.

## 0.7.0 - 2026-10-16

### Added

- **`deepdots_session_start` says why the session started**, in a new `reason` param.
  The SDK closes the session when the app goes to background and opens a new one when it
  comes back, so "sessions that started on this screen" counted every return from the
  background as if the app had just been launched. With the reason, analytics can tell
  them apart: `cold_start` (`init()`, the app was launched), `foreground` (`onForeground()`
  after the previous session was closed), `tracking_enabled` (`setTrackingEnabled(true)`)
  and `user_change` (`setUserId()`). Same values as the web SDK where the meaning is the
  same. The event name and every other event are unchanged; consumers that ignore the
  param keep working.
- **Focus on text questions.** When the first question of a page is a text
  field (text, long text, email or number), the cursor is placed in it after
  Start, Next or Back. When the popup opens nothing is focused on touch
  devices, so the keyboard never pops up over a popup the user has not touched.
  Same rule as the web SDK. The focus comes from `@magicfeedback/native` 2.2.31
  (its `autofocus: 'navigation'` option), which the WebView already loads.
  Whether iOS and Android open the keyboard for it is not verified on a device
  yet.
- **Multi-language surveys.** The survey WebView asks `@magicfeedback/native` for
  the language the host passes in `InitOptions.provideLang` or, without it, the
  device language (`generate({ lang })`). When the survey does not have that
  language, the API serves the survey's default. The popup chrome (buttons,
  progress, accessibility labels) follows the language native reports it is
  showing. Same behaviour as the web SDK.
- **The id of the feedback a session becomes is readable.**
  `DeepdotsPopups.getFeedbackSessionId()` returns the `sessionId` that
  `POST /sdk/feedback` returned for the open analytics session, which the API
  stores as `sdkSessionId` on its feedback, and
  `InitOptions.onFeedbackSession` reports it as a `FeedbackSession` with
  status `Open` when the session's first batch is accepted and `Closed` when
  the closing one is. A host can hand it to its backend to find that feedback
  and add data to it. Until now the SDK kept it internal. Same API as the web
  SDK (`getFeedbackSessionId()` / `onFeedbackSession`).

### Fixed

- **Android: the popup now shows on any `Activity`, not only on a
  `ComponentActivity`.** With a plain `android.app.Activity` (notably Flutter's
  default `FlutterActivity`) the popup silently never appeared. When the host
  activity does not provide the view-tree lifecycle/saved-state owners, the SDK
  now installs its own, scoped to the popup and destroyed when it closes.
  `ComponentActivity` hosts (AppCompat, FragmentActivity, FlutterFragmentActivity)
  behave exactly as before.
- **Android: the system Back closes the popup.** While the popup is visible,
  Back (button, gesture and predictive back on API 33+) closes it through the
  same path as the close (X) button, so status, cooldown and events are
  identical; it no longer reaches the host (a Flutter host used to finish the
  whole Activity). Before the popup is revealed and after it closes, Back goes
  to the host as usual. iOS has no system Back, nothing changes there.
- **Triggers fired before the popups load are no longer lost.** `init()` fetches
  the popup definitions asynchronously, and a `triggerEvent` (or `triggerClick`,
  a screen exit or a scroll) fired in that window was dropped with
  `No eligible event popup`, even when the matching popup arrived milliseconds
  later. They are now buffered (up to 20, oldest dropped first) and replayed in
  order once the definitions arrive, through the normal evaluation, so segments,
  cooldowns and conditions apply as usual. If the fetch fails, the buffer is
  discarded. Triggers fired after loading behave as before.
- **iOS: `close()` / `Deepdots.dismiss()` only close the SDK popup.** They used to
  dismiss whatever view controller was presented over the context, so calling them
  while the host had its own modal open (a picker, a share sheet) closed the host's
  modal instead. The popup view controller is now tagged (`restorationIdentifier`,
  the iOS twin of the Android container tag) and only that one is dismissed.
- **The survey's load notice no longer reaches the host as `popup_clicked`.** The
  WebView sent the survey's style, language and progress under the name
  `popup_clicked`, so every opening (even one whose survey then failed to load)
  produced a false click in the host's `PopupClicked` listener. It now travels
  as `loaded` and stays inside the SDK; a bridge `popup_clicked` without an
  `action` is ignored. Real interactions still emit `PopupClicked` as before.
  Same rule as the web SDK.
- **A session closed while its first batch was still in flight no longer comes
  back.** The closing batch (`onBackground()`) does not wait for the first one,
  and when the first one's response arrived afterwards the SDK cached its
  `sessionId` again: the closed session looked open, and the next session wrote
  into that old record. That response is now ignored.
- **A 4xx on `POST /sdk/feedback` is no longer mistaken for an accepted batch.**
  `DefaultPopupsService.postFeedback` now throws `RejectedFeedbackException`
  (after logging it, as before) instead of returning `null`; the batch is still
  dropped, not retried.

## 0.6.2 - 2026-10-08

### Changed

- **Surveys SDK `@magicfeedback/native` 2.2.31 in the WebView** (was 2.2.22). Picking an
  answer that moves the survey on by itself (Yes/No, a single choice, a rating) now waits
  300 ms, so the respondent sees the option selected before the next page; tapping another
  option inside that time sends only the last one, once. Reported by a customer on iOS with
  0.6.1: tapping "Nej" jumped to the next question straight away. A question can also have
  that behaviour turned off (`autoAdvance: false`), and then the respondent presses Next.
  Other survey changes since 2.2.22: a double tap no longer answers the next page (taps
  are ignored for 400 ms after a page change), an 11-point rating stacks into a column when
  the card is too narrow for 44 px options, and finishing a survey no longer logs an error.
  The survey stylesheet moves with it to `@magicfeedback/popup-sdk` 1.10.0 (copied from
  2.2.31): a matrix in a narrow card shows one statement at a time with its options stacked
  instead of a table cut off at the side, and an option no longer looks selected on touch
  because of a leftover hover.
- **Smoother page changes inside the survey.** Moving to the next page (also when a
  question auto-advances, such as a Yes/No or a rating) made the card jump: the footer
  disappeared while the page was sent, a white veil with a spinner covered the whole card
  even when the page arrived in 200 ms, and the card snapped to every intermediate height
  the survey reported. Now the footer stays in place (its buttons do not respond while the
  page is sent), the card keeps its height until the new page arrives and then resizes with
  a short transition, the progress bar folds away on the completion screen instead of
  vanishing, and the spinner only appears, over the survey area, if the page takes longer
  than 400 ms. Reported by a customer on iOS with 0.6.1.

## 0.6.1 - 2026-10-06

### Fixed

- **The survey's end screen replaces the last question.** On completion the
  thank-you message used to appear below the last question, which stayed on
  screen, and was cut off because the WebView kept the question's height. The
  `@magicfeedback/native` survey renames the element the popup looked it up by,
  so the popup lost track of it once the survey loaded. It now relies on its own
  wrappers: the form is hidden, the message shows on its own, and the card
  fits its content on every page (it did not resize between pages either).
- **Survey options no longer look selected before the user taps them.** WebKit
  keeps `:hover` on the last point touched inside the WebView, and the Send
  button is native, so the option of the next page that landed on that point
  showed the brand border and a grey fill. The survey stylesheet now comes from
  popup-sdk 1.9.0, where hover styles only apply to devices that can hover.
- **Exit popups with no delay are no longer lost, or queued twice.** When the
  route changed, the popup was handed to a background thread before the SDK
  recorded the new route. If that thread ran first, it still saw the previous
  route, took the popup for "route did not change" and dropped it; or both
  threads queued it at once and corrupted the popup queue. The popup queues are
  now guarded by a lock and an exit popup with no delay is shown on the caller's
  thread, once the new route is set. Android and iOS only: JavaScript is
  single-threaded, so the web SDK is not affected.
- **The iOS example app builds again** (it was missing `InitOptions.geolocation`).
## 0.6.0 - 2026-10-05

Parity with Popup Web SDK 1.6.0 to 1.8.4 for everything that applies to the
native (Compose) chrome.

### Added

- **The popup chrome follows the survey's language.** Buttons, the progress
  label (`Question X of Y`), the follow-up label, the error notices and the
  accessibility labels of the close button and the spinner are translated into
  the 11 languages the platform offers for a survey (en, es, da, fi, no, sv, ar,
  bn, de, pt, fr) plus zh-CN. Priority: `actions.*.label` from the API > the
  survey's language > the device language (`provideLang`) > English. A survey in
  Danish on a phone set to English now shows a Danish footer.
- **Right-to-left chrome for Arabic surveys.** The chrome's `LayoutDirection`
  follows the same language that picks the texts, so header, footer and progress
  bar mirror together with the survey content.
- **`segments.excludedPaths`.** Paths where a popup must not be shown, next to
  `segments.path`. An exclusion wins over an inclusion and also applies without
  `path`. Exit popups are checked against the excluded paths both when they are
  queued and when they are shown.
- **`InitOptions.geolocation`** (default `true`). With `false` the SDK neither
  looks up the country/city by IP nor uses a cached value.

### Changed

- **The popup opens already painted.** The card is mounted invisible while the
  survey loads and is revealed once the question (and its images) are on
  screen, with a 1.2 s ceiling after which it opens with the spinner as before.
  On iOS the popup is now presented full screen over the app (scrim + card, as
  on Android and web) instead of as a sheet.
- **The card fits the survey.** The survey area takes the height of its content
  (between 120 dp and 72% of the card, scrolling above that), and its content is
  aligned with the logo and the progress bar instead of being indented ~38 px.
- **The survey uses the brand colour.** When the integration does not set
  `primaryColor`, rating chips, borders, focus and selection use
  `buttonPrimaryColor` instead of the package's default blue-grey.
- **The logo sits above the progress bar** (header, logo, bar, question).
- **Surveys SDK `@magicfeedback/native` 2.2.22 in the WebView**, and the survey
  stylesheet is pinned to `@magicfeedback/popup-sdk@1.7.0`. It used to be
  loaded without a version, so every web release changed the CSS of apps
  already shipped.
- **The analytics dry-run log only appears with `debug = true`.** Without
  `InitOptions.analytics` the SDK sends nothing and used to print the would-be
  payload of every batch (`[DeepdotsAnalytics] (dry-run · NOT sent · no
  init.analytics) …`) to the host app's log, even in production. It now goes
  through the same `debug` gate as the rest of the SDK logs.
- **IP geolocation only when it will be sent.** The lookup to ipapi.co /
  ipwho.is / ipinfo.io ran on every `init()`, also without `analytics`
  configured, with tracking disabled and with a fresh 30-day cache. It now runs
  only with `analytics` configured, tracking enabled and the cache missing or
  expired, at most once per instance (or on `setTrackingEnabled(true)` if
  consent comes later).

### Fixed

- **The survey no longer accepts taps while a page is being sent.** During the
  transition between pages the spinner was shown but options could still be
  changed. The answer for that page had already been sent, so the change was
  lost while the user believed it had been recorded.
- **Analytics sessions of an app left open in the foreground are no longer closed as
  abandoned.** The backend closes a session after 60 min without batches (Run_Jobs
  `incomplete-surveys`), but an app sitting on one screen sent nothing: a page view is
  emitted on leaving a screen and engagement only on going to the background. The session
  was closed with just its `deepdots_session_start`. The periodic flush now emits the
  accumulated engagement at least every 5 minutes while the app is in the foreground.
  The web session timeout for hidden tabs does not apply here: going to the background
  already ends the session.
- **iOS demo app** passes the `InitOptions` parameters it was missing.

### Not included

- Page views carrying the real path next to the normalized screen (Popup Web
  SDK 1.8.5) is not ported yet.

## 0.5.0 - 2026-08-14

Parity with Popup Web SDK 1.5.0 for everything that applies to the native
(Compose) chrome.

### Added

- **`InitOptions.showProgressBar`** — a `Question X of Y` label with a progress
  bar under the popup header. `null` (default) follows the `showProgressBar`
  configured for the survey in the platform; `true` / `false` force it. It also
  respects the survey's `progressUnit` (question count or percentage),
  `showProgressUnit` and `loadingBarColor`, and stays hidden on the start
  screen, on the completion screen, and when the survey has a single page.
  - Logic lives in `ui/ProgressBarState.kt` as pure functions so it is unit
    tested the same way as on Web.

### Fixed

- **The Back button never appeared when the next screen was a dynamic
  follow-up question.** The previous check was `total > 1 && progress in 1
  until total`, and follow-ups are not part of the page graph: they add 0.5 to
  `progress` and leave `total` untouched, so a single-question survey with a
  follow-up never satisfied it. Navigation state is now driven by how many
  pages the user has actually advanced. A validation or submit error no longer
  forces the "next" state either — it recalculates from that depth.
- **The survey's completion screen showed a generic message instead of the one
  configured in the platform.** The survey WebView now passes
  `addSuccessScreen:false` and renders `style.successMessage` itself, so the
  thank-you screen appears as designed, image included. Previously it was drawn
  by `renderSuccess` in `@magicfeedback/native`, which uses `textContent` (so
  HTML from the platform's editor could never render) and falls back to a
  literal that ignores the survey's style.

### Not included

- **`surveyCss`** (host-supplied CSS for the survey), added in Popup Web 1.5.0,
  is not ported: the native chrome is Compose rather than HTML, so there is no
  popup stylesheet to inject into. Use the popup style from the platform
  (`theme`, `position`, `font`) for native.

### Distribution

- The Android **AAR is no longer versioned in the repository**. It had been
  frozen at 0.2.2 while 0.3.0, 0.4.0 and 0.5.0 shipped, so anyone taking it
  from the repo got stale code. It is now published as a GitHub Release asset,
  with Maven Central remaining the primary channel
  (`scripts/prepare_maven_upload_zip.sh`).

### Release follow-ups

- Upload the signed Android bundle to Sonatype Central Portal.
- Build `DeepdotsSDK-0.5.0.xcframework.zip`, attach it to the `0.5.0` release of
  `MagicFeedback/DeepdotsSDK-SPM`, and bump `spm/Package.swift` — it still
  points at **0.3.0**.

## 0.4.0 - 2026-08-05

### Migration

- **Analytics events generated by the SDK are now prefixed `deepdots_`**
  (`deepdots_page_view`, `deepdots_session_start`, `deepdots_message`, …).
  Anything consuming these events downstream — dashboards, BigQuery queries,
  warehouse models — must be updated to the new names. Events you send with
  `track(name, params)` are unaffected.
- **`onBackground()` is now the end of an analytics session**, not just a flush.
  Call it from `Activity.onStop` / `applicationDidEnterBackground` only. Do
  **not** call it from `onPause` / `willResignActive`: on iOS the `inactive`
  state is transient (an incoming call, the app switcher) and would split one
  session in two. `onForeground()` opens a new session.

### Added

- **Custom font for the native chrome and the survey.** `PopupStyle.font`
  (`family` plus an optional `url`) now applies to the popup title, buttons and
  form controls as well as to the survey inside the WebView. Fonts are fetched
  once and cached per session; `family` is sanitized and a `url` is only
  accepted over `http(s)` / `data:`.
- **`InitOptions.renderChrome`** — default `true`. With `false` the popup
  renders without the scrim and the card so the host controls the visual frame.
  The survey stays fully functional. Note that on native the SDK still mounts
  the full-screen overlay itself; the flag removes the scrim and card, it does
  not hand the container over.
- **Crash reporting.** `reportError()` plus managed handlers
  (`UncaughtExceptionHandler` on Android, `NSSetUncaughtExceptionHandler` on
  iOS). Crashes are queued and replayed on the next launch. The iOS handler
  deliberately does not chain to a previously installed handler; the limitation
  is documented in the source.
- **Messaging metrics.** `trackMessage()` emits `deepdots_message` for push and
  in-app funnels, guarded by `MessageGuard`: it drops unknown channels,
  duplicate `(message_id, stage)` pairs, and the same `message_id` appearing on
  two channels, which otherwise produced impossible conversion rates. A rejected
  call always logs why.
- **`trackMeaningfulInteraction()`** for Product Effectiveness metrics.
- **Session lifecycle and identity.** `endSession()`, `setUserId(id)` (closes
  the previous user's session before switching), and a final batch sent with
  `completed:true` so the backend can tell a session actually ended.
- **`setMetric(key, value)`** for host-measured values, sent in a dedicated
  `metrics` field.
- **Persistent storage by default.** `user_id` now survives app restarts with
  no host configuration (`SharedPreferences` on Android via an auto-captured
  application context, `NSUserDefaults` on iOS). Without it every launch
  counted as a new user. Hosts can still inject their own `KeyValueStorage`.
- **Device, language and geo context** in the analytics envelope, and
  `setContactAttributes()` for host-known user attributes.
- **Concurrent mini-services** — `exitMiniService(name)` closes the right one.

### Changed

- SDK console output is now in English throughout, matching the Web SDK.
- Delivery reliability for the analytics channel: `5xx`/`408`/`429` re-queue the
  batch, `4xx` is logged with status and body and discarded, and batches are
  serialized until the backend has assigned a `sessionId` (two parallel posts
  created two records). Delivery is therefore **at-least-once**, so the backend
  must deduplicate by `(user_id, event name, timestamp)`.

### Fixed

- **iOS simulator test and framework builds failed to link.** Inside
  `binaries.all` the `name` is the binary's (`debugTest`, `releaseFramework`),
  not the target's, so the "not simulator" guard never matched and
  `-mios-version-min` leaked into the simulator link, which `ld` rejects.

## 0.3.0 - 2026-06-01

### Migration

- **iOS framework renamed `ComposeApp` → `DeepdotsSDK`.** Update your import
  and re-select the package product:
  - `import ComposeApp` → `import DeepdotsSDK`
  - In Xcode, remove the old `ComposeApp` product from your target and add the
    `DeepdotsSDK` product from the Swift package.
  - Objective-C consumers: exported class prefix changed `ComposeApp*` →
    `DeepdotsSDK*` (e.g. `ComposeAppDeepdotsPopups` → `DeepdotsSDKDeepdotsPopups`).
  - Swift type names are unchanged (`DeepdotsPopups`, `InitOptions`, …).
- **Backend: popup event statuses changed** (see "Changed" below) — the API
  must accept `SHOWED` / `PARTIAL` / `COMPLETED` (upper-case); `opened` is no
  longer sent.

### Added

- **`PARTIAL` popup event reported to the API.** The SDK now posts a `PARTIAL`
  status (`POST /sdk/popups`) the first time the user answers a question and
  advances (first non-error `after_submit` from the survey). Only one `PARTIAL`
  is sent per survey; further answered questions do not re-post. Previously the
  `partial` progress path existed only for local cooldown logic and was never
  exercised by the live survey, so the backend never received it.

### Changed

- **Popup event statuses sent to the API are now upper-case and aligned with
  the cooldown enum.** `POST /sdk/popups` now sends `SHOWED` / `PARTIAL` /
  `COMPLETED` (matching the `SHOWED`/`PARTIAL`/`COMPLETED` values the API
  already returns in popup cooldown conditions). The "popup shown" event status
  changed from `opened` to **`SHOWED`**, and the completion status from
  `completed` to **`COMPLETED`**. **Backend must accept the new values.**
  - When each is sent: `SHOWED` on popup display (`showDefinition`), `PARTIAL`
    on first answered question (`recordSurveyPartial`), `COMPLETED` on survey
    completion (`completeSurvey`).

### Fixed

- **Survey popup unreadable in system dark mode (iOS).** When the host device
  was in dark mode the survey area rendered with a black background and
  near-invisible text, while the popup card header stayed light. Root cause:
  the survey is hosted in a `WKWebView` via Compose's UIKit interop, which
  punches a transparent hole in the Compose canvas; with a transparent WebView
  the host view controller's background (black in system dark mode) showed
  through — it was **not** a `prefers-color-scheme` / CSS issue. The survey
  WebView now paints the popup's themed background as an opaque color, so the
  survey area always matches the rest of the popup. The same opaque themed
  background is applied on Android as a precaution. Also pins the survey
  document to `color-scheme: light` and forces the iOS WebView's
  `overrideUserInterfaceStyle` to light so native form controls don't adopt
  dark styling.
  - `SurveyView` now takes a `backgroundColor` parameter
    (`SurveyView.kt`, `PopupView.kt`, `SurveyView.ios.kt`,
    `SurveyView.android.kt`, `MagicFeedbackHtml.kt`).

> Note: true dark-mode theming of the survey is **not** included — the
> MagicFeedback web form has no dark variant (its stylesheet has no
> `prefers-color-scheme` rules and uses light-assumed text colors), so a dark
> background would make the survey text unreadable. Real dark support is
> tracked separately and requires theming the survey content layer first.

## 0.2.2

### Added

- Built-in localization for the SDK's default button labels (Send / Cancel /
  Start survey / Complete survey / Back). `provideLang` now drives the
  fallback used when `PopupDefinition.actions` does not supply an explicit
  label. Supported locales: `en`, `es`, `da`, `no` (incl. `nb` / `nn`), `sv`,
  `fi`, `zh-CN` (incl. `zh-Hans`). Region tags (`es-ES`, `nb-NO`, `zh-Hans`)
  and underscore variants (`es_419`) are accepted; unsupported locales fall
  back to English. Host- or server-supplied labels still take precedence.
- Public read-only `DeepdotsPopups.environment: Environment` property so
  host apps can assert at runtime which backend their `publicKey` is
  hitting. Reflects the value passed in `InitOptions.environment` and
  defaults to `Environment.Production` before `init()` is called.

### Fixed

- Survey WebView popups now wrap the form container with the `deepdots-popup`
  CSS class. The official popup stylesheet scopes most input, select,
  textarea, radio and focus rules under `.deepdots-popup`, so without this
  wrapper Android (and iOS) WebViews fell back to the platform's default
  user-agent styles. Symptoms reported by integrators included text inputs
  showing the orange WebView focus outline and rating questions rendering as
  a native multi-`<select>` with the default blue selection highlight. With
  the wrapper in place all scoped rules now apply correctly.

### Changed

- Bumped bundled `@magicfeedback/native` from `2.1.7-alpha.9` to the latest
  stable `2.2.4`. The CDN URLs (jsDelivr and unpkg) and the three local
  fallback bundles (`shared/src/androidMain/assets/magicfeedback/`,
  `shared/src/iosMain/resources/magicfeedback/`,
  `iosApp/iosApp/magicfeedback/`) have all been refreshed.
- `example-android` now depends on `:shared` via `project()` instead of the
  published Maven artifact so unreleased SDK changes are exercisable in the
  demo without first publishing a snapshot.
- `example-android` Login screen exposes a language picker for all seven
  supported locales, and the Home top bar surfaces the active environment
  and language as a subtitle (`env=… · lang=…`).
- Translated remaining Spanish KDocs and inline source comments to English
  across the public `commonMain` surface so IDE hover documentation reads
  in English for SDK consumers. The internal example
  `ui/example-ts-renderPopup.ts` was translated as well.
- Added a clarifying KDoc to `DeepdotsPopups.markSurveyAnswered()` noting
  that the SDK invokes it automatically on survey completion; hosts do not
  need to call it manually in normal flows.

### Documentation

- Documented the i18n behavior and the new `environment` getter in the
  English, Spanish, and Danish quickstart pages, and added a "Diagnostics"
  entry to the API reference.
- Removed the internal `Storage` / `KeyValueStorage` option from the public
  documentation (quickstart, models reference, server-mode guide). The SDK
  is designed for server mode where frequency caps are enforced by the
  backend; the in-memory cooldown cache is an internal detail and is no
  longer surfaced as a configurable knob.

## 0.2.0

### Breaking changes

- `InitOptions.debug` no longer controls the backend base URL. It now only controls
  SDK log output. Integrations that relied on `debug = true` to point the SDK at
  `https://api-dev.deepdots.com` must now opt in explicitly via the new
  `InitOptions.environment` field.

### Added

- `Environment { Production, Development }` enum exposed from
  `com.deepdots.sdk.models`.
- `InitOptions.environment: Environment?` — controls the backend base URL.
  Defaults to `Environment.Production` (`https://api.deepdots.com`). Set
  `Environment.Development` to hit `https://api-dev.deepdots.com`.

### Changed

- `SdkRuntime.env` is now derived from `InitOptions.environment` instead of
  `InitOptions.debug`. Combinations like `debug = true` with
  `environment = Environment.Production` now correctly emit SDK logs while
  talking to the production backend.
- Android and iOS demos (`example-android`, `example-android-local`,
  `iosApp/DeepdotsDemo.swift`) updated to set
  `environment = Environment.Development` so they keep pointing at the dev
  backend.
- Documentation (quickstart, server-mode guide) updated for English, Spanish
  and Danish to reflect the new field and the decoupling of `debug` from the
  environment.

### Migration

If you were relying on `debug = true` to hit the dev backend, add the new
field explicitly:

```kotlin
val options = InitOptions(
    debug = true,
    environment = Environment.Development,   // previously implied by debug = true
    mode = Mode.Server,
    popupOptions = PopupOptions(publicKey = "<your-public-key>")
)
```

To talk to production while keeping SDK logs on (previously impossible):

```kotlin
val options = InitOptions(
    debug = true,                            // logs on
    environment = Environment.Production,    // (or omit — it's the default)
    mode = Mode.Server,
    popupOptions = PopupOptions(publicKey = "<your-public-key>")
)
```

### Release follow-ups

- Publish `com.deepdots.sdk:shared-android:0.2.0` to Maven Central.
- Build `DeepdotsSDK-0.2.0.xcframework.zip`, upload it to the `0.2.0` release
  of `MagicFeedback/DeepdotsSDK-SPM`, then bump `spm/Package.swift` to the new
  URL and checksum.

## 0.1.7

- Last release before the `environment` / `debug` decoupling.
- See git history for prior changes.
