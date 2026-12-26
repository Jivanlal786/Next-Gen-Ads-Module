# Next-Gen Ads Module

[![Android CI](https://github.com/Jivanlal786/Next-Gen-Ads-Module/actions/workflows/android.yml/badge.svg)](https://github.com/Jivanlal786/Next-Gen-Ads-Module/actions/workflows/android.yml)

One line of Kotlin per ad, for Android apps with XML layouts. It is built on Google's **GMA Next-Gen SDK** (AdMob) and takes
care of consent, Remote Config, IDs, fallbacks, limits, rotation and Firebase events.

```kotlin
SplashAdManager.start(this) { openMain() }                          // splash screen
BannerAdManager.show(this, binding.bannerContainer)                 // banner
InterstitialAdManager.loadAndShow(this) { openNext() }              // interstitial
```

> **State of the project:** the logic is covered by 175 unit tests, and the pipeline builds the sample app and tries it on
> Android 8.0 and 17 emulators. Nobody has tried it on a real phone yet. See [Known limits](#known-limits).

## Contents

1. [What you get](#what-you-get)
2. [Set up, step by step](#set-up-step-by-step)
3. [Things that are the same for every ad](#things-that-are-the-same-for-every-ad)
4. [Every method](#every-method): [Ads](#ads) · [Splash](#splashadmanager) · [Banner](#banneradmanager) ·
   [Native](#nativeadmanager) · [Interstitial](#interstitialadmanager) · [Rewarded](#rewardedadmanager) ·
   [Rewarded interstitial](#rewardedinterstitialadmanager) · [App open](#appopenadmanager) ·
   [Links out of the app](#links-out-of-the-app) · [Screens without ads](#screens-without-ads)
5. [Settings in the app: AdsSetup](#settings-in-the-app-adssetup)
6. [Remote Config](#remote-config)
7. [Firebase events](#firebase-events)
8. [When an ad is shown](#when-an-ad-is-shown)
9. [How it works inside](#how-it-works-inside)
10. [Where not to show ads](#where-not-to-show-ads)
11. [Permissions and Play Console](#permissions)
12. [Mediation](#mediation)
13. [How to test](#how-to-test)
14. [Pipeline: checks, tests and APK on every push](#pipeline)
15. [How to release a version](#how-to-release-a-version)
16. [SonarQube](#sonarqube)
17. [Snyk and CodeRabbit](#snyk-and-coderabbit)
18. [Known limits](#known-limits)

## What you get

| Class | Ads |
|---|---|
| `SplashAdManager` | the whole splash screen: consent, Remote Config, one ad, next screen |
| `BannerAdManager` | adaptive, collapsible, 320x50, 320x100, 300x250 and native banners |
| `NativeAdManager` | the large native ad, also in lists |
| `InterstitialAdManager` | full-screen ad between two pages |
| `RewardedAdManager` | the user watches an ad and gets a reward |
| `RewardedInterstitialAdManager` | the same with an intro, without a button |
| `AppOpenAdManager` | ad when the user comes back to the app |

- `ads/` is the module, `sample/` is a small app that shows every ad with Google's test ads.
- Android 8.0 (API 26) and newer. Kotlin, XML and View Binding.
- Ads never load twice on rotation or a change of theme.
- A failed ad never stops your app: your next step always runs.

## Set up, step by step

**1. Copy the module.** Put the `ads` folder in your project, add this to `settings.gradle.kts`, and copy the entries from
`gradle/libs.versions.toml` that you don't have yet:

```kotlin
include(":ads")
```

**2. Add it to your app** in `app/build.gradle.kts`:

```kotlin
dependencies {
    implementation(project(":ads"))
    implementation("androidx.core:core-splashscreen:1.2.0")   // for the splash Activity
}
```

**3. Add your AdMob app ID** in `strings.xml`:

```xml
<string name="ads_app_id" translatable="false">ca-app-pub-XXXXXXXXXXXXXXXX~XXXXXXXXXX</string>
```

Then name it in `AndroidManifest.xml`, inside `<application>`. Google's consent SDK reads it there. Without it nobody can be
asked for consent, so no ads show, and logcat says why.

```xml
<meta-data
    android:name="com.google.android.gms.ads.APPLICATION_ID"
    android:value="@string/ads_app_id" />
```

**4. Start the module** in your `Application` class:

```kotlin
class MyApp : Application() {
    override fun onCreate() {
        super.onCreate()
        Ads.init(this, AdsSetup(ids = AdIds(banner = "ca-app-pub-…/…", interstitial = "ca-app-pub-…/…")))
    }
}
```

**5. Add the splash line** in your splash Activity. See [SplashAdManager](#splashadmanager).

**6. Connect Firebase** (optional, needed for events and Remote Config). Add `google-services.json` and the Google services plugin to your app. In Remote Config,
create a **JSON** parameter named `ads_config` and paste `remote_config_ads.json`. It holds no IDs, so your built-in ones stay
in use. Without Firebase the built-in values are used and no events are sent.

**7. In AdMob**, create a consent message under *Privacy & messaging*, or no form can show.

## Things that are the same for every ad

### Parameters

| Parameter | Default | Meaning |
|---|---|---|
| `activity` or `fragment` | | Where the ad belongs. Every ad method has both versions, except `SplashAdManager.start()`. |
| `container` | | Banner and native: a `FrameLayout` with an `android:id`, `match_parent` wide, `wrap_content` high. |
| `screen` | `null` | A name of yours, like `"home"`. It goes into the events. Without an `adId` it also picks the ID you set for that screen. |
| `adId` | `null` | The ad unit ID for this call. |
| `fallbackAdId` | `null` | A second ID of the same ad type, tried once when `adId` fails to load. |
| `onDone` | | Full-screen ads: your next step. It runs once, with or without an ad. |

### What an ID does

| `adId` | What happens |
|---|---|
| an ID | Only this one counts. `ids` and `screens`, also from Remote Config, are not looked at. |
| `""` | No ad for this call, and no fallback either. |
| not an ID, or all zeros | Counts as a failed load, with a line in logcat. The fallback is tried. |
| left out, or `null` | The ID for the `screen` name, else the common ID, from `AdsSetup` or Remote Config. |

`fallbackAdId` that is empty, `null` or the same as `adId` means no fallback. Debug builds always use Google's test IDs.

### What happens when no ad comes

- **Banner and native:** the container closes, so there is no empty space.
- **Full-screen ads:** `onDone` runs at once with the reason, so the user goes on.

### AdResult

`onDone` gets one of these:

| Result | Meaning |
|---|---|
| `AdResult.Closed` | The ad was shown and closed. |
| `AdResult.Rewarded(type, amount)` | The ad was shown and the user earned the reward. |
| `AdResult.NotShown(reason)` | No ad was shown. |

| `NotShownReason` | Why |
|---|---|
| `NOT_INITIALIZED` | `Ads.init()` is missing |
| `NOT_READY` | consent or the SDK is still starting |
| `ADS_OFF` | `status` is off |
| `PREMIUM` | ads were removed with `Ads.setPremium(true)` |
| `NO_CONSENT` | the user's consent doesn't allow ads |
| `EMPTY_ID` | the ID is empty |
| `SCREEN_SKIPPED` | the screen is marked with `NoAds` |
| `SESSION_LIMIT`, `TOO_SOON`, `NOT_ENOUGH_ACTIONS` | an interstitial or time limit |
| `FIRST_LAUNCH` | no app open or splash ad on the very first start |
| `ANOTHER_AD_ACTIVE` | another full-screen ad is open or loading |
| `NOT_LOADED` | `show()` without a preloaded ad |
| `LOAD_FAILED`, `OFFLINE`, `TIMEOUT` | no ad came, no internet, or it took too long |
| `USER_SKIPPED` | the user pressed Cancel or "No thanks" |
| `SHOW_FAILED` | Google's SDK could not open the ad |
| `SCREEN_CLOSED` | the screen was closing |

In `onDone`, `this` is your screen. After a rotation it is the new one. If the user has closed the screen, `onDone` is skipped.

## Every method

### Ads

| Method | What it does |
|---|---|
| `Ads.init(application, setup)` | Starts the module. Call it once in `Application.onCreate()`. See [AdsSetup](#settings-in-the-app-adssetup). |
| `Ads.start(activity) { … }` | Shows the consent form if needed, then starts the SDK. Only for apps **without** `SplashAdManager`. The block is optional and runs when consent is settled. It doesn't wait for Remote Config. |
| `Ads.setPremium(premium)` | `true` removes all ads at once. It is remembered for the next launch. |
| `Ads.isPremium` | Whether ads are removed. |
| `Ads.showPrivacyOptions(activity)` | Opens Google's form to change consent. |
| `Ads.isPrivacyOptionsRequired` | Whether you must offer that form. If so, show a "Privacy options" item in your settings. |

```kotlin
Ads.setPremium(purchase.isActive)

binding.privacy.isVisible = Ads.isPrivacyOptionsRequired
binding.privacy.setOnClickListener { Ads.showPrivacyOptions(this) }
```

If a screen opens without your splash screen, for example from a notification, the module asks for consent and starts the SDK
there by itself.

### SplashAdManager

`start(activity, screen = "splash", ids = { SplashAdIds() }) { next }`

| Parameter | Default | Meaning |
|---|---|---|
| `activity` | | the splash Activity |
| `screen` | `"splash"` | name for the events, and for IDs under `screens` in Remote Config |
| `ids` | setup or Remote Config IDs | your own IDs. Runs **after** Remote Config was fetched. |
| `next` | | your next step. Runs once, with an [AdResult](#adresult) you can ignore. |

```kotlin
class SplashActivity : AppCompatActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        installSplashScreen()                       // from core-splashscreen
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_splash)    // your own loader

        SplashAdManager.start(this) { openMain() }
    }

    private fun openMain() {
        startActivity(Intent(this, MainActivity::class.java))
        finish()
    }
}
```

With your own IDs from Remote Config:

```kotlin
SplashAdManager.start(
    this,
    ids = {
        val config = FirebaseRemoteConfig.getInstance()
        SplashAdIds(
            appOpen = config.getString("splash_app_open_id"),
            appOpenFallback = config.getString("splash_app_open_fallback_id"),
            interstitial = config.getString("splash_interstitial_id"),
            interstitialFallback = config.getString("splash_interstitial_fallback_id"),
        )
    },
) { openMain() }
```

All four fields of `SplashAdIds` are optional. An ID you leave out comes from `screens` > `splash` in Remote Config, else from
the common IDs. An empty one means no ad.

**What it does, in this order**

1. Google's consent form, if the user needs one. The answer is kept, also for the next launches.
2. Waits for Remote Config and for the ads SDK.
3. Loads the ad that `splash_ad_type` names, and checks consent and the other rules again right before it shows.
4. Runs your next step once, with or without an ad.

| `splash_ad_type` | Ad |
|---|---|
| `AOS`, or missing | app open |
| `IS` | interstitial |

> **Use `AOS`.** AdMob's policy page on interstitials says not to place them on app load. `IS` works, but it can cost you
> the ads of the app. App open is the format Google made for this place.

**Straight to the next screen:** `status` off, premium, no consent, no internet, an empty ID, or nothing to show. Also on
the very first launch, because Google says not to show an app open ad there. The same rule holds for `IS`.

**8 seconds at most** for Remote Config, the SDK and the ad together, fallback included. Reading the consent form doesn't
count. Clicks, time and session limit are for interstitials inside the app, so they don't hold back the splash one.

**Back and Home** put the app in the background, and the work goes on there. When the user returns:

- the ad is ready: it shows at once, then your next screen opens. An expired ad is thrown away
- it is still loading and the 8 seconds aren't over: it carries on
- the time is over and there is no ad: your next screen opens

Nothing opens while the user is away. Rotation and a change of theme load nothing twice. An app open ad on return never
comes on top, so the splash Activity needs no `NoAppOpenAds` mark. Mark it `NoAds` only if you want no consent form either.

The launch theme for `installSplashScreen()` is in `sample/`: `themes.xml`, `ph_splash_icon.xml` and the manifest.

### BannerAdManager

Three methods, each for an Activity (after `setContentView()`) and a Fragment (in `onViewCreated()`):

| Method | Shows | When it fails |
|---|---|---|
| `show(activity, container, size, screen, adId, nativeAdId)` | Google's banner | a native banner with `nativeAdId`, then the space closes |
| `showBannerOnly(activity, container, size, screen, adId, fallbackAdId)` | Google's banner, never a native one | `fallbackAdId`, a second banner ID, then the space closes |
| `showNativeOnly(activity, container, size, screen, adId, fallbackAdId)` | a native banner, never Google's | `fallbackAdId`, a second native ID, then the space closes |

Only the screen and the container are required. `size` is `BannerSize.ADAPTIVE` if you leave it out.

```kotlin
BannerAdManager.show(this, binding.bannerContainer)
BannerAdManager.show(this, binding.bannerContainer, adId = homeBannerId, nativeAdId = homeNativeBannerId)
BannerAdManager.showBannerOnly(this, binding.bannerContainer, BannerSize.LARGE, adId = firstId, fallbackAdId = secondId)
BannerAdManager.showNativeOnly(this, binding.bannerContainer, BannerSize.NATIVE_BANNER_65, adId = nativeBannerId)
```

```xml
<FrameLayout
    android:id="@+id/banner_container"
    android:layout_width="match_parent"
    android:layout_height="wrap_content" />
```

| `BannerSize` | Size |
|---|---|
| `ADAPTIVE` | full width, Google picks the height |
| `COLLAPSIBLE` | opens large once per session, after that like `ADAPTIVE` |
| `STANDARD` | 320 x 50 |
| `LARGE` | 320 x 100 |
| `MEDIUM` | 300 x 250 |
| `NATIVE_BANNER_65` | native banner, full width, 65 dp high, own layout |

- A native banner always takes the full width and has the height of the size you pick.
- In `show()`, `nativeAdId = ""` means no native banner, and `adId = ""` means no ad at all.
- Google has no 65 dp banner. So with `NATIVE_BANNER_65`, `show()` uses only `nativeAdId`, and `showBannerOnly()` shows nothing
  and says why in logcat.

### NativeAdManager

| Method | What it does |
|---|---|
| `show(activity, container, screen, adId, fallbackAdId)` | The large native ad with image or video. Also for a Fragment. |
| `showInList(activity, container, rowKey, screen, adId, fallbackAdId)` | The same in a RecyclerView row. Call it in `onBindViewHolder()`. Also for a Fragment. |

`rowKey` is a name that always belongs to that row, like `"ad_10"`. The same key shows the same ad after scrolling. About 10
rows keep their ad; the oldest one off screen goes first.

```kotlin
NativeAdManager.show(this, binding.nativeContainer, adId = detailNativeId, fallbackAdId = secondNativeId)
NativeAdManager.showInList(activity, holder.binding.adContainer, rowKey = "ad_10")
```

### InterstitialAdManager

| Method | What it does |
|---|---|
| `preload(screen, adId, fallbackAdId)` | Keeps one ad ready from now on. Call it once per ID, for example in `Application`. |
| `show(activity, screen, adId, fallbackAdId) { … }` | Shows the preloaded ad. Goes on at once if there is none. |
| `loadAndShow(activity, screen, adId, fallbackAdId) { … }` | Shows a loading dialog, loads the ad and shows it. Needs no `preload()`. |
| `isReady` and `isReady(screen, adId, fallbackAdId)` | Whether an ad is loaded. A limit can still hold it back. |

`show()` and `loadAndShow()` also take a Fragment. Everything but the screen and the block is optional.

```kotlin
// Best: load early, show later. Use the same IDs in both calls.
InterstitialAdManager.preload(adId = nextId, fallbackAdId = secondNextId)
InterstitialAdManager.show(this, adId = nextId, fallbackAdId = secondNextId) { openNext() }

// Or in one step.
binding.next.setOnClickListener {
    InterstitialAdManager.loadAndShow(this, adId = nextId, fallbackAdId = secondNextId) { openNext() }
}
```

- Call it on every click. The module counts and shows an ad only when it is due, see [When an ad is shown](#when-an-ad-is-shown).
- `loadAndShow()` waits 8 seconds at most, for both IDs together. Without internet it goes on at once.
- With a fallback each ID gets one try. Without one, a server error is tried again up to three times.
- With `preload()` the fallback is loaded only while the first ID has no ad.
- Google keeps 6 preloaded ads at most in the whole app. Preload the busy places and use `loadAndShow()` for the rest.

### RewardedAdManager

The same methods as [InterstitialAdManager](#interstitialadmanager): `preload`, `show`, `loadAndShow` and `isReady`. Give the
reward only for `AdResult.Rewarded`:

```kotlin
binding.watchAd.setOnClickListener {
    RewardedAdManager.loadAndShow(this, adId = coinsId) { result ->
        if (result is AdResult.Rewarded || Ads.isPremium) giveCoins()
    }
}
```

- Clicks, time and session limits don't apply, because the user asks for the ad.
- The loading dialog has a Cancel button. Cancel gives `USER_SKIPPED` and no reward.
- Premium users see no ads, so give them the reward directly, like in the example.

### RewardedInterstitialAdManager

`preload` and `isReady` as in [InterstitialAdManager](#interstitialadmanager). `show` and `loadAndShow` need one more parameter, `rewardText`:

`loadAndShow(activity, rewardText, screen, adId, fallbackAdId) { … }`

```kotlin
RewardedInterstitialAdManager.loadAndShow(this, "Watch a short ad and get 50 coins") { result ->
    if (result is AdResult.Rewarded) giveCoins()
}
```

Google wants an intro with a way to skip before this ad. The module shows it with your `rewardText`, a countdown of 5 seconds
and a "No thanks" button.

### AppOpenAdManager

| Method | What it does |
|---|---|
| `showOnReturn(vararg except, screen, adId, fallbackAdId)` | Shows an ad when the user comes back to the app. Call it once in `Application`. |
| `skipNextReturn()` | No ad on the next return. For trips out of the app that you start yourself. |
| `preload`, `show`, `loadAndShow`, `isReady` | as in [InterstitialAdManager](#interstitialadmanager). For the splash screen use `SplashAdManager`. |

```kotlin
AppOpenAdManager.showOnReturn(PaymentActivity::class.java, adId = returnId, fallbackAdId = secondReturnId)
```

`except` lists Activities that never get this ad. For your own classes the mark `NoAppOpenAds` is easier.

**The ad stays away when the user:**

- was gone for less than 30 seconds, or the app opened a new screen (a notification)
- left through an ad or one of these: `Ads.openLink()`, `Ads.openOutside(activity, intent)` for share, rate, mail or a UPI
  app, and `launcher.launchOutside(input)` for the camera or a file picker. For anything else, call
  `AppOpenAdManager.skipNextReturn()` right after you start it.
- comes back to a full-screen ad, the consent form, a marked screen, a screen with a banner or native ad, or a screen of
  another SDK (payment, login). Activities count as yours when they share the start of your package, e.g. `com.shop`.
  List other packages of your own in `AdsSetup(ownPackages = …)`.

`AdsSetup(welcomeBackScreen = true)` puts a plain "Welcome back" page over a banner screen first, hides the banner, and
then shows the ad. It is **off**: AdMob says not to show app open ads on top of other ads, and doesn't mention such a page.

### Links out of the app

These open something outside your app and keep the app open ad away on the way back:

| Method | For |
|---|---|
| `Ads.openLink(activity, url)` | a web page. Returns `false` when no app can open it. |
| `Ads.openOutside(activity, intent)` | share, rate, mail, phone, a UPI app. Returns `false` when nothing opened. |
| `launcher.launchOutside(input)` | instead of `launcher.launch(input)`, for the camera or a file picker |

```kotlin
Ads.openLink(this, "https://example.com/privacy")
```

### Screens without ads

Mark the class. It works for hidden tabs, pager pages and nested Fragments, because only what the user really sees counts.

| Mark | Effect |
|---|---|
| `NoAppOpenAds` | no app open ad on return, other ads stay |
| `NoAds` | no ads at all, and no consent form |

```kotlin
class PaymentFragment : Fragment(), NoAppOpenAds
class LoginActivity : AppCompatActivity(), NoAds
```

A banner of the Activity hides while a `NoAds` Fragment is in front. It comes back without a new request.

## Settings in the app: AdsSetup

`Ads.init(this, AdsSetup(ids = AdIds(…), …))`. Only `ids` is required.

| Parameter | Default | Meaning |
|---|---|---|
| `ids` | | `AdIds(appOpen, banner, collapsibleBanner, nativeBanner, nativeAd, interstitial, rewarded, rewardedInterstitial)`. Each is empty by default, and empty means off. |
| `screenIds` | none | IDs for single screens: `mapOf("home" to mapOf(AdFormat.BANNER to "ca-app-pub-…/…"))` |
| `limits` | `AdLimits()` | built-in limits, see the next table |
| `nativeReloadOnClick` | `false` | reload a native ad after a click, see [below](#reload-a-native-ad-after-a-click) |
| `remoteConfigKey` | `"ads_config"` | name of the Remote Config parameter |
| `maxAdContentRating` | none | `AdContentRating.G`, `PG`, `T` or `MA`. Use the rating of your app in Play Console. |
| `ageTreatment` | none | `AdAgeTreatment.CHILD` or `TEEN`, for users you know to be that age |
| `ownPackages` | none | more packages whose Activities are yours, for the app open ad on return |
| `welcomeBackScreen` | `false` | a plain page before the app open ad on return, see [AppOpenAdManager](#appopenadmanager) |
| `forceTestIds` | `false` | Google's test IDs in release builds too |
| `testDeviceIds` | none | hashed device IDs from logcat, to test a release build on your phone |
| `onEvent` | nothing | gets the name and values of every ad event, for example for another analytics tool |
| `onError` | nothing | gets every error from Google's SDKs, for example for Crashlytics |

| `AdLimits` | Default |
|---|---|
| `interstitialEveryActions` | 3 |
| `interstitialGapSeconds` | 60 |
| `interstitialSessionLimit` | 5 |
| `loadTimeoutSeconds` | 8 |
| `appOpenMinAwaySeconds` | 30 |

## Remote Config

One JSON parameter, `ads_config`. A missing or broken value uses the built-in one.

| Key | Meaning | Range |
|---|---|---|
| `status` | all ads on or off | |
| `splash_ad_type` | `AOS`: app open. `IS`: interstitial, see [the warning](#splashadmanager). Default `AOS` | |
| `interstitial_every_actions` | one interstitial per this many actions. `0`: don't count actions | 0 to 50 |
| `interstitial_gap_seconds` | time after a full-screen ad. `0`: don't look at the time | 0 to 3600 |
| `interstitial_session_limit` | interstitials per session. `0`: none | 0 to 50 |
| `load_timeout_seconds` | longest wait of `loadAndShow()` | 3 to 15 |
| `app_open_min_away_seconds` | shorter trips out of the app get no app open ad | 0 to 3600 |
| `native_reload_on_click` | `true`: a clicked native ad is replaced, see [below](#reload-a-native-ad-after-a-click). Default `false` | |
| `ids` | common IDs. Missing, broken or all zeros: built-in ID. Empty `""`: that format is off. | |
| `screens` | IDs per screen name, with the same rules. Empty `""`: off on that screen only. | |

With both actions and time set, both must pass. AdMob's rules stay even at `0`: two actions between interstitials, never
back to back (30 seconds).

### Reload a native ad after a click

With `native_reload_on_click` on, a click on a native ad, a native banner or a native ad in a list brings a new ad:

- Not at the click, but once the user is back and sees the ad again. The old ad stays until the new one is there.
- Not before the ad is 60 seconds old, as AdMob advises. Until then the reload waits.
- One click gives one new request at most. If it fails, the old ad stays until the next click.
- Google's own banners don't change. They have their own refresh setting in AdMob.

AdMob's guidance page says nothing about a reload after a click, so off is the safer choice. The app can turn it
on by default with `AdsSetup(nativeReloadOnClick = true)`.

### IDs

Fill in only the IDs you want to change:

```json
"ids": { "interstitial": "ca-app-pub-XXXXXXXXXXXXXXXX/XXXXXXXXXX", "native": "" },
"screens": { "home": { "banner": "ca-app-pub-XXXXXXXXXXXXXXXX/XXXXXXXXXX" }, "shop": { "interstitial": "" } }
```

The format names are `app_open`, `banner`, `collapsible_banner`, `native_banner`, `native`, `interstitial`, `rewarded`
and `rewarded_interstitial`. An empty common ID also stops IDs built into the app for single screens. None of this touches
an ID you pass in the call: to switch that one off, pass `""`, or turn `status` off for all ads.

A session ends after 30 minutes in the background. Values are fetched at most once an hour. To switch the adaptive
banner off completely, empty both `banner` and `native_banner`, or use `showBannerOnly()`.

These rules are fixed in code: consent first, no interstitial in the first 15 seconds of a session, and test IDs in
debuggable builds. The 15 and 30 seconds are our own numbers. Google gives none.

### Your own Remote Config IDs

You can keep IDs in parameters of your own and pass them as `adId`. The module uses the normal
`FirebaseRemoteConfig.getInstance()`, the same one as your code, so one fetch brings both.

`SplashAdManager` waits for the fetch, so in the screens after it your IDs are there. After a very slow or failed first fetch
`getString()` gives your in-app default, or `""` if you set none, and `""` means no ad. So set defaults in `Application`:

```kotlin
FirebaseRemoteConfig.getInstance().setDefaultsAsync(mapOf("home_banner_id" to "ca-app-pub-…/…"))
```

Read an ID right before you pass it. If you keep it in a constant, it stays the old one.

## Firebase events

`ads_load`, `ads_load_fail`, `ads_show`, `ads_show_fail`, `ads_click`, `ads_reward`, `ads_revenue`, `ads_close` (full-screen
ads) and `ads_splash_skip` (the splash screen went on without an ad, with the `reason`), each with:

| Parameter | Example |
|---|---|
| `ad_type` | `banner`, `collapsible_banner`, `native_banner`, `native`, `interstitial`, `rewarded`, `rewarded_interstitial`, `app_open` |
| `ad_unit` | the ID that was really used. Debug builds show Google's test ID. |
| `ad_size` | `320x50`, `411x64` in dp, or `full_screen` |
| `ad_screen` | the screen name of the call, if you gave one. `splash` for the splash screen |

A fallback ID gives its own `ads_load` after the `ads_load_fail` of the first. A native banner that stands in for a failed
banner is reported as `native_banner` with its own ID. To see the parameters in
Firebase reports, register them once as custom dimensions.

The module never sends `ad_impression`. Google documents that a linked AdMob app logs it by itself, but
doesn't say so for the Next-Gen SDK by name, so check it in DebugView once.

## When an ad is shown

| Ad | Checks |
|---|---|
| every ad | `status` on, not premium, consent, ID not empty (the passed one, if you pass one) |
| interstitial | also: enough actions, enough time since the last full-screen ad, session limit |
| app open | also: not on the first launch, 30 seconds since the last full-screen ad, the [return rules](#appopenadmanager) |
| splash ad | also: not on the first launch, 30 seconds since the last full-screen ad |
| rewarded interstitial | also: 30 seconds since the last full-screen ad, an intro with a skip button |

Only one full-screen ad runs at a time. An action is one call of `InterstitialAdManager.show()` or `loadAndShow()`.

## How it works inside

1. **`Ads.init()`** reads the saved state and Remote Config in the background. If the user allowed ads on the last launch, it
   also starts Google's SDK right there. On the first launch the SDK starts after the consent form.
2. **Consent first.** Google's consent SDK is asked on every launch and keeps the answer. No ad is requested before it says
   yes, and it is asked again right before every full-screen ad.
3. **One guard** checks every ad: `status`, premium, consent and ID, then the limits. All managers use the same one.
4. **One engine for full-screen ads** loads and shows them, one at a time. It keeps the ID of a screen and never the screen
   itself, so a rotation can't lose the ad or load it twice.
5. **Banner and native ads live outside the Activity**, in a ViewModel. After a rotation the same ad moves to the new
   container. Refresh and cleanup need no code.
6. **Google's SDK is called behind a safety net.** An error there is logged, sent to `onError` and handled as "no ad".

| Folder in `ads/` | What is in it |
|---|---|
| top level | everything you call |
| `config` | IDs, limits, Remote Config |
| `consent` | Google's consent form |
| `policy` | the guard and its counters |
| `fullscreen` | the engine, the splash flow, app open on return |
| `inline`, `nativead` | banner and native ads |
| `analytics` | Firebase events |

## Where not to show ads

- **Interstitial:** not when the app opens or closes, not on the back button out of the app, not in the middle of typing,
  reading or playing, not after every tap. Good places: after a result, between levels, when leaving a finished page.
- **Banner and native:** not next to buttons, a keyboard, a menu bar or bottom navigation (leave a gap), not floating over
  content, not inside a dialog, not on an empty, error, loading or thank-you screen, not under the system bars.
- **App open:** only on the splash screen or on return. Not after the content is visible.
- **Rewarded:** only behind a button that names the reward. The app must work without it. No cash, gift cards or crypto.
- **Everywhere:** never ask users to click ads, never click your own real ads, no real IDs in debug builds.
- **Children:** `ageTreatment` alone doesn't make an app ready for Google Play's Families program. Don't use the module there.

## Permissions

The module's manifest names three: `INTERNET`, `ACCESS_NETWORK_STATE` and `WAKE_LOCK`. Google's ads and Firebase SDKs bring
these along anyway, and also `READ_BASIC_PHONE_STATE`, `FOREGROUND_SERVICE`, `ACCESS_ADSERVICES_AD_ID`,
`ACCESS_ADSERVICES_ATTRIBUTION`, `com.google.android.gms.permission.AD_ID` and the install referrer permission. None of them
shows the user a prompt. That is the list from the sample APK. See the one for your app in Android Studio:
`AndroidManifest.xml` > **Merged Manifest**.

Play Console: declare the advertising ID, and in Data safety list what the ads SDK collects: approximate location (from
the IP address), app interactions, diagnostics and device IDs. If your app has the coarse location permission, the ads
SDK also uses it. Add Firebase's data too.

## Mediation

Adapters pull in the old ads SDK. Exclude it in the app module, or the build fails with duplicate classes:

```kotlin
configurations.configureEach {
    exclude(group = "com.google.android.gms", module = "play-services-ads")
    exclude(group = "com.google.android.gms", module = "play-services-ads-lite")
}
```

## How to test

- **Get the sample app:** download the APK from the [pipeline](#pipeline), or open the project in Android Studio and run
  `sample`. It uses only Google's test ads.
- **Test screen:** tap **Test all ads**. One screen has every banner size and method, the native ad, native ads in a list,
  interstitial, rewarded, rewarded interstitial and app open. Pick a good ID, a broken first ID with a good fallback, or an
  empty ID. The list at the top says what happened and why an ad was not shown, so you don't need logcat.
- **By hand:** the splash ad and the app open ad on return can't be started from a button. The test screen says how to try them.
- **Unit tests:** `./gradlew :ads:testDebugUnitTest`
- **Your own app:** debug builds always use Google's test IDs. For a release build on your phone, use `testDeviceIds` or
  `forceTestIds`.
- **Logs:** filter logcat by `PridefulAds`. Debug builds say there why an ad was not shown.
- **Consent form:** clear the app's data to see it again.
- **App open and splash ads** don't show on the very first start. Open the app a second time.

## Pipeline

```
push or pull request  ->  Android CI + Security  ->  test APK to download
change is on main     ->  Release                ->  a version with library, APK and checksums on GitHub
```

GitHub checks every push and pull request by itself. You can also start a run by hand under **Actions** > pick the
workflow > **Run workflow**.

**Android CI** (`.github/workflows/android.yml`):

1. compiles the module and the sample app
2. Android lint
3. Detekt, which checks the Kotlin code
4. unit tests with coverage
5. builds the debug APK, and next to it an unsigned release build to prove that R8 works
6. [SonarQube](#sonarqube), on pull requests and on `main`
7. installs the APK on an Android 8.0 emulator and one with the target version, opens the test screen, shows a banner, rotates,
   leaves the app and comes back. A crash makes the run red, and so does a banner that loads again after the rotation.

**Security** (`.github/workflows/security.yml`), also every Monday:

- **CodeQL** looks for security problems. The results are under **Security** > **Code scanning**.
- **OSV-Scanner**, a free tool from Google, looks for libraries with known security problems. It needs no account. It reads
  the two `gradle.lockfile` files, one for the app and one in `ads`, which name every library in the app, also the ones that other
  libraries bring along.
- **Snyk** does the same with its own database, once you have [set it up](#snyk-and-coderabbit).

**After you change a library version**, update the lock files, or the build stops and says so:
`./gradlew :ads:dependencies :sample:dependencies --write-locks`

**Get the APK:** open **Actions** > **Android CI**, tap the newest green run, and download `sample-debug-apk` at the bottom.
You must be signed in to GitHub. Unzip it and install the APK on your phone. The run page also shows its application ID,
version, size, permissions, signing and SHA-256. It is signed with a debug key, so it is for testing and not for Google Play.

**When a run is red:** open it to see the step that failed. The lint, Detekt, test and coverage reports are in the `reports`
download, and screenshots and logs from the emulators in `emulator-api-…`.

The build needs no secrets and no `google-services.json`. Without that file the sample app runs with its built-in values and
sends no Firebase events. To see real events, put your own `google-services.json` in `sample/` on your computer. Its package
must be `com.pridefulapps.ads.sample`. Git ignores the file, so it doesn't end up in this public repo.

**Protect `main`:** in **Settings** > **Branches**, add a rule for `main` that asks for a pull request and these checks:

- `Build, lint, Detekt and tests`
- `Release build with R8, unsigned`
- `Install and start on Android API 26`
- `Install and start on Android API 37`
- `CodeQL (java-kotlin)`
- `CodeQL (actions)`
- `Known problems in libraries (OSV)`
- `SonarCloud Code Analysis`

**Two tools are behind Kotlin 2.5.** Only a pre-release of Detekt 2 reads it, so the pipeline uses that. CodeQL can't read it
yet, so the CodeQL scan compiles the same code with Kotlin 2.4.21. The app itself is always built with 2.5.

## How to release a version

A release puts three files on the **Releases** page of this repo: the library (`.aar`), the sample APK for testing and
`SHA256SUMS.txt`. The notes come from `CHANGELOG.md`.

1. On a branch, set the new `adsVersion` in `gradle.properties` and write what changed under `## <version>` in
   `CHANGELOG.md`. Bring it into `main` with a pull request.
2. Wait until **Android CI** is green on `main`.
3. Open **Actions** > **Release** > **Run workflow**, tick **Publish the version** and start it. Pushing the tag `v<version>`
   does the same.

It runs all checks again on that commit and publishes only when they pass. It stops when the commit is not on `main`, the tag
and `adsVersion` differ, the notes are missing, or the version is already out. Without the tick it is a rehearsal: everything
runs, and the files are only at the bottom of the run page as `release-files`.

Pick the number like this: `1.0.1` for a fix, `1.1.0` for something new, `2.0.0` when apps have to change their code.

An `.aar` doesn't bring its libraries along. An app that uses the file instead of the `ads` folder must add the ones under
`dependencies` in `ads/build.gradle.kts` itself.

## SonarQube

SonarQube Cloud looks for bugs, security problems, copied code and hard-to-read code. It is free for public repos.

The pipeline runs it on pull requests and on `main`, and sends it the test coverage and what Detekt and Android lint found.
The result is on the pull request as **SonarCloud Code Analysis**. A failed quality gate makes the run red. It doesn't run on
pull requests from forks.

It needs two things, for example after a token has expired:

1. **The token:** at [sonarcloud.io](https://sonarcloud.io), open **My account** > **Access Tokens** > **Personal Tokens** and
   create one. In this GitHub repo, open **Settings** > **Secrets and variables** > **Actions** and save it as `SONAR_TOKEN`.
   Never put it in a file. Without it the step is skipped and the run says so.
2. **Automatic Analysis off:** in the SonarQube project under **Administration** > **Analysis Method**. Both at once don't work.

The organization `jivanlal786` and the project `Jivanlal786_Next-Gen-Ads-Module` are set in `build.gradle.kts`.

## Snyk and CodeRabbit

**Snyk:** sign in at [snyk.io](https://snyk.io) with GitHub, open your account settings and copy the API token. Save it in this
repo as the secret `SNYK_TOKEN`, the same way as the SonarQube token. Until then the scan is skipped and the run says so.

**CodeRabbit** reviews pull requests with AI. Install its app from the
[GitHub Marketplace](https://github.com/marketplace/coderabbitai) for this repo. It needs no file or secret here. Check its
comments before you change code because of them.

## Known limits

- No run on a real phone yet. The emulators open the test screen, show a test banner, rotate, leave and come back.
- Only a phone can prove these: how the layouts look with large fonts, the consent form, the splash screen with Back and
  Home, full-screen ads from tap to close, and that AdMob logs `ad_impression` by itself.
- `setPremium()` is saved in plain settings on the device. Ask Play Billing on every start and call it again.
- Compose has no helper of its own.
- The module can't know if an ad is in a good place. AdMob's rules stay your job, see
  [Where not to show ads](#where-not-to-show-ads).
