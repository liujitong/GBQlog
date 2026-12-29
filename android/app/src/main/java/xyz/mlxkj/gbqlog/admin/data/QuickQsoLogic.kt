package xyz.mlxkj.gbqlog.admin.data

import java.util.Locale

/** 快速 QSO 的纯逻辑：波段/模式默认频率、RST、呼号规范化与本地离线查重。 */
object QuickQsoLogic {
    val BANDS = listOf("160m", "80m", "60m", "40m", "30m", "20m", "17m", "15m", "12m", "10m", "6m", "2m", "70cm")
    val MODES = listOf("SSB", "CW", "FT8", "FT4", "FM", "AM", "RTTY", "PSK31", "JS8", "MFSK", "SSTV")
    val FAVORITE_BANDS = listOf("40m", "20m", "15m", "10m", "6m", "2m", "70cm")

    fun isDigital(mode: String): Boolean {
        val m = mode.trim().uppercase(Locale.ROOT)
        return m in setOf("FT8", "FT4", "JS8", "MFSK", "PSK31", "RTTY")
    }

    fun isVoice(mode: String): Boolean {
        val m = mode.trim().uppercase(Locale.ROOT)
        return m in setOf("SSB", "FM", "AM", "SSTV")
    }

    /** 常见默认频率（MHz），仅用于快速架台时免手工输入，仍可自由修改。 */
    fun defaultFreq(band: String, mode: String): String {
        val digital = isDigital(mode)
        return when (band.trim()) {
            "160m" -> if (digital) "1.840" else "1.900"
            "80m" -> if (digital) "3.574" else "3.850"
            "60m" -> "5.357"
            "40m" -> if (digital) "7.074" else if (mode.equals("CW", true)) "7.030" else "7.100"
            "30m" -> "10.136"
            "20m" -> if (digital) "14.074" else if (mode.equals("CW", true)) "14.025" else "14.250"
            "17m" -> if (digital) "18.100" else "18.130"
            "15m" -> if (digital) "21.074" else if (mode.equals("CW", true)) "21.025" else "21.300"
            "12m" -> if (digital) "24.915" else "24.940"
            "10m" -> if (digital) "28.074" else if (mode.equals("CW", true)) "28.025" else "28.500"
            "6m" -> if (digital) "50.313" else if (mode.equals("FM", true)) "50.150" else "50.200"
            "2m" -> if (digital) "144.174" else if (mode.equals("FM", true)) "145.500" else "144.300"
            "70cm" -> if (digital) "432.174" else if (mode.equals("FM", true)) "433.500" else "432.200"
            else -> ""
        }
    }

    fun defaultRst(mode: String): String {
        val m = mode.trim().uppercase(Locale.ROOT)
        return when {
            m in setOf("FT8", "FT4", "JS8", "MFSK") -> "-10"
            isVoice(m) -> "59"
            else -> "599"
        }
    }

    /** 呼号输入规范化：去空格、转大写、过滤常见误输入字符；允许 /P、/M、/MM 等便携后缀。 */
    fun normalizeCallsign(raw: String): String =
        raw.trim().uppercase(Locale.ROOT).replace(" ", "").filter { it.isLetterOrDigit() || it == '/' }

    fun isValidCallsign(callsign: String): Boolean {
        val c = normalizeCallsign(callsign)
        if (c.length < 3 || c.length > 24) return false
        if (!c.any { it.isLetter() } || !c.any { it.isDigit() }) return false
        return c.matches(Regex("^[A-Z0-9/]+$"))
    }

    fun sameCall(a: String?, b: String?): Boolean =
        normalizeCallsign(a.orEmpty()) == normalizeCallsign(b.orEmpty()) && a?.isNotBlank() == true

    fun localDupe(
        recent: List<Qso>,
        pending: List<PendingQso>,
        callsign: String,
        band: String,
        mode: String
    ): Boolean {
        val c = normalizeCallsign(callsign)
        if (c.isBlank()) return false
        return recent.any {
            sameCall(it.callsign, c) && it.band.equals(band, true) && it.mode.equals(mode, true)
        } || pending.any {
            sameCall(it.callsign, c) && it.band.equals(band, true) && it.mode.equals(mode, true)
        }
    }

    fun localWorkedCount(recent: List<Qso>, pending: List<PendingQso>, callsign: String): Long {
        val c = normalizeCallsign(callsign)
        if (c.isBlank()) return 0
        val ids = recent.filter { sameCall(it.callsign, c) }.map { "q:${it.id}" }.toSet()
        val pendingCount = pending.count { sameCall(it.callsign, c) }
        return (ids.size + pendingCount).toLong()
    }
}