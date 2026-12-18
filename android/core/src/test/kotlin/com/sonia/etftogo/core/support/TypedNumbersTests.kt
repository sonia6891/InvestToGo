package com.sonia.etftogo.core.support

import com.sonia.etftogo.core.importing.ScreenshotImport
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** Numbers typed with the phone region's decimal separator, and numbers written into fields (iPhone TypedNumbersTests.swift). */
class TypedNumbersTests {
    @Test fun germanReadsTheCommaAsTheDecimalPoint() {
        assertEquals(150.5, typedNumber("150,5", ','))
        assertEquals(1500.0, typedNumber("1.500", ','))
        assertEquals(1500.25, typedNumber("1.500,25", ','))
        assertEquals(1234567.5, typedNumber("1.234.567,5", ','))
        assertEquals(1.5, typedNumber("1,5", ','))
    }

    @Test fun frenchGroupsWithSpaces() {
        assertEquals(1500.5, typedNumber("1\u202F500,5", ','))
        assertEquals(1500.5, typedNumber("1\u00A0500,5", ','))
        assertEquals(1500.5, typedNumber(" 1 500,5 ", ','))
    }

    @Test fun taiwanReadsTheCommaAsGrouping() {
        assertEquals(1500.0, typedNumber("1,500", '.'))
        assertEquals(4.5, typedNumber("4.5", '.'))
        assertEquals(150.5, typedNumber("150.5", '.'))
        assertEquals(1234567.89, typedNumber("1,234,567.89", '.'))
        assertEquals(-20.0, typedNumber("-20", '.'))
        assertEquals(0.5, typedNumber(".5", '.'))
        assertEquals(3000.0, typedNumber("３，０００", '.'), "A Chinese keyboard's fullwidth digits and comma")
        // Grouped by 萬, as some write in Taiwan.
        assertEquals(10000.0, typedNumber("1,0000", '.'), "Not 1")
        assertEquals(1234567890.0, typedNumber("12,3456,7890", '.'))
        assertEquals(30000L, typedWhole("3,0000", '.'))
        assertEquals(1.0, typedNumber("1,0000", ','), "Where ',' is the decimal point it stays one")
    }

    @Test fun aSeparatorThatCannotBeGroupingIsTheDecimalPoint() {
        assertEquals(150.5, typedNumber("150,5", '.'), "Not 1505")
        assertEquals(150.5, typedNumber("150.5", ','), "Not 1505")
        assertEquals(0.466, typedNumber("0,466", ','))
        assertEquals(466.0, typedNumber("0.466", ','), "Three digits after a lone '.' are grouping where ',' is the decimal point")
    }

    @Test fun anythingButOneNumberIsNull() {
        for (text in listOf("", "  ", "abc", "1e5", "12a", "1.2.3", "1,2,3", "1.500,25", "--1", "-", ".", ",", "inf", "nan", "0x10", "1,,500")) {
            assertNull(typedNumber(text, '.'), text)
        }
        for (text in listOf("1,500.25", "1,2,3", "1.2.3", "abc", "1..500")) assertNull(typedNumber(text, ','), text)
        assertNull(typedNumber("9".repeat(400), '.'), "Not finite")
    }

    @Test fun wholeNumbersStillRefuseFractions() {
        assertEquals(1500L, typedWhole("1,500", '.'))
        assertEquals(1500L, typedWhole("1.500", ','))
        assertEquals(3000L, typedWhole(" 3000 ", '.'))
        assertEquals(-5L, typedWhole("-5", '.'))
        assertNull(typedWhole("10.5", '.'))
        assertNull(typedWhole("10,5", ','))
        assertNull(typedWhole("10,5", '.'), "Not 105")
        assertNull(typedWhole("10.", '.'))
        assertNull(typedWhole("", '.'))
        assertNull(typedWhole("99999999999999999999", '.'))
        assertEquals(10, typedInt("10", '.'))
        assertNull(typedInt("3000000000", '.'))
    }

    @Test fun fieldsGetPlainNumbersInTheRegionsDecimalMark() {
        assertEquals("1500", plainNumber(1500.0, decimalSeparator = '.'))
        assertEquals("150.5", plainNumber(150.5, decimalSeparator = '.'))
        assertEquals("4.5", plainNumber(4.5, decimalSeparator = '.'))
        assertEquals("4,5", plainNumber(4.5, decimalSeparator = ','))
        assertEquals("1500", plainNumber(1500.0, decimalSeparator = ','))
        assertEquals("0.3", plainNumber(0.1 + 0.2, decimalSeparator = '.'))
        assertEquals("1234567.89", plainNumber(1234567.89, decimalSeparator = '.'))
        assertEquals("4.57", plainNumber(4.5678, 2, '.'))
        assertEquals("0", plainNumber(-0.0000001, decimalSeparator = '.'))
        assertEquals("-2.5", plainNumber(-2.5, decimalSeparator = '.'))
        assertEquals("", plainNumber(Double.NaN, decimalSeparator = '.'))
        // What a field is given reads back as the same number in either kind of region.
        for (separator in listOf('.', ',')) {
            for (value in listOf(1500.0, 1500.25, 0.466, 1.125, 1234567.5, -3.75)) {
                assertEquals(value, typedNumber(plainNumber(value, decimalSeparator = separator), separator), "$value with '$separator'")
            }
        }
    }

    @Test fun importDraftsShowTheRegionsNumbersAndHandTheImportPlainOnes() {
        val read = ScreenshotImport.Draft(symbol = "0050", shares = "1500", cost = "17.125", perShare = true)
        val german = read.regional(',')
        assertEquals("1500", german.shares)
        assertEquals("17,125", german.cost, "Not 17.125, which is 17,125 there")
        assertEquals(read.copy(cost = "17.125"), german.canonical(','))
        assertEquals(read, read.regional('.'))
        // What was typed, read the region's way and handed on with "." for the point.
        val typed = ScreenshotImport.Draft(shares = "1.000", cost = "150,5")
        assertEquals("1000", typed.canonical(',').shares)
        assertEquals("150.5", typed.canonical(',').cost)
        assertEquals(1000.0, typed.canonical(',').shareCount)
        assertEquals("1000", ScreenshotImport.Draft(shares = "1,000").canonical('.').shares)
        // Text that is not one plain number is left for the import to read or refuse.
        for (text in listOf("2張", "500股", "nan", "", "abc")) {
            assertEquals(text, ScreenshotImport.Draft(shares = text, cost = text).canonical(',').shares)
            assertEquals(text, ScreenshotImport.Draft(shares = text, cost = text).regional(',').cost)
        }
        assertEquals(2000.0, ScreenshotImport.Draft(shares = "2張").canonical(',').shareCount)
    }
}
