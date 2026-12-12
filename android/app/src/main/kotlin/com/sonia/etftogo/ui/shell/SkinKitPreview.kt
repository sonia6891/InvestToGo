package com.sonia.etftogo.ui.shell

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.sonia.etftogo.core.design.SkinArtName
import com.sonia.etftogo.ui.design.AppSkins
import com.sonia.etftogo.ui.design.LocalSkin
import com.sonia.etftogo.ui.design.SkinButton
import com.sonia.etftogo.ui.design.SkinCard
import com.sonia.etftogo.ui.design.SkinChip
import com.sonia.etftogo.ui.design.SkinDivider
import com.sonia.etftogo.ui.design.SkinFont
import com.sonia.etftogo.ui.design.SkinImage
import com.sonia.etftogo.ui.design.SkinLinkRow
import com.sonia.etftogo.ui.design.SkinPage
import com.sonia.etftogo.ui.design.SkinPageTitle
import com.sonia.etftogo.ui.design.SkinSectionHeading
import com.sonia.etftogo.ui.design.SkinTag
import com.sonia.etftogo.ui.design.palette
import com.sonia.etftogo.ui.design.skinText

/**
 * Every kit component in the worn 外觀主題 (iPhone `SkinKitPreview`, debug builds only, `--open skinKit`). The chips at
 * the top switch 外觀主題 for the whole app, to check each one by eye.
 */
@Composable
fun SkinKitPreview() {
    val store = LocalAppStore.current
    val skin by store.data.skin.collectAsStateWithLifecycle()
    val p = LocalSkin.current.palette
    var chip by remember { mutableStateOf(0) }
    SkinPage(testTag = "skin-kit") {
        SkinPageTitle("外觀元件預覽")
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(AppSkins.carouselOrder) { id -> SkinChip(AppSkins.named(id).name, id == skin.id, { store.data.selectSkin(id) }) }
        }
        SkinSectionHeading("字體")
        SkinCard {
            Text("1,234", style = skinText(SkinFont.Big(56f), p.accent))
            Text("標題 存股獸", style = skinText(SkinFont.Title(18f), p.ink))
            Text("內文：每月定期定額，慢慢養大怪獸。", style = skinText(SkinFont.Body(15f), p.sub))
            Text("NT$12,345 +1.23%", style = skinText(SkinFont.Mono(13f), p.up))
        }
        SkinSectionHeading("按鈕")
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            SkinButton("加入怪獸", onClick = {})
            SkinButton("取消", onClick = {}, primary = false)
        }
        SkinButton("儲存", onClick = {}, stretch = true)
        SkinSectionHeading("標籤與篩選")
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            SkinTag("市值型")
            SkinTag("+2.4%", tint = p.up)
            SkinTag("-1.1%", tint = p.down)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            listOf("全部", "高股息", "市值型").forEachIndexed { i, t -> SkinChip(t, chip == i, { chip = i }) }
        }
        SkinSectionHeading("列與分隔")
        SkinCard {
            SkinLinkRow("提醒中心", "除息、入帳、扣款日通知你", onClick = {}, art = SkinArtName.REMINDER)
            SkinDivider()
            SkinLinkRow("資料來源", "同步失敗", onClick = {}, art = SkinArtName.FEES, tint = p.up)
        }
        SkinSectionHeading("圖")
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            SkinArtName.entries.take(7).forEach { SkinImage(it, Modifier.size(40.dp)) }
        }
    }
}
