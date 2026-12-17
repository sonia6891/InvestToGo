package com.sonia.etftogo.ui.pocket

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.sonia.etftogo.AppStore
import com.sonia.etftogo.core.analytics.SplitAdjust
import com.sonia.etftogo.core.analytics.SplitQuestion
import com.sonia.etftogo.core.support.DataChecks
import com.sonia.etftogo.ui.design.LocalSkin
import com.sonia.etftogo.ui.design.SkinButton
import com.sonia.etftogo.ui.design.SkinCard
import com.sonia.etftogo.ui.design.SkinFont
import com.sonia.etftogo.ui.design.palette
import com.sonia.etftogo.ui.design.skinText
import com.sonia.etftogo.ui.detail.ErrorText
import com.sonia.etftogo.ui.shell.LocalAppStore

/**
 * 分割 questions on this phone (iPhone `SplitQuestions`): which ones were answered, and the price a question is judged on.
 * The answers stay in the settings under [doneKey] and are never synced: a converted holding is not asked about on any
 * phone anyway (`SplitAdjust.preSplit`).
 */
object SplitQuestions {
    /** iPhone's `UserDefaults` key: the answered keys, one per line (`SplitQuestion.dismissKey`, `tradesKey`). */
    const val doneKey = "splitQuestions.done"

    /** The latest NT$ price of [symbol] and its day, as the holdings list prices it (iPhone `store.quote`). */
    fun price(store: AppStore, symbol: String): Pair<Double, String>? =
        store.market.quote(symbol)?.takeIf { it.isTWD && it.price > 0 }?.let { it.price to it.date }

    /** The question 怪獸 shows now, one holding at a time; null when there is none. */
    fun current(store: AppStore, done: String?): SplitQuestion? =
        SplitAdjust.first(store.data.portfolio.value.holdings, store.market.splits.events.value, DataChecks.day(store.data.now()),
            SplitAdjust.keys(done)) { price(store, it) }

    /**
     * 「幫我換算」: the holding (and, the first time for its code at its broker, the earlier trades) in the new unit, saved
     * like any edit so it syncs; then the question is kept as answered. Returns the save's failure, or null.
     */
    fun convert(store: AppStore, question: SplitQuestion): String? {
        val settings = store.data.settings
        val done = settings.getString(doneKey)
        val price = price(store, question.holding.symbol)?.first ?: return null
        val trades = question.tradesKey !in SplitAdjust.keys(done)
        store.data.update { SplitAdjust.apply(it, question, price, trades) }?.let { return it }
        settings.putString(doneKey, SplitAdjust.adding(done, question.dismissKey, question.tradesKey))
        return null
    }

    /** 「我記的已經是分割後的股數」: this holding is not asked about this split again on this phone. */
    fun keep(store: AppStore, question: SplitQuestion) {
        val settings = store.data.settings
        settings.putString(doneKey, SplitAdjust.adding(settings.getString(doneKey), question.dismissKey))
    }
}

/**
 * 怪獸's card for a holding recorded before an ETF split (iPhone `SplitQuestionCard`): what happened, the shares and the
 * cost per unit before and after, 「幫我換算」 and 「我記的已經是分割後的股數」. One holding at a time; nothing shows when
 * no holding needs it.
 */
@Composable
fun SplitQuestionCard() {
    val store = LocalAppStore.current
    val p = LocalSkin.current.palette
    // Redrawn when the records, the split list or a price changes.
    store.data.portfolio.collectAsStateWithLifecycle().value
    store.market.splits.events.collectAsStateWithLifecycle().value
    store.market.daily.collectAsStateWithLifecycle().value
    store.market.liveQuotes.collectAsStateWithLifecycle().value
    var done by remember { mutableStateOf(store.data.settings.getString(SplitQuestions.doneKey)) }
    var error by remember { mutableStateOf<String?>(null) }
    val question = SplitQuestions.current(store, done) ?: return
    SkinCard(Modifier.fillMaxWidth().testTag("pocket-split")) {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(question.title, style = skinText(SkinFont.Title(14f), p.ink))
            Text(question.message, style = skinText(SkinFont.Body(13f), p.ink), modifier = Modifier.testTag("pocket-split-text"))
            error?.let { ErrorText(it) }
        }
        Column(Modifier.padding(top = 10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            SkinButton(question.convertTitle, onClick = {
                error = SplitQuestions.convert(store, question)
                done = store.data.settings.getString(SplitQuestions.doneKey)
            }, stretch = true, modifier = Modifier.testTag("pocket-split-convert"))
            SkinButton(question.keepTitle, onClick = {
                SplitQuestions.keep(store, question)
                error = null
                done = store.data.settings.getString(SplitQuestions.doneKey)
            }, primary = false, stretch = true, modifier = Modifier.testTag("pocket-split-keep"))
        }
    }
}
