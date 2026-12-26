# Changelog

New changes go on top, under the version they will be released with. See "How to release a version" in the README.

## 1.0.0 (not released yet)

### 2026-12-26

#### Added
- `SplashAdManager`: consent, Remote Config, ads SDK, one ad and the next screen in one line, 8 seconds at most.
- `splash_ad_type` in Remote Config: `AOS` for app open, `IS` for interstitial.
- Events `ads_close` and `ads_splash_skip`.
- `adId` and `fallbackAdId` in every ad method.
- `BannerAdManager.showBannerOnly()` and `showNativeOnly()`.
- README with every method.
- "Test all ads" screen in the sample app, with the result of every ad on screen.
- `AdsSetup(onEvent = …)` gets every ad event.
- Works from Android 8.0 (API 26).
- Release workflow: publishes a version with the library, the sample APK, checksums and notes once every check passes.
- GitHub pipeline: compile, lint, Detekt, tests with coverage, debug APK with its details and SHA-256, R8 release build, a try
  on two emulators, CodeQL, and SonarQube and Snyk once their tokens are set.

#### Changed
- The AdMob `APPLICATION_ID` meta-data belongs in the app's manifest now, as in Google's guide. The module no longer adds it.
- The big classes are split into smaller ones. Nothing changes for the app.
- An ID passed in a call decides alone. An empty one means no ad.
- `Ads.init()` starts the ads SDK in the `Application` class when the user allowed ads on the last launch.
- `showNative()` is now `showNativeOnly()`.
- Guava, which comes along with Google's SDKs, moves from 32.0.1 to 33.7.2.

#### Fixed
- Consent from an earlier launch was read too early, so the SDK always waited for the consent update.
- If the splash screen closed before the consent form could open, the form is asked for again on a later screen.
- Security: Guava 32.0.1 has a known problem (CVE-2026-102554).
- `Ads.openOutside()` no longer writes phone numbers or addresses to the log when nothing opens.

### 2026-12-25

#### Added
- One manager class per ad type.
- Native banner of 65 dp, `NATIVE_BANNER_65`.
- `native_reload_on_click` in Remote Config.
- IDs per screen, `NoAds` and `NoAppOpenAds` marks, rules for app open ads on return, native ads in lists.

### 2026-12-24

- First version: consent, banner, native, interstitial, rewarded, rewarded interstitial and app open ads.
