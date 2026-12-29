package xyz.mlxkj.gbqlog.admin.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class QuickQsoLogicTest {

    @Test
    fun defaultsFollowBandAndMode() {
        assertEquals("14.074", QuickQsoLogic.defaultFreq("20m", "FT8"))
        assertEquals("14.025", QuickQsoLogic.defaultFreq("20m", "CW"))
        assertEquals("14.250", QuickQsoLogic.defaultFreq("20m", "SSB"))
        assertEquals("28.500", QuickQsoLogic.defaultFreq("10m", "SSB"))
        assertEquals("145.500", QuickQsoLogic.defaultFreq("2m", "FM"))
        assertEquals("", QuickQsoLogic.defaultFreq("11m", "SSB"))
        assertEquals("-10", QuickQsoLogic.defaultRst("FT8"))
        assertEquals("59", QuickQsoLogic.defaultRst("FM"))
        assertEquals("599", QuickQsoLogic.defaultRst("CW"))
        assertEquals("599", QuickQsoLogic.defaultRst("RTTY"))
    }

    @Test
    fun callsignNormalizationAndValidation() {
        assertEquals("BG2GBQ/P", QuickQsoLogic.normalizeCallsign(" bg2gbq /p "))
        assertEquals("JA1XYZ", QuickQsoLogic.normalizeCallsign("ja1-xyz"))
        assertTrue(QuickQsoLogic.isValidCallsign("bg2gbq"))
        assertTrue(QuickQsoLogic.isValidCallsign("JA1XYZ/7"))
        assertFalse(QuickQsoLogic.isValidCallsign("BG"))
        assertFalse(QuickQsoLogic.isValidCallsign("GBQ"))
        assertFalse(QuickQsoLogic.isValidCallsign(""))
        assertTrue(QuickQsoLogic.sameCall("bg2gbq", "BG2GBQ"))
        assertFalse(QuickQsoLogic.sameCall("", ""))
    }

    @Test
    fun localDupeChecksRecentAndPending() {
        val recent = listOf(Qso(id = 1, logbookId = 1, callsign = "JA1XYZ", band = "15m", mode = "FT8"))
        val pending = listOf(
            PendingQso(
                id = "p1",
                logbookId = 1,
                logbookTitle = "主日志",
                callsign = "DU6KRS",
                band = "15m",
                mode = "FT8",
                createdAt = 1L,
                fields = emptyMap()
            )
        )
        assertTrue(QuickQsoLogic.localDupe(recent, pending, "ja1xyz", "15m", "FT8"))
        assertTrue(QuickQsoLogic.localDupe(recent, pending, "DU6KRS", "15m", "FT8"))
        assertFalse(QuickQsoLogic.localDupe(recent, pending, "JA1XYZ", "20m", "FT8"))
        assertFalse(QuickQsoLogic.localDupe(recent, pending, "JA1XYZ", "15m", "SSB"))
        assertFalse(QuickQsoLogic.localDupe(recent, pending, "", "15m", "FT8"))
        assertEquals(1L, QuickQsoLogic.localWorkedCount(recent, pending, "ja1xyz"))
        assertEquals(1L, QuickQsoLogic.localWorkedCount(recent, pending, "DU6KRS"))
        assertEquals(0L, QuickQsoLogic.localWorkedCount(recent, pending, "BG2GBQ"))
    }

    @Test
    fun qslCardFallsBackToContactDxccFields() {
        val card = QslCard(
            id = 9,
            logbookId = 1,
            contactCallsign = "JA1XYZ",
            contactCountry = "Japan",
            contactCountryZh = "日本",
            contactFlag = "🇯🇵",
            contactSubdivision = "关东",
            contactSubdivisionEn = "Kanto"
        )
        assertEquals("JA1XYZ", card.displayCall)
        assertEquals("🇯🇵", card.displayFlag)
        assertEquals("日本", card.displayCountry)
        assertEquals("关东", card.displayRegion)
    }

    @Test
    fun precheckResultRegionLabel() {
        val cn = PrecheckResult(
            callsign = "BG2GBQ",
            country = "China",
            countryZh = "中国",
            flag = "🇨🇳",
            subdivision = "黑龙江省"
        )
        assertEquals("中国", cn.countryLabel)
        assertEquals("黑龙江省", cn.regionLabel)
        val jp = PrecheckResult(callsign = "JA1XYZ", country = "Japan", countryZh = "日本", subdivision = "关东")
        assertEquals("日本", jp.countryLabel)
        assertEquals("关东", jp.regionLabel)
        val none = PrecheckResult(callsign = "XXXXXX")
        assertEquals("", none.countryLabel)
        assertEquals("", none.regionLabel)
    }
}