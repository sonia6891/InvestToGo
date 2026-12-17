package com.sonia.etftogo.core.models

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class FundFacetsTests {
    @Test fun readsTheFacetsFromTypeAndName() {
        val etf50 = Fund("0050", "元大台灣50", Strategy.SAVING, "TWSE", "元大台灣卓越50證券投資信託基金", "國內成分證券ETF")
        assertEquals("上市", etf50.marketName)
        assertEquals("台股", etf50.assetClass)
        assertEquals("股票", etf50.assetKind)
        assertEquals("一般型", etf50.structure)
        assertEquals("台灣", etf50.region)
        assertEquals("市值型", etf50.theme)
        assertEquals("被動型", etf50.managementType)
        assertEquals("元大投信", etf50.issuer)
        assertEquals("中高", etf50.riskLevel)
        assertEquals("跨產業", etf50.industry)

        val bond = Fund("00679B", "元大美債20年", Strategy.INCOME, "TPEx", null, "國外債券成分證券ETF")
        assertEquals("債券", bond.assetClass)
        assertEquals("債券", bond.assetKind)
        assertNull(bond.industry)
        assertEquals("美國", bond.region)
        assertEquals("中", bond.riskLevel)
        assertEquals("上櫃", bond.marketName)

        val lev = Fund("00631L", "元大台灣50正2", Strategy.RISK)
        assertEquals("槓桿型", lev.structure)
        assertEquals("槓桿／反向", lev.assetClass)
        assertEquals("高", lev.riskLevel)
        assertEquals("上市櫃", lev.marketName)

        val active = Fund("00981A", "主動統一台股增長", Strategy.UNCLASSIFIED)
        assertTrue(active.isActive)
        assertEquals("主動式", active.managementStyle)
        assertEquals("統一投信", active.issuer)
        assertEquals("反向型", Fund("00632R", "元大台灣50反1", Strategy.RISK).structure)
        assertEquals("商品", Fund("00635U", "期元大S&P黃金", Strategy.UNCLASSIFIED).assetKind)
        assertEquals("科技", Fund("00891", "中信關鍵半導體", Strategy.UNCLASSIFIED).industry)
    }

    /** 證券交易稅條例 第2-1條: leveraged and inverse bond ETFs are not exempt. */
    @Test fun onlyPlainBondETFsAreTaxExempt() {
        assertTrue(Fund("00679B", "元大美債20年", Strategy.INCOME, "TPEx", null, "國外債券成分證券ETF").taxExemptBond)
        kotlin.test.assertFalse(Fund("00680L", "元大美債20正2", Strategy.RISK).taxExemptBond)
        kotlin.test.assertFalse(Fund("00681R", "元大美債20反1", Strategy.RISK).taxExemptBond)
        kotlin.test.assertFalse(Fund("0050", "元大台灣50", Strategy.SAVING).taxExemptBond)
        // Actively managed: not a bond 指數股票型基金, so the law's stop does not cover it.
        kotlin.test.assertFalse(Fund("00986D", "主動復華金融債息", Strategy.INCOME).taxExemptBond)
    }
}
