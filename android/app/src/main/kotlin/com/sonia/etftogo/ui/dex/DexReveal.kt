package com.sonia.etftogo.ui.dex

import androidx.compose.runtime.Composable
import com.sonia.etftogo.data.DexRevealItem

// STUB: replaced by the dex port (iPhone App/Dex/DexRevealView.swift).

/**
 * The card reveal over the page (testTag `dex-reveal`): the card back, the face, the reward (`dex-reveal-reward`), then
 * 「收下」 (`dex-reveal-accept`, calls [onDone]) and 「看圖鑑」 (calls [onOpenCard]).
 */
@Composable
fun DexRevealDialog(item: DexRevealItem, onDone: () -> Unit, onOpenCard: () -> Unit) {}
