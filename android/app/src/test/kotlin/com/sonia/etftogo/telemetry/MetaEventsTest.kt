package com.sonia.etftogo.telemetry

import com.sonia.etftogo.BuildConfig
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Meta App Events on Android (MetaEvents.kt): the pure seam, as the iPhone's Tests/MetaEventsTests.swift. */
class MetaEventsTest {
    @Test
    fun missingBlankOrNonNumericValuesLeaveMetaOff() {
        for (id in listOf(null, "", " ", "\$(META_APP_ID)", "not an id")) assertNull(MetaEventsConfig.make(id, "token", testing = false), "app id $id")
        for (token in listOf(null, "", "  ")) assertNull(MetaEventsConfig.make("1234567890", token, testing = false), "token $token")
    }

    @Test
    fun uiTestsLeaveMetaOff() {
        assertNull(MetaEventsConfig.make("1234567890", "token", testing = true))
    }

    @Test
    fun realValuesAreTrimmed() {
        assertEquals(MetaEventsConfig("1234567890", "token"), MetaEventsConfig.make(" 1234567890 ", " token ", testing = false))
    }

    @Test
    fun thisBuildHasNoAppIdSoMetaStaysOff() {
        // Only the release build type carries Meta's id: debug builds and the tests that run on them never report.
        assertNull(MetaEventsConfig.make(BuildConfig.META_APP_ID, BuildConfig.META_CLIENT_TOKEN, testing = false))
    }

    @Test
    fun subscribeCarriesTheIdsMetaPairsWithItsOwnPurchaseEvent() {
        assertEquals(
            mapOf("fb_currency" to "TWD", "fb_iap_product_id" to "member_yearly", "fb_iap_purchase_token" to "tok"),
            MetaEventValues.subscribe("TWD", "member_yearly", "tok"),
        )
    }

    @Test
    fun firstRecordIsSentOnce() {
        assertTrue(MetaEventValues.claimFirstRecord(alreadySent = false))
        assertFalse(MetaEventValues.claimFirstRecord(alreadySent = true))
        assertEquals(mapOf("fb_content_id" to "first_record", "fb_success" to "1"), MetaEventValues.firstRecord)
    }

    @Test
    fun theEventValuesAreTheIPhonesOwn() {
        val text = File("../../App/Telemetry/MetaEvents.swift").readText()
        assertNotNull(Regex("""firstRecordKey = "${MetaEventValues.firstRecordKey}"""").find(text))
        assertTrue(text.contains("""["fb_content_id": "first_record", "fb_success": "1"]"""))
        assertTrue(text.contains(".completedTutorial"))
    }
}
