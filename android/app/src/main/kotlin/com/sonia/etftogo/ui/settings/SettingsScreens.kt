package com.sonia.etftogo.ui.settings

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.sonia.etftogo.BuildConfig
import com.sonia.etftogo.account.CloudSync
import com.sonia.etftogo.core.analytics.FeeRate
import com.sonia.etftogo.core.analytics.SellCosts
import com.sonia.etftogo.core.support.KeyValueStore
import com.sonia.etftogo.data.AppSettings
import com.sonia.etftogo.lock.AppLockSettingsCard
import com.sonia.etftogo.lock.QuickLoginCard
import com.sonia.etftogo.lock.MascotPicture
import com.sonia.etftogo.nav.AppRoute
import com.sonia.etftogo.nav.LocalNavigator
import com.sonia.etftogo.ui.design.FixedColors
import com.sonia.etftogo.ui.design.LocalSkin
import com.sonia.etftogo.ui.design.SkinCard
import com.sonia.etftogo.ui.design.SkinDivider
import com.sonia.etftogo.ui.design.SkinFont
import com.sonia.etftogo.ui.design.SkinLinkRow
import com.sonia.etftogo.ui.design.SkinPage
import com.sonia.etftogo.ui.design.SkinPageTitle
import com.sonia.etftogo.ui.design.SkinSection
import com.sonia.etftogo.ui.design.SkinSeed
import com.sonia.etftogo.ui.design.SkinStage
import com.sonia.etftogo.ui.design.palette
import com.sonia.etftogo.ui.design.skinText
import com.sonia.etftogo.ui.lobby.BrokerApps
import com.sonia.etftogo.ui.lobby.BrokerPickerSheet
import com.sonia.etftogo.ui.records.BrokerFeeChoices
import com.sonia.etftogo.ui.records.RecordField
import com.sonia.etftogo.ui.records.RecordToggleRow
import com.sonia.etftogo.ui.shell.LocalAppStore

// 設定, 隱私與安全 and 關於存股獸 (iPhone App/HomeScreens.swift `SettingsView`, `PrivacyView`, `AboutView`).

/** 設定's account row: who is signed in and whether the cloud has every change (iPhone `SyncRow`, SYNC-STATUS-ROW). */
data class SyncRow(val text: String, val tone: Tone) {
    enum class Tone { NORMAL, WAITING, FAILED }

    companion object {
        /** [synced]: the cloud has answered at least once this launch (`CloudSync.lastSynced`). */
        fun of(provider: String?, status: CloudSync.Status, pending: Boolean, synced: Boolean): SyncRow {
            provider ?: return SyncRow("未登入", Tone.NORMAL)
            val (state, tone) = when (status) {
                CloudSync.Status.Syncing -> "同步中…" to Tone.NORMAL
                is CloudSync.Status.Failed -> "同步失敗" to Tone.FAILED
                is CloudSync.Status.Waiting -> "有變更尚未同步" to Tone.WAITING
                CloudSync.Status.Idle, CloudSync.Status.Synced -> when {
                    pending -> "有變更尚未同步" to Tone.WAITING
                    synced || status == CloudSync.Status.Synced -> "已同步" to Tone.NORMAL
                    else -> "自動同步" to Tone.NORMAL
                }
            }
            return SyncRow("已用 $provider 登入・$state", tone)
        }
    }
}

/** 設定's words and choices, kept apart from the drawing so they are unit-tested (iPhone `SettingsView`). */
object SettingsPage {
    const val netOnFooter = "市值＝股數 × 收盤價 − 預估賣出手續費（0.1425% × 折扣，無條件捨去，不低於最低手續費）− 證交稅（ETF 0.1%；被動式債券 ETF 2026 年底前免稅，主動式、槓桿、反向型除外）。國泰、永豐金、元大、富邦、凱基、群益先帶入常見的電子下單優惠，其他券商用原價（不打折、最低 20 元）；每個帳戶的優惠不同，請改成你自己的折扣。融資部位用同一家券商的折扣。"
    const val netOffFooter = "市值＝股數 × 收盤價，不扣賣出手續費與證交稅。"
    const val noBroker = "還沒選，第一次按「打開我的券商」時會問你"

    /** The brokers in the holdings (融資 with its broker), sorted, then "" for every other broker. */
    fun feeBrokers(holdingBrokers: List<String>): List<String> =
        holdingBrokers.map(SellCosts::brokerKey).filter { it.isNotEmpty() }.toSortedSet().toList() + ""

    /** What one broker's row shows: the viewer's rate, else the common rate, else the default, else the list price. */
    fun current(broker: String, rates: Map<String, FeeRate>): FeeRate =
        rates[broker] ?: if (broker.isEmpty()) SellCosts.standard else SellCosts.preset(broker) ?: rates[""] ?: SellCosts.standard

    fun name(broker: String): String = broker.ifEmpty { "其他券商（預設）" }
    fun key(broker: String): String = broker.ifEmpty { "default" }

    /** The tag beside a broker without a rate of the viewer's own: 常見優惠, or which price applies. */
    fun tag(broker: String, rates: Map<String, FeeRate>): String? = when {
        broker in rates -> null
        SellCosts.preset(broker) != null -> "常見優惠"
        broker.isEmpty() || "" !in rates -> "未設定・原價"
        else -> "未設定・用預設"
    }

    fun brokerLine(settings: KeyValueStore): String = BrokerApps.chosen(settings)?.let { "${it.name}・${it.app}" } ?: noBroker
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen() {
    val store = LocalAppStore.current
    val nav = LocalNavigator.current
    val p = LocalSkin.current.palette
    val settings = store.data.settings
    val skin by store.data.skin.collectAsStateWithLifecycle()
    val session by store.account.session.collectAsStateWithLifecycle()
    val status by store.cloudSync.status.collectAsStateWithLifecycle()
    val pending by store.cloudSync.pending.collectAsStateWithLifecycle()
    val lastSynced by store.cloudSync.lastSynced.collectAsStateWithLifecycle()
    var hidden by remember { mutableStateOf(settings.getBool(AppSettings.Keys.hideAmounts)) }
    var sound by remember { mutableStateOf(settings.getString(AppSettings.Keys.sound) != "false") }
    var netValue by remember { mutableStateOf(SellCosts.enabled(settings)) }
    var picking by remember { mutableStateOf(false) }
    var brokerLine by remember { mutableStateOf(SettingsPage.brokerLine(settings)) }
    val lockOn by store.lock.isOn.collectAsStateWithLifecycle()
    val biometricOn by store.lock.biometricOn.collectAsStateWithLifecycle()
    val patternOn by store.lock.patternOn.collectAsStateWithLifecycle()
    val sensor by store.lock.biometry.collectAsStateWithLifecycle()
    // What 快速登入 has on (iPhone `quickLoginSubtitle`).
    val quickLoginLine = if (!lockOn) "用生物辨識或圖案密碼解鎖 App" else {
        val ways = listOfNotNull(sensor.title.takeIf { biometricOn && sensor != com.sonia.etftogo.lock.LockBiometry.NONE }, "圖案密碼".takeIf { patternOn })
        if (ways.isEmpty()) "已上鎖・用 6 位數密碼解鎖" else "已開啟：${ways.joinToString("・")}"
    }

    SkinPage(testTag = "settings") {
        SkinPageTitle("設定")
        // 訂閱方案 first (iPhone `SettingsView`): the owner (2026-12-18) could not find where to buy (「找不到去哪裡購買」);
        // it is the same page as 工具 › 訂閱方案・外觀主題.
        SkinSection {
            SkinLinkRow("訂閱方案", "看方案、訂閱或管理訂閱", { nav.push(AppRoute.Member) }, Modifier.testTag("settings-plans"))
        }
        // 外觀主題 replaces a light/dark picker: the worn 外觀主題 decides light or dark (APPEARANCE-PICKER).
        SkinSection {
            SkinLinkRow("外觀主題", "目前：${skin.name}", { nav.push(AppRoute.Skins) }, Modifier.testTag("settings-skins"))
            SkinDivider(seed = 3uL)
            RecordToggleRow("隱藏金額", hidden, { hidden = it; settings.putBool(AppSettings.Keys.hideAmounts, it) }, tag = "settings-hide-amounts")
            SkinDivider(seed = 5uL)
            RecordToggleRow("音效", sound, { sound = it; settings.putBool(AppSettings.Keys.sound, it) }, tag = "settings-sound")
        }
        FeeSection(netValue) { netValue = it; settings.putBool(SellCosts.netKey, it) }
        // 我的券商 App: here a pick is only remembered; the lobby's button opens it.
        SkinSection(footer = BrokerApps.settingsNote) {
            SkinLinkRow(BrokerApps.settingsTitle, brokerLine, { picking = true }, Modifier.testTag("settings-broker-app")
                .semantics { contentDescription = "${BrokerApps.settingsTitle}：${BrokerApps.chosen(settings)?.name ?: "還沒選"}，${BrokerApps.changeTitle}" })
        }
        SkinSection(modifier = Modifier.testTag("settings-account")) {
            val row = SyncRow.of(session?.providerName, status, pending, lastSynced != null)
            val tint = when (row.tone) { SyncRow.Tone.FAILED -> FixedColors.red; SyncRow.Tone.WAITING -> FixedColors.orange; else -> null }
            SkinLinkRow("帳號與雲端備份", row.text, { nav.push(AppRoute.Account) }, tint = tint)
        }
        SkinSection {
            SkinLinkRow("資料更新", "報價、配息與 ETF 名單的更新狀態", { nav.push(AppRoute.Sources) }, Modifier.testTag("settings-sources"))
            SkinDivider(seed = 11uL)
            SkinLinkRow("備份與雲端", "雲端同步、備份檔與復原副本", { nav.push(AppRoute.Backup) }, Modifier.testTag("settings-backup"))
            SkinDivider(seed = 12uL)
            SkinLinkRow("富果行情連線", "使用你自己的 API Key", { nav.push(AppRoute.Connection) }, Modifier.testTag("settings-connection"))
            SkinDivider(seed = 13uL)
            SkinLinkRow("快速登入", quickLoginLine, { nav.push(AppRoute.QuickLogin) }, Modifier.testTag("settings-quick-login"))
            SkinDivider(seed = 15uL)
            SkinLinkRow("隱私與安全", "App 上鎖・資料存放與金鑰保存", { nav.push(AppRoute.Privacy) }, Modifier.testTag("settings-privacy"))
            SkinDivider(seed = 14uL)
            SkinLinkRow("關於存股獸", "版本・使用說明", { nav.push(AppRoute.About) }, Modifier.testTag("settings-about"))
        }
    }
    if (picking) ModalBottomSheet(onDismissRequest = { picking = false }, containerColor = p.page,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        BrokerPickerSheet(onPick = { picking = false; brokerLine = SettingsPage.brokerLine(settings) }, onCancel = { picking = false })
    }
}

/** 市值扣除預估賣出費用, and each broker's discount and minimum fee while it is on (iPhone `feeSection`). */
@Composable
private fun FeeSection(netValue: Boolean, onNet: (Boolean) -> Unit) {
    val store = LocalAppStore.current
    val portfolio by store.data.portfolio.collectAsStateWithLifecycle()
    var rates by remember { mutableStateOf(SellCosts.rates(store.data.settings)) }
    val brokers = SettingsPage.feeBrokers(portfolio.holdings.map { it.broker })
    SkinSection(footer = if (netValue) SettingsPage.netOnFooter else SettingsPage.netOffFooter) {
        RecordToggleRow("市值扣除預估賣出費用", netValue, onNet, tag = "settings-net-value")
        if (netValue) brokers.forEach { broker ->
            SkinDivider(seed = SkinSeed.of(broker))
            FeeRow(broker, rates) { rate ->
                rates = rates + (broker to rate.valid)
                SellCosts.save(rates, store.data.settings)
            }
        }
    }
}

/** One broker's discount and minimum; what is typed stays as typed while it reads as the rate ("2." on the way to 2.8). */
@Composable
private fun FeeRow(broker: String, rates: Map<String, FeeRate>, onSave: (FeeRate) -> Unit) {
    val p = LocalSkin.current.palette
    val current = SettingsPage.current(broker, rates)
    val key = SettingsPage.key(broker)
    var discount by remember(broker) { mutableStateOf(BrokerFeeChoices.plain(current.discount)) }
    var minimum by remember(broker) { mutableStateOf(BrokerFeeChoices.plain(current.minimum)) }
    LaunchedEffect(current) {
        if (BrokerFeeChoices.number(discount) != current.discount) discount = BrokerFeeChoices.plain(current.discount)
        if (BrokerFeeChoices.number(minimum) != current.minimum) minimum = BrokerFeeChoices.plain(current.minimum)
    }
    Column(Modifier.padding(vertical = 6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(SettingsPage.name(broker), style = skinText(SkinFont.Title(14f), p.ink))
            SettingsPage.tag(broker, rates)?.let { tag ->
                Text(tag, style = skinText(SkinFont.Title(11f), if (tag == "常見優惠") p.accent else FixedColors.orange))
            }
        }
        Row(Modifier.semantics { contentDescription = "${SettingsPage.name(broker)} 手續費折扣（折）與最低手續費（元）" },
            horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            RecordField(discount, { text ->
                discount = text
                BrokerFeeChoices.number(text)?.takeIf { it != current.discount }?.let { onSave(current.copy(discount = it)) }
            }, "10", Modifier.weight(1f), unit = "折", number = true, tag = "settings-fee-discount-$key")
            RecordField(minimum, { text ->
                minimum = text
                BrokerFeeChoices.number(text)?.takeIf { it != current.minimum }?.let { onSave(current.copy(minimum = it)) }
            }, "20", Modifier.weight(1f), unit = "元", number = true, tag = "settings-fee-minimum-$key")
        }
    }
}

/** 隱私與安全's words (iPhone `PrivacyView`), in Android's terms: 手機, Android Keystore, Google Play. */
object PrivacyPage {
    const val storage = "持有、配息與交易紀錄存在這支手機，並備份到你登入的帳號（雲端備份，存放在 Supabase 的伺服器，傳輸全程加密），換手機登入同一個帳號就會回來；也可在「備份與雲端」另外匯出。富果金鑰與 App 上鎖密碼不會離開這支手機。"
    const val battle = "發出或接受挑戰時，你的暱稱和出戰的 5 張卡（含訓練等級）會存在雲端，只有對戰雙方看得到；對手看不到你的持股、金額和電子郵件。等待中的挑戰 7 天後失效，完成的對戰保留 1 年；刪除帳號時會一併刪除。"
    const val aiTitle = "AI 助手（會員＋AI）"
    val ai = listOf(
        "除了語音記帳（見下方），只有按下送出時，畫面上「我只看這幾行喔」列出的內容才會經由我們的伺服器交給 AI 服務（Anthropic）產生回覆；不含帳號、電子郵件或姓名，不會被保存，也不會拿去訓練模型。伺服器只記每月用了幾次。內容僅供參考，不構成投資建議。",
        "說明書重點與集保 PDF 匯入在手機上讀取 PDF，只有按下按鈕時才送出其中的文字。",
        // iPhone's third paragraph (Apple 的語音辨識) in Android's terms, as ui/ai/VoiceRecognizer.kt does it: the phone's own
        // recognizer when it has one that takes zh-TW (Android 12+), otherwise the phone's system recognition service.
        voice,
    )
    const val voice = "語音記帳只在你點一下之後才聽：手機能自己辨識時（Android 12 以上、手機有中文語音模型）就在手機上辨識，否則交給手機的系統語音辨識服務（多數手機是 Google 的）；不會錄下來存檔，也不會傳到我們的伺服器。說完後，辨識出的文字會連同你持有的 ETF 代號與名稱，經由我們的伺服器交給 AI 整理成一筆，你確認後才會記下。App 不會在背景聆聽。"
    const val fugle = "使用 Android Keystore 加密保存，只傳給富果官方 API，不寫入備份。"
    // Meta App Events (telemetry/MetaEvents.kt), iPhone's 「廣告成效（Meta）」 card in Android's terms. Shown only in a build that
    // reports to Meta (release builds made by the Android release workflow), so debug builds never claim it.
    const val metaTitle = "廣告成效（Meta）"
    val meta = listOf(
        "為了知道廣告帶來多少下載，App 會用 Meta（Facebook）的工具回報：安裝、開啟 App、第一次記下一筆紀錄（只回報有記，不含內容），以及購買會員時的方案、價格與幣別，連同工具運作所需的裝置基本資訊。",
        "不會傳送：持股、投資金額、配息與交易紀錄，也不傳送你的帳號、電子郵件或姓名。",
        "不收集手機的廣告 ID。",
    )
    fun showsMeta(appId: String = BuildConfig.META_APP_ID, clientToken: String = BuildConfig.META_CLIENT_TOKEN): Boolean =
        com.sonia.etftogo.telemetry.MetaEventsConfig.make(appId, clientToken, testing = false) != null

    /** The AI card shows where the plan is offered or its tools are open (iPhone `showsAIPlan || showsAITools`, = on sale, held, or open). */
    fun showsAI(access: com.sonia.etftogo.billing.MemberAccess): Boolean = access.showsAIPlan || access.hasAI
}

@Composable
fun PrivacyScreen() {
    val store = LocalAppStore.current
    val nav = LocalNavigator.current
    val uri = LocalUriHandler.current
    val p = LocalSkin.current.palette
    val access by store.membership.access.collectAsStateWithLifecycle()
    SkinPage(testTag = "privacy") {
        SkinPageTitle("隱私與安全")
        SkinCard(Modifier.testTag("privacy-storage")) {
            Heading("資料存放")
            Paragraph(PrivacyPage.storage)
            Text("帳號與雲端備份", style = skinText(SkinFont.Title(14f), p.accent), modifier = Modifier.defaultMinSize(minHeight = 44.dp)
                .clickable(role = Role.Button) { nav.push(AppRoute.Account) }.padding(top = 12.dp).testTag("privacy-account"))
        }
        // Android sends no crash reports and no usage statistics yet: those two iPhone cards would say what is not so.
        if (PrivacyPage.showsMeta()) SkinCard(Modifier.testTag("privacy-meta")) {
            Heading(PrivacyPage.metaTitle)
            PrivacyPage.meta.forEach { Paragraph(it) }
        }
        SkinCard(Modifier.testTag("privacy-battle")) { Heading("對戰與暱稱"); Paragraph(PrivacyPage.battle) }
        if (PrivacyPage.showsAI(access)) SkinCard(Modifier.testTag("privacy-ai")) {
            Heading(PrivacyPage.aiTitle)
            PrivacyPage.ai.forEach { Paragraph(it) }
        }
        SkinCard(Modifier.testTag("privacy-fugle")) { Heading("富果金鑰"); Paragraph(PrivacyPage.fugle) }
        AppLockSettingsCard(store.lock)
        QuickLoginCard(store.lock)
        Text("隱私權政策", style = skinText(SkinFont.Title(14f), p.accent), modifier = Modifier.defaultMinSize(minHeight = 44.dp)
            .clickable(role = Role.Button) { uri.openUri(BuildConfig.PRIVACY_URL) }.padding(vertical = 12.dp).testTag("privacy-policy"))
    }
}

/** 設定 › 快速登入 (iPhone `QuickLoginView`): App 上鎖 first, then biometrics and 圖案密碼. */
@Composable
fun QuickLoginScreen() {
    val store = LocalAppStore.current
    SkinPage(testTag = "quick-login") {
        SkinPageTitle("快速登入")
        AppLockSettingsCard(store.lock)
        QuickLoginCard(store.lock)
    }
}

/** 關於存股獸's words (iPhone `AboutView`). */
object AboutPage {
    val guide = listOf(
        "登入後備份到雲端；未登入時只存在這支手機。",
        "策略分類依 ETF 名稱規則整理，不是投資建議或收益保證。沒有可靠資料的欄位不顯示估計值；試算結果是情境假設。",
    )
    const val sources = "每日開盤、收盤價與指數衍生自臺灣證券交易所「上市個股日成交資訊」「每日收盤行情－大盤統計資訊」及證券櫃檯買賣中心「上櫃股票收盤行情」「櫃買指數歷史資料」，該資料係依據政府資料開放授權條款（Open Government Data License）進行公眾釋出，使用者於遵守本條款各項規定之前提下，得利用之。"
    const val licenseTitle = "政府資料開放授權條款：data.gov.tw/license"
    const val licenseUrl = "https://data.gov.tw/license"
    const val more = "ETF 名單（臺灣證券交易所「基金基本資料彙總表」）與配息公告（「上市股票除權除息預告表」「上櫃股票除權除息預告表」）同樣取自兩所的開放資料。使用你自己的富果金鑰時，盤中行情由富果提供；資訊來源：臺灣證券交易所、證券櫃檯買賣中心。"
    const val disclaimer = "本 App 與上述機構沒有合作或背書關係；資料僅供參考，交易請以券商與交易所公告為準。"
    fun version(name: String) = "版本 $name"
}

@Composable
fun AboutScreen() {
    val uri = LocalUriHandler.current
    val p = LocalSkin.current.palette
    SkinPage(testTag = "about") {
        SkinPageTitle("關於存股獸")
        SkinCard {
            Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                SkinStage(84.dp) { MascotPicture(Modifier.padding(6.dp)) }
                Text("存股獸", style = skinText(SkinFont.Title(20f), p.ink))
                Text(AboutPage.version(BuildConfig.VERSION_NAME), style = skinText(SkinFont.Mono(11f), p.sub), modifier = Modifier.testTag("about-version"))
            }
        }
        SkinCard {
            Heading("使用說明")
            AboutPage.guide.forEach { Text(it, style = skinText(SkinFont.Body(13f), p.sub), modifier = Modifier.padding(top = 6.dp)) }
        }
        SkinCard(Modifier.testTag("about-sources")) {
            Heading("資料來源與授權")
            Column(Modifier.padding(top = 6.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(AboutPage.sources, style = skinText(SkinFont.Body(13f), p.sub))
                Text(AboutPage.licenseTitle, style = skinText(SkinFont.Title(13f), p.accent), modifier = Modifier.defaultMinSize(minHeight = 44.dp)
                    .clickable(role = Role.Button) { uri.openUri(AboutPage.licenseUrl) }.padding(vertical = 12.dp).testTag("about-license"))
                Text(AboutPage.more, style = skinText(SkinFont.Body(13f), p.sub))
                Text(AboutPage.disclaimer, style = skinText(SkinFont.Body(13f), p.sub))
            }
        }
    }
}

@Composable
private fun Heading(text: String) = Text(text, style = skinText(SkinFont.Title(16f), LocalSkin.current.palette.ink))

@Composable
private fun Paragraph(text: String) = Text(text, style = skinText(SkinFont.Body(13f), LocalSkin.current.palette.sub), modifier = Modifier.padding(top = 6.dp))
