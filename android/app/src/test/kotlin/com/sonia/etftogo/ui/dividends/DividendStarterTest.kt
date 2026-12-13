package com.sonia.etftogo.ui.dividends

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse

/** 2026-12-13 改版：新手的配息頁一定有四區，每區說明之後會出現什麼並給一個下一步，而且沒有任何數字（iPhone DividendStarterTests）。 */
class DividendStarterTest {
    @Test
    fun fourSectionsInTheDraftOrder() {
        for (watching in listOf(false, true)) {
            val sections = DividendStarter.sections(watching)
            assertEquals(listOf(DividendStarter.Kind.CALENDAR, DividendStarter.Kind.RECENT, DividendStarter.Kind.MONTH, DividendStarter.Kind.YEAR),
                sections.map { it.kind })
            assertEquals(listOf("配息行事曆", "近期配息", "本月股息", "年度配息統計"), sections.map { it.title })
            assertEquals(4, sections.map { it.id }.toSet().size, "每區有自己的 id")
        }
    }

    @Test
    fun calendarOpensWhenSomethingIsWatched() {
        val watching = DividendStarter.sections(watching = true)[0]
        assertEquals(DividendStarter.Step.OPEN_CALENDAR, watching.step, "自選的代號已經標在行事曆上")
        assertEquals("打開行事曆", watching.stepTitle)
        val empty = DividendStarter.sections(watching = false)[0]
        assertEquals(DividendStarter.Step.FIND_ETF, empty.step, "沒有自選時行事曆是空的，所以下一步是去找 ETF")
        assertEquals("去找 ETF", empty.stepTitle)
    }

    @Test
    fun otherSectionsNextSteps() {
        val sections = DividendStarter.sections(watching = false)
        assertEquals(DividendStarter.Step.ADD_HOLDING, sections[1].step)
        assertEquals("＋ 加一檔", sections[1].stepTitle)
        assertEquals(DividendStarter.Step.LOG_DIVIDEND, sections[2].step)
        assertEquals("記這個月的配息", sections[2].stepTitle)
        assertEquals(DividendStarter.Step.LOG_DIVIDEND, sections[3].step)
        assertEquals("補記以前的配息", sections[3].stepTitle)
        // 只有頁面的主按鈕叫「記一筆配息」（UI 測試用這個名字找它）。
        assertFalse(sections.any { it.stepTitle == "記一筆配息" })
        assertEquals(4, sections.map { it.stepTitle }.toSet().size, "每個下一步的字都不一樣")
    }

    @Test
    fun noFiguresAndNoBannedWords() {
        for (watching in listOf(false, true)) {
            for (item in DividendStarter.sections(watching)) {
                val text = item.title + item.detail + item.stepTitle
                assertFalse(text.any { it.isDigit() }, "還沒有東西可以算之前不出現數字：$text")
                assertFalse(text.contains("NT$"), text)
                for (word in listOf("皮膚", "免費")) assertFalse(text.contains(word), text)
            }
        }
    }
}
