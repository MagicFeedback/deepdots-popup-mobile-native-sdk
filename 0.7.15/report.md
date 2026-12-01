# Deepdots | Popup SDK Release Validation Report

**SDK:** Deepdots native popup SDK **0.7.15** (Android `com.deepdots.sdk:shared-android:0.7.15` · iOS `DeepdotsSDK-SPM` 0.7.15)  
**Validation date:** 2026-12-01  
**Platforms:** iOS / Android  
**Overall status:** **PASSED**  
**Report type:** Automated release validation, generated from the CI test results (no manual edits)

---

## 1. Executive Summary

SDK 0.7.15 was validated as published (Maven Central and Swift Package Manager) inside dedicated native test applications that integrate the SDK the same way a customer app does.

Results ([CI run](https://github.com/MagicFeedback/deepdots-popup-mobile-native-sdk/actions/runs/46413282248/attempts/3)):

- **432** automated test executions on **16** configurations (7 iOS, 9 Android)
- **409** passed (2 on the automatic retry)
- **0** failed
- **23** not applicable on that platform
- Manual pass on real devices: **pending** (section 7)

**iOS:** PASSED · **Android:** PASSED

**Validation status:** **PASSED**

## 2. Test Results

| Test category | iOS | Android |
|---|---|---|
| SDK initialization and version check | PASS | PASS |
| Path-based triggers and excluded screens | PASS | PASS |
| Time-based triggers | PASS | PASS |
| Event and click triggers | PASS | PASS |
| Exit triggers | PASS | PASS |
| Re-display rules (cooldown) | PASS | PASS |
| Audience segmentation by language | PASS | PASS |
| Popup opening and closing | PASS | PASS |
| Survey rendering, interactions and submission | PASS | PASS |
| Navigation and app lifecycle (background / foreground, rotation) | PASS | PASS |
| Network failures and recovery | PASS | PASS |
| Detection check: a missing navigation event is caught | PASS | PASS |
| Survey SDK versions assigned in the Admin (DD-70) | PASS | PASS |
| Visual regression | AUTOMATED: screenshots of the popup states (iOS + Android, standard and small screen) compared with approved baselines by the job "Visual regression · <platform> · SDK local" (test-apps/visual/README.md). | AUTOMATED: screenshots of the popup states (iOS + Android, standard and small screen) compared with approved baselines by the job "Visual regression · <platform> · SDK local" (test-apps/visual/README.md). |

`—` = not part of that platform's suite.

<details><summary>Every test on every configuration</summary>

| Test | A26 phone debug | A26 phone release | A30 phone debug | A30 phone release | A34 phone debug | A34 phone release | A34 tablet debug | A36 phone debug | A36 phone release | iOS 16.4 iPhone SE (3rd generation) Debug | iOS 17.5 iPhone 15 Debug | iOS 18 iPad (A16) Debug | iOS 18 iPhone 16 Pro Debug no-frame-key | iOS 18 iPhone 16 Pro Max Debug | iOS 18 iPhone 16 Release | iOS 26 iPhone 17 Debug |
|---|---|---|---|---|---|---|---|---|---|---|---|---|---|---|---|---|
| 00-version | pass | pass | pass | pass | pass | pass | pass | pass | pass | pass | pass | pass | pass | pass | pass | pass |
| audience-lang | pass | pass | pass | pass | pass | pass | pass | pass | pass | pass | pass | pass | pass | pass | pass | pass |
| checkout-time | pass | pass | pass | pass | pass | pass | pass | pass | pass | pass | pass | pass | pass | pass | pass | pass |
| close-with-keyboard | pass | pass | pass | pass | pass | pass | pass | pass | pass | pass | pass | pass | pass | pass | pass | pass |
| exit-checkout | pass | pass | pass | pass | pass | pass | pass | pass | pass | pass | pass | pass | pass | pass | pass | pass |
| help-click | pass | pass | pass | pass | pass | pass | pass | pass | pass | pass | pass | pass | pass | pass | pass | pass |
| lang-da-shows | pass | pass | pass | pass | pass | pass | pass | pass | pass | retry | pass | retry | pass | pass | pass | pass |
| lang-en-hidden | pass | pass | pass | pass | pass | pass | pass | pass | pass | pass | pass | pass | pass | pass | pass | pass |
| lifecycle | pass | pass | pass | pass | pass | pass | pass | pass | pass | pass | pass | pass | pass | pass | pass | pass |
| missing-navigation | expected | expected | expected | expected | expected | expected | expected | expected | expected | expected | expected | expected | expected | expected | expected | expected |
| not-on-cart | pass | pass | pass | pass | pass | pass | pass | pass | pass | pass | pass | pass | pass | pass | pass | pass |
| offline | pass | pass | pass | pass | pass | pass | pass | pass | pass | skip | skip | skip | skip | skip | skip | skip |
| offline-open-popup | pass | pass | pass | pass | pass | pass | pass | pass | pass | skip | skip | skip | skip | skip | skip | skip |
| path-targeting | pass | pass | pass | pass | pass | pass | pass | pass | pass | pass | pass | pass | pass | pass | pass | pass |
| popups-error | pass | pass | pass | pass | pass | pass | pass | pass | pass | pass | pass | pass | pass | pass | pass | pass |
| rate-delay | pass | pass | pass | pass | pass | pass | pass | pass | pass | pass | pass | pass | pass | pass | pass | pass |
| rate-delay-cancel | pass | pass | pass | pass | pass | pass | pass | pass | pass | pass | pass | pass | pass | pass | pass | pass |
| rate-product | pass | pass | pass | pass | pass | pass | pass | pass | pass | pass | pass | pass | pass | pass | pass | pass |
| rate-product-close | pass | pass | pass | pass | pass | pass | pass | pass | pass | pass | pass | pass | pass | pass | pass | pass |
| rating-labels | pass | pass | pass | pass | pass | pass | pass | pass | pass | pass | pass | pass | pass | pass | pass | pass |
| redisplay | pass | pass | pass | pass | pass | pass | pass | pass | pass | pass | pass | pass | pass | pass | pass | pass |
| release-fixtures | pass | pass | pass | pass | pass | pass | pass | pass | pass | pass | pass | pass | pass | pass | pass | pass |
| slow-survey | skip | skip | pass | pass | pass | pass | pass | pass | pass | skip | skip | skip | skip | skip | skip | skip |
| survey-missing | pass | pass | pass | pass | pass | pass | pass | pass | pass | pass | pass | pass | pass | pass | pass | pass |
| survey-sdk-2.2.38 | pass | pass | pass | pass | pass | pass | pass | pass | pass | pass | pass | pass | pass | pass | pass | pass |
| survey-sdk-2.2.39 | pass | pass | pass | pass | pass | pass | pass | pass | pass | pass | pass | pass | pass | pass | pass | pass |
| survey-sdk-2.2.44 | pass | pass | pass | pass | pass | pass | pass | pass | pass | pass | pass | pass | pass | pass | pass | pass |

</details>

## 3. Tested Environments

| Platform | OS version | Device | Build | SDK resolved | Engine | Result |
|---|---|---|---|---|---|---|
| Android | API 26 | pixel_6 (emulator) | debug | 0.7.15 | WebView 69.0.3497.100 | PASS |
| Android | API 26 | pixel_6 (emulator) | release (R8) | 0.7.15 | WebView 69.0.3497.100 | PASS |
| Android | API 30 | pixel_6 (emulator) | debug | 0.7.15 | WebView 83.0.4103.106 | PASS |
| Android | API 30 | pixel_6 (emulator) | release (R8) | 0.7.15 | WebView 83.0.4103.106 | PASS |
| Android | API 34 | pixel_6 (emulator) | debug | 0.7.15 | WebView 113.0.5672.136 | PASS |
| Android | API 34 | pixel_6 (emulator) | release (R8) | 0.7.15 | WebView 113.0.5672.136 | PASS |
| Android | API 34 | pixel_tablet (emulator) | debug | 0.7.15 | WebView 113.0.5672.136 | PASS |
| Android | API 36 | pixel_6 (emulator) | debug | 0.7.15 | WebView 133.0.6943.137 | PASS |
| Android | API 36 | pixel_6 (emulator) | release (R8) | 0.7.15 | WebView 133.0.6943.137 | PASS |
| iOS | iOS-16-4 | iPhone SE (3rd generation) (simulator) | Debug · Xcode_16.4 | 0.7.15 | — | PASS |
| iOS | iOS-17-5 | iPhone 15 (simulator) | Debug · Xcode_16.4 | 0.7.15 | — | PASS |
| iOS | iOS-18-6 | iPad (A16) (simulator) | Debug · Xcode_16.4 | 0.7.15 | — | PASS |
| iOS | iOS-18-6 | iPhone 16 Pro (simulator) | Debug · Xcode_16.4 | 0.7.15 | — | PASS |
| iOS | iOS-18-6 | iPhone 16 Pro Max (simulator) | Debug · Xcode_16.4 | 0.7.15 | — | PASS |
| iOS | iOS-18-6 | iPhone 16 (simulator) | Release · Xcode_16.4 | 0.7.15 | — | PASS |
| iOS | iOS-26-2 | iPhone 17 (simulator) | Debug · Xcode_26.2 | 0.7.15 | — | PASS |

All automated tests ran against the Deepdots development environment with test companies only. No customer data was used, and each configuration fails if any request reaches the production API.

## 4. Critical Safety Validation

| Scenario | iOS | Android |
|---|---|---|
| Survey that cannot load: the popup can be closed and the app stays usable | PASS | PASS |
| Popup configuration that cannot load: no popup, the app stays usable | PASS | PASS |
| No network: no popup, the app stays usable | n/a | PASS |
| Network lost right after a popup is triggered | n/a | PASS |
| Slow network while the survey loads | n/a | PASS |
| Crash, freeze (ANR) or threading errors in the device log, and no request to production (every configuration) | None detected | None detected |

## 5. Detection Controls and Backward Compatibility

The test system has to prove it catches real problems. These controls run in every validation:

| Control | Result |
|---|---|
| Negative control: the bug customers saw on the control version is detected (control 0.7.0) | PASS |
| R8 control: the control version fails a minified release build, the tested one builds (control 0.7.0) | PASS |
| Expected failure detected: missing-navigation | iOS PASS · Android PASS |

## 6. Known Issues & Limitations

**Known blocking issues:** none identified.

**Known non-blocking issues:**

- None.

**Test limitations:**

- Emulators and simulators cover the OS versions, not every manufacturer; real devices are checked by hand (section 7).
- Visual regression compares screenshots on one standard and one small device per platform (CI emulator / simulator); other devices and OS versions are covered by the functional tests, not by screenshots.
- Tests marked as known issues are expected to fail until their fix ships; if one passes, the run fails so the mark is removed.

## 7. Real Devices (manual)

**Status: PENDING.** Filled in by hand after this report is generated: release build of the test app with this exact version on one Android phone, one iPhone and one iPad.

| Check | Android phone | iPhone | iPad |
|---|---|---|---|
| Popup appears complete, once | pending | pending | pending |
| Survey answered and sent to the end | pending | pending | pending |
| Not shown again within its cooldown | pending | pending | pending |
| Taps outside the popup do not reach the app; X closes it | pending | pending | pending |
| Background / foreground with the popup open | pending | pending | pending |
| Rotation with the popup open | pending | pending | pending |
| Keyboard does not cover Send | pending | pending | pending |
| No network: notice, can be closed, app usable | pending | pending | pending |

## 8. Release Information

- **SDK version:** 0.7.15
- **Release:** [GitHub release v0.7.15](https://github.com/MagicFeedback/deepdots-popup-mobile-native-sdk/releases/tag/v0.7.15)
- **Changelog:** [CHANGELOG](https://github.com/MagicFeedback/deepdots-popup-mobile-native-sdk/blob/main/CHANGELOG.md)
- **Test execution:** [CI run](https://github.com/MagicFeedback/deepdots-popup-mobile-native-sdk/actions/runs/46413282248/attempts/3) (logs, screenshots and per-configuration artifacts)
- **Validation date:** 2026-12-01
- **Results file SHA-256:** `d1735a08d11c66679b854ed3dcde5f9bfe699aeb3665a26a0a5c210445416062`

### Release notes 0.7.15

Survey SDK supported: 2.2.38–2.2.48 (survey frontend 3.4.1–3.14.2); bundled: 2.2.48.

#### Added

- **Popup size (DD-334).** `style.size: "small"` caps the card at 300dp; `regular` (the default)
  keeps 420dp as before. The survey Style width can't widen a small card.
- **Popup that doesn't block the app (DD-334).** `style.blockPage: false` with a position other
  than `center`: no scrim, and touches outside the card reach the app (the card and its buttons
  keep theirs). `true`, `center`, or no `blockPage` keep blocking as before. On iOS such a popup is
  mounted over the top view controller instead of presented as a full-screen modal, which takes
  every touch. New positions `top` and `bottom` (centred horizontally), as in the Admin and web.

#### Changed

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

#### Fixed

- **Long words wrap inside the survey.** A word or URL with no spaces in a question title,
  subtitle or info page now breaks onto the next line instead of running off the right side of
  the card (Lemvigh-Müller, step 5 of their QA survey). Only a word that does not fit is broken.

- **Popup exclusions by email, domain or attribute on the first screen (DD-561).** `init()` with
  `contactAttributes` sent the contact (`POST /sdk/popups/contact`) at the same time as the popups
  request, so on a user's first screen the server could not apply the DD-333 exclusions by email,
  domain or attribute yet. When the attributes are new or changed, the popups request now waits for
  the contact POST, at most 1.5 s (`CONTACT_SYNC_TIMEOUT_MS`); a slow or failed POST never blocks
  the popups. Unchanged attributes or no `contactAttributes`: no wait. Same as web.
