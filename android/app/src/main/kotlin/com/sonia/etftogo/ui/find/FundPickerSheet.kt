package com.sonia.etftogo.ui.find

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.sonia.etftogo.ui.design.LocalSkin
import com.sonia.etftogo.ui.design.SkinFont
import com.sonia.etftogo.ui.design.SkinSearchField
import com.sonia.etftogo.ui.design.palette
import com.sonia.etftogo.ui.design.skinText
import com.sonia.etftogo.ui.shell.LocalAppStore

/**
 * A searchable list of the ETF list in the skin, for choosing one fund (iPhone `FundPickerSheet`, 三檔比較's slots). Codes
 * in [excluded] (those already chosen) are left out. The order is the match's and the list's own ([FundPicker.matches]):
 * no fund is put forward over another. Tapping a row calls [onPick] with its code, then [onDismiss]; 「取消」 and a swipe
 * down call [onDismiss] only. Show it while the caller's own state says so:
 *
 * ```
 * if (picking != null) FundPickerSheet("選擇 ETF", onDismiss = { picking = null }, onPick = { code -> ... }, excluded = chosen)
 * ```
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FundPickerSheet(title: String, onDismiss: () -> Unit, onPick: (String) -> Unit, excluded: Set<String> = emptySet()) {
    val store = LocalAppStore.current
    val p = LocalSkin.current.palette
    val catalog by store.market.catalog.collectAsStateWithLifecycle()
    val portfolio by store.data.portfolio.collectAsStateWithLifecycle()
    val daily by store.market.daily.collectAsStateWithLifecycle()
    store.market.liveQuotes.collectAsStateWithLifecycle().value // 盤中即時 prices redraw it
    var query by rememberSaveable { mutableStateOf("") }
    val found = FundPicker.matches(query, catalog?.funds ?: emptyList(), excluded)
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = p.page) {
        Column(Modifier.fillMaxSize()) {
            SkinSheetHeader(title, trailing = "取消", onTrailing = onDismiss)
            SkinSearchField(query, { query = it }, Discover.searchPrompt, Modifier.padding(horizontal = 16.dp).padding(bottom = 8.dp),
                testTag = "fund-picker-search")
            LazyColumn(Modifier.fillMaxWidth().weight(1f).padding(horizontal = 16.dp)) {
                if (found.isEmpty()) item {
                    Text(FundPicker.emptyText(query), style = skinText(SkinFont.Body(14f), p.sub), textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth().padding(vertical = 24.dp))
                }
                items(found, key = { it.id }) { fund ->
                    // Read so a new close or saved quote redraws the row.
                    portfolio.quotes.size; daily?.fetchedAt
                    FundRow(fund, store.market.quote(fund.id), "fund-change-${fund.id}", onClick = { onPick(fund.id); onDismiss() },
                        modifier = Modifier.fillMaxWidth().testTag("fund-picker-${fund.id}"))
                    RowRule()
                }
            }
        }
    }
}
