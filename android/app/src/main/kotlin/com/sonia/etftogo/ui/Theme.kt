package com.sonia.etftogo.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import com.sonia.etftogo.ui.design.LocalSkin
import com.sonia.etftogo.ui.design.palette

/**
 * The first screens' colour names (A2), now read from the worn 外觀主題. New screens use `LocalSkin.current.palette`
 * and the components in ui/design directly; this stays so the lobby and 新增持有 keep compiling until they are ported.
 */
object Palette {
    val background: Color @Composable get() = LocalSkin.current.palette.page
    val card: Color @Composable get() = LocalSkin.current.palette.card
    val gold: Color @Composable get() = LocalSkin.current.palette.accent
    val text: Color @Composable get() = LocalSkin.current.palette.ink
    val muted: Color @Composable get() = LocalSkin.current.palette.sub
}
