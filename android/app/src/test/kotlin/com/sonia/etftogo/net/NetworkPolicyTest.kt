package com.sonia.etftogo.net

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class NetworkPolicyTest {
    @Test
    fun theTableIsSpec75PlusTheAppsBackend() {
        assertEquals(
            setOf(
                "www.twse.com.tw", "openapi.twse.com.tw", "www.tpex.org.tw", "info.tpex.org.tw", "www.sitca.org.tw",
                "etfapi.yuantaetfs.com", "cwapi.cathaysite.com.tw", "websys.fsit.com.tw", "www.capitalfund.com.tw",
                "www.fhtrust.com.tw", "www.ctbcinvestments.com.tw", "api.fugle.tw", "bpovoxjdqdwhhlfwgpep.supabase.co",
            ),
            NetworkPolicy.allowedHosts.map { it.name }.toSet(),
        )
        assertEquals(NetworkPolicy.allowedHosts.size, NetworkPolicy.allowedHosts.map { it.name }.toSet().size)
    }

    @Test
    fun onlyHttpsToAnAllowedHost() {
        assertTrue(NetworkPolicy.allows("https://openapi.twse.com.tw/v1/exchangeReport/STOCK_DAY_ALL"))
        assertTrue(NetworkPolicy.allows("https://WWW.TWSE.COM.TW/rwd/zh/ETF/list"))
        assertFalse(NetworkPolicy.allows("http://www.twse.com.tw/"))
        assertFalse(NetworkPolicy.allows("https://evil.example.com/"))
        assertFalse(NetworkPolicy.allows("https://www.twse.com.tw.evil.example.com/"))
        assertFalse(NetworkPolicy.allows("https://user@www.twse.com.tw/"))
        assertFalse(NetworkPolicy.allows("https://www.twse.com.tw:8443/"))
        assertFalse(NetworkPolicy.allows("not a url"))
    }
}
