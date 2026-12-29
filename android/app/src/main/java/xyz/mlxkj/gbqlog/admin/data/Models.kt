package xyz.mlxkj.gbqlog.admin.data

data class UserInfo(
    val id: Long? = null,
    val username: String? = null,
    val nickname: String? = null,
    val email: String? = null,
    val role: String? = null
) {
    val displayName: String get() = nickname?.takeIf { it.isNotBlank() } ?: username.orEmpty()
    val roleLabel: String get() = when (role?.uppercase()) {
        "ADMIN", "SYSTEM_ADMIN" -> "管理员"
        "USER" -> "成员"
        else -> role?.takeIf { it.isNotBlank() } ?: "成员"
    }
}

data class TokenResponse(
    val accessToken: String? = null,
    val refreshToken: String? = null,
    val user: UserInfo? = null
)

data class Logbook(
    val id: Long = 0,
    val callsign: String? = null,
    val name: String? = null,
    val description: String? = null,
    val visibility: String? = null,
    val stationId: Long? = null,
    val stationCallsign: String? = null,
    val qsoCount: Int? = null,
    val operatorCount: Int? = null,
    val role: String? = null,
    val publicUrl: String? = null
) {
    val title: String get() = name?.takeIf { it.isNotBlank() } ?: callsign.orEmpty()
    val isPublic: Boolean get() = visibility.equals("PUBLIC", ignoreCase = true)
}

data class Station(
    val id: Long = 0,
    val name: String? = null,
    val callsign: String? = null,
    val grid: String? = null,
    val qth: String? = null,
    val country: String? = null,
    val countryZh: String? = null
) {
    val title: String get() = name?.takeIf { it.isNotBlank() } ?: callsign.orEmpty()
}

/** 快速 QSO 预校验结果：DXCC/地区 + 本日志簿内 DUPE 与历史次数。 */
data class PrecheckResult(
    val callsign: String? = null,
    val country: String? = null,
    val countryZh: String? = null,
    val countryEn: String? = null,
    val flag: String? = null,
    val flagIso2: String? = null,
    val subdivision: String? = null,
    val subdivisionEn: String? = null,
    val state: String? = null,
    val dupe: Boolean = false,
    val workedCount: Long = 0,
    val lastQso: Map<String, Any?>? = null
) {
    val countryLabel: String get() = countryZh?.takeIf { it.isNotBlank() }
        ?: countryEn?.takeIf { it.isNotBlank() }
        ?: country?.takeIf { it.isNotBlank() } ?: ""
    val regionLabel: String get() = subdivision?.takeIf { it.isNotBlank() }
        ?: state?.takeIf {
            it.isNotBlank() && !it.equals(country, true) &&
                !it.equals(countryZh, true) && !it.equals(countryEn, true)
        } ?: ""
}

data class Qso(
    val id: Long = 0,
    val logbookId: Long? = null,
    val stationId: Long? = null,
    val stationName: String? = null,
    val stationCallsign: String? = null,
    val operatorCallsign: String? = null,
    val callsign: String? = null,
    val band: String? = null,
    val freqMhz: Double? = null,
    val freqRxMhz: Double? = null,
    val mode: String? = null,
    val submode: String? = null,
    val qsoTimeUtc: String? = null,
    val rstSent: String? = null,
    val rstRecv: String? = null,
    val txPower: Double? = null,
    val rxPower: Double? = null,
    val grid: String? = null,
    val country: String? = null,
    val countryZh: String? = null,
    val countryEn: String? = null,
    val cont: String? = null,
    val dxcc: Int? = null,
    val cqz: Int? = null,
    val ituz: Int? = null,
    val state: String? = null,
    val subdivision: String? = null,
    val subdivisionEn: String? = null,
    val pfx: String? = null,
    val flag: String? = null,
    val flagIso2: String? = null,
    val qslSent: String? = null,
    val qslRcvd: String? = null,
    val qslSentVia: String? = null,
    val qslRcvdVia: String? = null,
    val qslSentDate: String? = null,
    val qslRcvdDate: String? = null,
    val lotwSent: String? = null,
    val lotwRcvd: String? = null,
    val eqslSent: String? = null,
    val eqslRcvd: String? = null,
    val remark: String? = null,
    val notes: String? = null,
    val peerAntenna: String? = null,
    val antenna: String? = null,
    val rig: String? = null,
    val deviceId: Long? = null,
    val qth: String? = null,
    val name: String? = null,
    val email: String? = null,
    val qslVia: String? = null,
    val iota: String? = null,
    val sotaRef: String? = null,
    val potaRef: String? = null,
    val wwffRef: String? = null,
    val propMode: String? = null,
    val satName: String? = null,
    val satMode: String? = null,
    val confirmedAt: String? = null,
    val confirmSource: String? = null,
    val confirmNote: String? = null,
    val cardNeed: String? = null,
    val signedAt: String? = null,
    val lat: Double? = null,
    val lon: Double? = null,
    val cnty: String? = null,
    val contestId: String? = null,
    val srx: String? = null,
    val stx: String? = null
) {
    val countryLabel: String get() = countryZh?.takeIf { it.isNotBlank() }
        ?: countryEn?.takeIf { it.isNotBlank() }
        ?: country?.takeIf { it.isNotBlank() }
        ?: "—"

    val regionLabel: String get() = subdivision?.takeIf { it.isNotBlank() }
        ?: state?.takeIf {
            it.isNotBlank() && !it.equals(country, true) &&
                !it.equals(countryZh, true) && !it.equals(countryEn, true)
        }
        ?: ""

    val isConfirmed: Boolean get() = !confirmedAt.isNullOrBlank() || qslRcvd.equals("Y", true)

    /**
     * 编辑时保留 QsoView 里所有 QsoRequest 字段，避免 Android 只改几个输入框却把
     * LoTW/eQSL/坐标/确认来源等未展示字段清空。
     */
    fun toRequestMap(): MutableMap<String, Any?> = mutableMapOf(
        "logbookId" to logbookId,
        "stationId" to stationId,
        "callsign" to callsign,
        "mode" to mode,
        "qsoTimeUtc" to qsoTimeUtc,
        "band" to band,
        "freqMhz" to freqMhz,
        "freqRxMhz" to freqRxMhz,
        "submode" to submode,
        "rstSent" to rstSent,
        "rstRecv" to rstRecv,
        "txPower" to txPower,
        "rxPower" to rxPower,
        "grid" to grid,
        "lat" to lat,
        "lon" to lon,
        "qth" to qth,
        "name" to name,
        "state" to state,
        "cnty" to cnty,
        "iota" to iota,
        "sotaRef" to sotaRef,
        "potaRef" to potaRef,
        "wwffRef" to wwffRef,
        "qslSent" to qslSent,
        "qslRcvd" to qslRcvd,
        "qslSentVia" to qslSentVia,
        "qslRcvdVia" to qslRcvdVia,
        "lotwSent" to lotwSent,
        "lotwRcvd" to lotwRcvd,
        "eqslSent" to eqslSent,
        "eqslRcvd" to eqslRcvd,
        "contestId" to contestId,
        "srx" to srx,
        "stx" to stx,
        "propMode" to propMode,
        "satName" to satName,
        "satMode" to satMode,
        "rig" to rig,
        "antenna" to antenna,
        "peerAntenna" to peerAntenna,
        "confirmSource" to confirmSource,
        "deviceId" to deviceId,
        "email" to email,
        "qslVia" to qslVia,
        "remark" to remark,
        "notes" to notes
    )
}

data class PageResult<T>(
    val records: List<T>? = null,
    val total: Long = 0,
    val page: Long = 0,
    val size: Long = 0,
    val pages: Long = 0
)

data class QslCard(
    val id: Long = 0,
    val qslNo: String? = null,
    val logbookId: Long? = null,
    val qsoId: Long? = null,
    val direction: String? = null,
    val status: String? = null,
    val contactCallsign: String? = null,
    val qslVia: String? = null,
    val mailWay: String? = null,
    val mailNo: String? = null,
    val trackingNo: String? = null,
    val sentAt: String? = null,
    val receivedAt: String? = null,
    val signedAt: String? = null,
    val signedBy: String? = null,
    val note: String? = null,
    val imageCode: String? = null,
    val imageUrl: String? = null,
    val emailTo: String? = null,
    val emailSentAt: String? = null,
    val createdAt: String? = null,
    val updatedAt: String? = null,
    val qsoIds: List<Long>? = null,
    val qsoCount: Int? = null,
    val contactCountry: String? = null,
    val contactCountryZh: String? = null,
    val contactCountryEn: String? = null,
    val contactFlag: String? = null,
    val contactFlagIso2: String? = null,
    val contactSubdivision: String? = null,
    val contactSubdivisionEn: String? = null,
    val qso: Qso? = null
) {
    val displayCall: String get() = qso?.callsign?.takeIf { it.isNotBlank() }
        ?: contactCallsign?.takeIf { it.isNotBlank() } ?: "—"
    val displayFlag: String? get() = qso?.flag?.takeIf { it.isNotBlank() } ?: contactFlag?.takeIf { it.isNotBlank() }
    val displayCountry: String? get() = qso?.countryLabel?.takeIf { it.isNotBlank() && it != "—" }
        ?: contactCountryZh?.takeIf { it.isNotBlank() }
        ?: contactCountryEn?.takeIf { it.isNotBlank() }
        ?: contactCountry?.takeIf { it.isNotBlank() }
    val displayRegion: String? get() = qso?.regionLabel?.takeIf { it.isNotBlank() }
        ?: contactSubdivision?.takeIf { it.isNotBlank() }
        ?: ""
}

data class ReceivedItem(
    val id: Long = 0,
    val cardId: Long? = null,
    val kind: String? = null,
    val callsign: String? = null,
    val contactCallsign: String? = null,
    val band: String? = null,
    val mode: String? = null,
    val qsoTimeUtc: String? = null,
    val qslRcvd: String? = null,
    val qslRcvdDate: String? = null,
    val qslRcvdVia: String? = null,
    val country: String? = null,
    val countryZh: String? = null,
    val countryEn: String? = null,
    val flag: String? = null,
    val flagIso2: String? = null,
    val subdivision: String? = null,
    val subdivisionEn: String? = null,
    val state: String? = null,
    val stationName: String? = null,
    val rstSent: String? = null,
    val rstRecv: String? = null,
    val grid: String? = null,
    val remark: String? = null,
    val note: String? = null,
    val imageUrl: String? = null,
    val qslSent: String? = null,
    val received: Boolean = false,
    val unbound: Boolean = false
) {
    val displayCall: String get() = callsign?.takeIf { it.isNotBlank() }
        ?: contactCallsign?.takeIf { it.isNotBlank() } ?: "—"

    val countryLabel: String get() = countryZh?.takeIf { it.isNotBlank() }
        ?: countryEn?.takeIf { it.isNotBlank() }
        ?: country?.takeIf { it.isNotBlank() }
        ?: ""

    val regionLabel: String get() = subdivision?.takeIf { it.isNotBlank() }
        ?: state?.takeIf {
            it.isNotBlank() && !it.equals(country, true) &&
                !it.equals(countryZh, true) && !it.equals(countryEn, true)
        }
        ?: ""
}

data class PairCount(
    val name: String? = null,
    val value: Long = 0
)

data class DashboardData(
    val logbookCount: Int = 0,
    val qsoTotal: Int = 0,
    val thisMonth: Int = 0,
    val dxccCount: Int = 0,
    val qslPending: Int = 0,
    val qslSent: Int = 0,
    val qslRcvd: Int = 0,
    val cardOutNotSigned: Int = 0,
    val cardOutSigned: Int = 0,
    val cardInReceived: Int = 0,
    val cardInWaiting: Int = 0,
    val devices: Int = 0,
    val stations: Int = 0,
    val recent: List<Qso>? = null,
    val byBand: List<PairCount>? = null,
    val byMode: List<PairCount>? = null,
    val recentCards: List<QslCard>? = null
)

fun qslStatusText(value: String?): String = when (value?.uppercase()) {
    "Y" -> "已寄出"
    "N" -> "未寄出"
    "R" -> "已请求"
    "Q" -> "已排队"
    "I" -> "无需寄出"
    null, "" -> "—"
    else -> value
}

fun qslRcvdText(value: String?): String = when (value?.uppercase()) {
    "Y" -> "已收到"
    "N" -> "未收到"
    "R" -> "已索卡"
    null, "" -> "—"
    else -> value
}

fun cardStatusText(value: String?): String = when (value?.uppercase()) {
    "PENDING" -> "待寄出"
    "QUEUED" -> "已排期"
    "SENT" -> "已寄出"
    "SIGNED" -> "已签收"
    "IGNORED" -> "无需寄出"
    "EXPECTED" -> "等待来卡"
    "REQUESTED" -> "已索卡"
    "RECEIVED" -> "已收到"
    "CANCELLED" -> "已取消"
    null, "" -> "—"
    else -> value
}

fun viaText(value: String?): String = when (value?.uppercase()) {
    "B" -> "卡片局"
    "D" -> "直邮"
    "E" -> "电子"
    "H" -> "面交"
    "M" -> "管理员"
    null, "" -> "—"
    else -> value
}