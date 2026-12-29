package xyz.mlxkj.gbqlog.admin.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TimeAndModelsTest {

    @Test
    fun parsesAndFormatsUtcTime() {
        assertEquals("2026-10-18T06:30:00", TimeUtils.formatUtc(TimeUtils.parseUtc("2026-10-18T06:30:00")!!))
        assertEquals("2026-10-18T06:30:00", TimeUtils.parseUtc("2026-10-18T06:30:00Z")?.let(TimeUtils::formatUtc))
        assertEquals("2026-10-18T06:30:00", TimeUtils.parseUtc("2026-10-18T06:30:00.123")?.let(TimeUtils::formatUtc))
    }

    @Test
    fun pickerRoundTripKeepsLocalWallTime() {
        val parts = LocalDateTimeParts(2026, 9, 18, 14, 30)
        val utc = TimeUtils.pickerToUtc(parts.year, parts.month0, parts.day, parts.hour, parts.minute)
        assertEquals("2026-10-18T", utc.substring(0, 11))
        assertEquals(parts, TimeUtils.utcToLocalParts(utc))
    }

    @Test
    fun modelsMapLabelsAndPreserveFields() {
        val qso = Qso(
            id = 7,
            logbookId = 3,
            callsign = "BG2GBQ",
            countryZh = "中国",
            qslSent = "Y",
            qslRcvd = "Y",
            lotwSent = "Y",
            confirmSource = "QSL_CARD",
            sotaRef = "BY-001"
        )
        assertEquals("中国", qso.countryLabel)
        assertTrue(qso.isConfirmed)
        val map = qso.toRequestMap()
        assertEquals("Y", map["lotwSent"])
        assertEquals("QSL_CARD", map["confirmSource"])
        assertEquals("BY-001", map["sotaRef"])
        assertEquals(3L, map["logbookId"])

        val book = Logbook(id = 1, callsign = "BG2GBQ", name = "主日志", visibility = "PUBLIC")
        assertEquals("主日志", book.title)
        assertTrue(book.isPublic)
        assertFalse(book.copy(visibility = "PRIVATE").isPublic)

        assertEquals("已签收", cardStatusText("SIGNED"))
        assertEquals("卡片局", viaText("B"))
        assertEquals("已收到", qslRcvdText("Y"))
    }
}