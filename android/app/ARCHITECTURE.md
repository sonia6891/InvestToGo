# 存股獸 Android app: how it is built

The iPhone app (`App/`, rules in `PocketCore/`) is the reference. Android must end up doing the same things with the same
words. Rules live in `android/core` (pure Kotlin, checked against `SharedFixtures/vectors`); this module is the app:
screens, storage, network, billing. Traditional Chinese only. User-visible text says 「外觀主題」, never 「皮膚」; the paid
plan is 「怪獸會員」.

## Packages (`src/main/kotlin/com/sonia/etftogo/`)

| Package | What lives there | iPhone counterpart |
|---|---|---|
| (root) `MainActivity`, `AppStore`, `LaunchArgs` | the one activity; the app's ViewModel; launch arguments | `ETFToGoApp`, `AppStore`, `ProcessInfo.arguments` |
| `data/` | `PortfolioStore` (files), `AppData` (records + settings as StateFlows), `AppSettings` (SharedPreferences) | `Models.swift` (`PortfolioStore`, `AppStore`), `@AppStorage` |
| `nav/` | `AppRoute` (one route per iPhone case), `Feature`, `AppNavigator`, `AppRoutes.kt` (NavHost registrations) | `HomeScreens.swift` `AppRoute`, `LobbyNavigation` |
| `ui/design/` | 外觀主題 (`AppSkins`, `LocalSkin`, `SkinTheme`), colours/fonts/spacing, shapes, components, feedback sounds | `App/Design/*` |
| `ui/shell/` | `LaunchGate` (opening → onboarding → paywall → app), `AppShell` (NavHost + game bar + sheets), `GameBottomBar`, `RouteScreen`, placeholders, `SkinKitPreview` | `LaunchGate`, `RootView`, `GameBottomBar`, `RouteView` |
| `ui/lobby/` | the lobby (`LobbyScreen`, stage, plates, 每日卡), its sheets (記一筆, 等級, 金幣, 券商, 每日一題), LEVEL×UP, 定投紀錄; pure rules in `LobbyLogic.kt` | `Lobby/*`, `Game/LevelUpView.swift`, `Battle/DailyCard.swift`, `DCAHistoryView.swift` |
| `ui/opening/` | opening (`SplashScreen`, `Opening` timeline) and the 4-page onboarding | `Opening*.swift`, `Onboarding*.swift` |
| `ui/mascot/` | 存股獸: plays the iPhone's pre-rendered 3D frames (`Mascot3D`), 2D stand-in `MascotMotion` | `Mascot3D.swift` |
| `ui/` | other screens already ported (新增持有) | `HoldingForm` |
| `billing/` | `Membership` (product ids, `Entitlement`), `BillingRepository` (Play Billing 9.2.1), `MembershipStore`, `MemberAccess`, `PlanChange`, 3 days' storage | `Membership/MembershipStore.swift` |
| `ui/member/` | 會員 page, paywall, `MemberLock`/`AILock`, 全開 banner and notes | `Membership/*` |
| `net/` | `NetworkPolicy` (allowed hosts), `HttpClient` | spec 7.5, `Sources/*` |
| `ai/` | `AIClient` (Edge Function `etftogo-ai`; proof of 會員＋AI = the Play purchase token, or the developer list), `AIError` | `App/AI/AIClient.swift` |
| `account/` | `AccountStore` (gate phase, tokens, 登出, 刪除帳號), `SupabaseAuthApi`, `CredentialManagerGoogle`, `FileSessionVault` + `KeystoreCipher`, `CloudSync` (+ `SupabaseSyncBackend`, `AppDataSyncLocal`), `DeveloperAccess` | `App/Account/*` |
| `ui/account/` | `AccountGate` (登入, 第一次同步), `AccountScreen` (`account` route) | `AccountGate.swift`, `AccountView.swift` |
| `generated/` (build output, not in git) | `SharedImages`, `SharedFonts` name maps | asset catalogue names |

## Shared assets (copied at build time, never committed twice)

Tasks in `app/build.gradle.kts`, wired into every variant:

- `copySharedImages`: `App/Assets.xcassets` → `res/drawable-nodpi` (largest PNG/JPG of each imageset) and `res/drawable`
  (SVGs converted to vector drawables). Names are lower-cased, `/` → `_`. `SharedImages.byName["Skins/stitch/find"]`
  gives the `R.drawable` id for an iPhone asset name; `SkinImage(SkinArtName.FIND)` resolves the worn 外觀主題's art.
- `copySharedFonts`: `App/Resources/Fonts` → `res/font`, licences → `assets/licenses`. `SharedFonts.byPostScriptName`
  maps the PostScript names `skins.json` uses.
- `convertSharedSounds`: the iPhone `.caf` files (16-bit PCM) are re-boxed as `.wav` in `res/raw` (no external tool;
  a non-PCM `.caf` fails the build with the `afconvert` line to fix it). Played by `SkinFeedbackPlayer` (SoundPool).
- `copySharedAssets`: `market-data.json`, `nickname-blocklist.json`, and `App/Resources/Mascot3D/*.clip` → `assets/`
  (`.clip` stored uncompressed). A clip is the iPhone's own 3D render of 存股獸 as WebP frames ("MCL1", fps, count,
  lengths, frames: idle 60, wave 84, hop 40, turn 110 at 30 fps); `ui/mascot/Mascot.kt` decodes them off the main
  thread and plays the iPhone's reel. No .glb is in the repo, so there is no Filament/SceneView; the look is identical.
- `copySharedResources`: launcher icon from `AppIcon`.

Size note: the 359 character pictures are about 27 MB of JPEG and dominate the APK.

## Read the 外觀主題

```kotlin
val skin = LocalSkin.current          // AppSkin: id, name, colors, fonts, style, art, feedback, unlock
val p = skin.palette                  // page, ink, sub, dim, card, line, accent, up, down, extra(i)
Text("NT$1,234", style = skinText(SkinFont.Mono(13f), p.up))
SkinCard { SkinSectionHeading("配息") ; SkinLinkRow("配息月曆", "本月 3 筆", onClick = {}) }
SkinButton("儲存", onClick = save, stretch = true)
```

Never hard-code a colour or font in a screen: use `LocalSkin`, `skinText`, `Spacing`, and the `Skin*` components
(each draws per the skin's `style`: hexagon black-gold, pixel blocks, stitched paper, hand-drawn sketch, harvest).
`SkinPage(testTag)` is the scrolling page frame and keeps the game bar's space clear. `AppSkins` is a thin wrapper over
core `Skins` (all five themes, `SkinUnlock.Achievement` for 收成). Motion per skin: `SkinMotion.of(skin)` (stepped,
bounce, bob, particles); `ambientAllowed()` is false under reduced motion (animator scale 0), power saving, UI tests
(`LocalUiTesting`) or off screen; `rememberClock(running)` drives ambient drawing. `SkinStage`, `SkinDecor(page)`,
`SkinCheck`, `SkinBar` are the stage, background decor, check and bar. Debug builds: `--open skinKit` shows
every component; its chips switch the theme.

## Read and change data

```kotlin
val store = LocalAppStore.current                        // AppStore (ViewModel)
val portfolio by store.data.portfolio.collectAsStateWithLifecycle()
store.data.saveHolding(holding, logBuy = true)          // null = saved, else the text to show
store.data.toggleFavorite("0056"); store.data.addToComparison("00878")
store.data.recordDividend(record); store.data.saveAlerts(alerts)
store.data.updateGame { it.copy(coins = it.coins + 5) }
store.data.selectSkin("stitch")
val member by store.entitlement.collectAsStateWithLifecycle()   // isMember, isAIMember, hasMemberFeatures
```

`AppData` is one plain class (unit-tested on a temp folder); every write goes through `PortfolioStore.commit`
(achievements refreshed, size limit, atomic write, a file that cannot be read is kept and never overwritten). The
file layout is the iPhone's (spec 7.3): `files/ETFToGo/portfolio.json` plus `.histories`, `.holdings`, `.alerts`.
Settings use the iPhone's `@AppStorage` key names (`AppSettings.Keys`). The reward flows are extension functions in
`data/RecordFlows.kt` (same names and error texts as iPhone `PortfolioStore`): `launch()`/`checkIn()`, `acceptLevelUp`,
`applyTrade`/`replaceTrade`/`removeTrade`, `saveDividend`/`confirmPaid` (除息季 included), `quickDCADraft`/`logQuickDCA`,
`dcaStreak`/`markDCABackfill`. `pendingReward` holds a reward toast's coins (LEVEL×UP waits for it). Closes for 記一筆's
estimate come from the bundled `market-data.json` (`MarketCloses`). Flows still missing are listed in the TODO at the
top of `AppData.kt`.

## Navigate

Every iPhone `AppRoute` case is a `@Serializable` case of `nav.AppRoute` with the same name (`AppRoute.FundDetail("0050")`,
`AppRoute.Feature(Feature.TOOLS)`). Screens move with `LocalNavigator.current`:

- `push(route)`: on top of the current screen.
- `open(feature)`: a feature's first screen, from anywhere (lobby objects, quick pick).
- `openIn(feature, route)`: a screen with its feature underneath (notifications, deep links).
- `openFromLobby(route)`: a screen standing on the lobby (its bar title says so).
- `toLobby()`, `back()`, `showSheet(AppSheet.QUICK_DCA)`.

The shell draws the game bar under feature screens (`bar-lobby`, `bar-back`, `bar-title`, quick pick `quick-<feature>`),
hides it over forms (`AppRoute.hidesGameBar`), and names the stack by its first screen (`AppRoute.barTitle`). System
back pops one screen. A screen right above the lobby goes back to the lobby when pulled down past 120 dp.

### Add (port) a screen

1. Write the screen in `ui/<area>/`, reading `LocalSkin`, `LocalAppStore`, `LocalNavigator`. Give it the iPhone's
   accessibility identifiers as `Modifier.testTag(...)`, and its root `SkinPage(testTag = "<iPhone id>")`.
2. In `ui/shell/RouteScreen.kt`, move its route out of the placeholder list into its own branch.
3. If the iPhone added a new `AppRoute` case: add it to `nav/AppRoute.kt` (case, `allRouteSamples`, `title`, and
   `barTitle`/`hidesGameBar` if they differ) and a `screen<AppRoute.X>(registry, shell)` line in `nav/AppRoutes.kt`.
   `RouteListTest` reads `App/HomeScreens.swift` and fails until both exist.
4. Update `android/PARITY.md`.

Unported routes show `Placeholder`: the Chinese title, the iPhone case name and 「Android 還在做」, testTag
`placeholder-<case>`. Sheets likewise (`placeholder-sheet-<name>`).

## Launch flow and arguments

`LaunchGate`: opening (first launch, then once a day; `splash`, `opening-skip`) → onboarding until `onboarded`
(`onboarding-start`) → paywall when `AppStore.paywalled` (`member-paywall`, `ui/member/PaywallScreen`) → `AppShell`.
The first launch stops at 「→ 輕點開始 ←」 (`splash`), then the account gate (`AccountGate`: `login`, `login-google`,
`first-sync`, `first-sync-merge`…) until `store.account.phase` is READY, then the 4 onboarding pages (`onboarding`,
`habit-*`, `amount-*`, `etf-*`, `day-*`, `remind-*`, `onboarding-next`, `onboarding-start`); a later launch shows the
gate after the opening in place of the lobby. `--open splash|onboarding` and `--page <n>` force the first-launch pages in
UI tests, `--skip-onboarding` skips them. App lock is TODO.
Reminders (`reminders/`): 扣款日提醒, 配息入帳提醒 and 除息提醒 are planned as on iPhone (core `DCAReminderPlan`,
`ReminderPlans.kt`) and kept in `LocalReminders` (a plan in its own SharedPreferences file, one inexact
`setAndAllowWhileIdle` alarm for the soonest note, re-armed after a restart). `ReminderSync` (started from `AppStore`)
replans when the records, official notices or settings change; nothing is scheduled in UI tests. A tapped note's
`route` extra goes through `NotificationRoutes` to the shell (記一筆, 配息行事曆, 到價提醒).
新版本提醒 (`update/AppVersionCheck.kt`, `ui/update/AppUpdateViews.kt`): `AppStore` asks `etftogo_app_version` (anon key,
no account) on a cold start and on every return to the front, at most every 6 hours (every return while 「請更新」 covers
the app), and keeps the answer in `AppSettings` (`appVersion.*`, not synced). `LaunchGate` draws `AppUpdateOverlay`
under the lock: 「請更新存股獸」 (`update-required`) once the opening has gone, the sign-in screen included; 「有新版本」
(`update-available`) only in the app. No answer shows nothing; a kept `minimum` above `versionName` still covers the
app. Never under `--ui-testing`.
A tapped notification (each carries `OpeningLaunch.extra`) skips the opening, as on iPhone. 到價提醒 is also checked about
hourly in the background by WorkManager (`PriceAlertWork`, scheduled only while a member has an alert on). Files are
shared through the system share sheet with `share/ShareFiles.kt` (FileProvider over `cacheDir/shared/` only).

The iPhone's launch arguments come in the Intent extra `args`:

```
adb shell am start -n com.sonia.etftogo.debug/com.sonia.etftogo.MainActivity --esa args --ui-testing,--reset,--open,member
```

`--ui-testing` uses `files/ui-test/` (never the real records), skips the opening, and with `--reset` starts empty.
`--signed-out` (start at the sign-in screen), `--cloud-has-data` (the in-memory cloud has another phone's copy, so
signing in asks 「手機和雲端都有資料」), `--demo-member`, `--demo-store`, `--demo-monthly`, `--member-open <day>` (1–10;
4 and later: the paywall), `--skin <id>`, `--open <page>` (same page names as the iPhone's `launchStack`),
`--symbol <code>`, `--opening` work as on iPhone.

## Billing and membership (`billing/`, `ui/member/`)

Four auto-renewing subscriptions with the iPhone's product ids (`MembershipProducts`): 怪獸會員 monthly/yearly and
會員＋AI monthly/yearly, each with one base plan in Play Console. `BillingRepository` (behind `BillingGateway`, so tests use
a fake) connects with automatic reconnection, reads purchases at launch and each return to the front, acknowledges any
unacknowledged purchase at once, and publishes `Entitlement` (a suspended purchase gives nothing). Prices come from
Play (`quotes`), never from the app; the NT$ list price is only a dimmed label while Play is asked.

`MembershipStore` (`store.membership`) puts Play's answer together with 前 7 天全開 (core `MemberOpenDays`) into
`access: StateFlow<MemberAccess>`; `MemberAccess` is pure and holds the gates: `has(feature)`, `hasAI`, `openNow`,
`paywalled`, `opensBanner`. The 3 days' start lives in `noBackupFilesDir/member-open.json` with a copy in Google Block
Store, so a reinstall on the same phone does not restart them (`MemberOpenStorage.kt` explains why and cites the docs).

Gate a member screen with the composables in `ui/member/MemberLock.kt`:

```kotlin
SkinPage(testTag = "backtest") {
    MemberLock(MemberFeature.BACKTEST, preview = { SampleChart() }) { RealBacktest() }   // 【怪獸會員】
}
SkinPage(testTag = "ask-pocket") { AILock("問怪獸", pitch, "ask") { AskScreen() } }       // 【會員＋AI】
```

A plan change (月繳 ↔ 年繳, 怪獸會員 ↔ 會員＋AI) is a replacement of the held purchase; `PlanChange` picks the
replacement mode (see its comment for Google's documentation).

## Account and cloud sync

Same backend, calls and payload as the iPhone (Supabase `bpovoxjdqdwhhlfwgpep`, never changed from here):

- Sign-in: Credential Manager's Sign in with Google (`GetSignInWithGoogleOption` with `CloudConfig.googleWebClientId`
  and the SHA-256 of a raw nonce) gives an ID token; `POST /auth/v1/token?grant_type=id_token` with `provider=google`,
  the token and the raw nonce gives the session. The session is sealed with an AES-GCM key kept in the Android Keystore
  and stored in `noBackupFilesDir/account/session.bin` (never backed up or transferred). Tokens are refreshed a minute
  before they run out, one refresh at a time; a refused refresh token signs out keeping the records.
- Sync: `rpc/etftogo_sync_get`, `rpc/etftogo_sync_put` (version check), `functions/v1/etftogo-delete-account`. Rules are
  core's `SyncPayload`/`SyncMerge`/`SyncState`. A change to the records, alerts or a synced setting is sent 2 seconds
  later; going to the background sends it at once; back in front (at most every 30 s) and back online it asks again.
- `store.developer: StateFlow<Boolean>`: 開發者帳號 (`etftogo_is_developer()`) and its switch are on; membership and the
  paywall treat the phone as a member while true.
- The Supabase anon key and the privacy policy URL are read at build time from the iPhone's Swift files (BuildConfig).
- UI tests never reach Google or Supabase: the account is simulated and the cloud is in memory.

## Network

Only `HttpClient` talks to the network, and only to `NetworkPolicy.allowedHosts` over HTTPS without redirects; the
manifest's `network_security_config` forbids cleartext for the whole app. A new host needs a row in that table (who,
why) and in `NetworkPolicyTest`.

## Tests and build

```
cd android
GRADLE_OPTS="-Djava.io.tmpdir=D:/dev/tmp" ./gradlew :app:assembleDebug :app:testDebugUnitTest --console=plain
./gradlew :core:test        # rules against SharedFixtures/vectors
```

Unit tests (`src/test`): `PortfolioStoreTest`, `AppDataTest`, `HoldingFormTest`, `LobbyHeroTest`, `AppSkinsTest`,
`RouteListTest` (routes vs `App/HomeScreens.swift`), `EntitlementTest` (ids vs the iPhone, entitlement rules),
`NetworkPolicyTest`, `MemberAccessTest` (the paywall decision), `MembershipStoreTest`, `MemberOpenStorageTest`,
`PlanChangeTest`, `MemberPageTest`, `account/*` (`AuthTest`, `AccountStoreTest`, `CloudSyncTest`, `DeveloperAccessTest`),
`AppDataSyncTest`.

## Core APIs the app adapts around (to move into `android/core`)

- Import/export/recovery and catalogue refresh: see the TODO in `data/AppData.kt`.
- 打開我的券商: the iPhone opens App Store ids; Android opens a Google Play search for the app's name, because the
  brokers' Play package names have not been verified. Replace `BrokerApp.url` with `market://details?id=<package>`
  once each package is checked on its Play page (THE RULE in `LobbyLogic.kt` still applies).
