package xyz.mlxkj.gbqlog.admin.data

import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone

data class LocalDateTimeParts(
    val year: Int,
    val month0: Int,
    val day: Int,
    val hour: Int,
    val minute: Int
)

object TimeUtils {
    private val utcTz: TimeZone = TimeZone.getTimeZone("UTC")

    private fun utcFormat() = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss", Locale.US).apply {
        timeZone = utcTz
        isLenient = false
    }

    private fun localInputFormat() = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).apply {
        isLenient = false
    }

    /** 解析后端返回的 UTC 时间（兼容带毫秒/空格/时区后缀的写法）。 */
    fun parseUtc(raw: String?): Date? {
        if (raw.isNullOrBlank()) return null
        var text = raw.trim().replace(' ', 'T')
        val zIndex = text.indexOf('Z')
        if (zIndex > 0) text = text.substring(0, zIndex)
        val dotIndex = text.indexOf('.')
        if (dotIndex > 0) text = text.substring(0, dotIndex)
        val plusIndex = text.indexOf('+', 10)
        if (plusIndex > 0) text = text.substring(0, plusIndex)
        if (text.length > 19) text = text.substring(0, 19)
        return try {
            utcFormat().parse(text)
        } catch (e: Exception) {
            null
        }
    }

    fun formatUtc(date: Date): String = utcFormat().format(date)

    /** UTC ISO 字符串 -> 设备本地时间 `yyyy-MM-dd HH:mm`。 */
    fun formatLocal(raw: String?): String {
        val date = parseUtc(raw) ?: return "—"
        return localInputFormat().format(date)
    }

    fun formatLocal(date: Date): String = localInputFormat().format(date)

    /** UTC ISO 字符串 -> 设备本地日期 `yyyy-MM-dd`。 */
    fun formatLocalDate(raw: String?): String {
        val date = parseUtc(raw) ?: return raw?.takeIf { it.isNotBlank() } ?: "—"
        return SimpleDateFormat("yyyy-MM-dd", Locale.US).format(date)
    }

    fun utcToLocalParts(raw: String?): LocalDateTimeParts {
        val cal = Calendar.getInstance()
        val date = parseUtc(raw)
        if (date != null) cal.time = date
        return LocalDateTimeParts(
            cal.get(Calendar.YEAR),
            cal.get(Calendar.MONTH),
            cal.get(Calendar.DAY_OF_MONTH),
            cal.get(Calendar.HOUR_OF_DAY),
            cal.get(Calendar.MINUTE)
        )
    }

    /** 设备本地时区下选择的年月日时分 -> 后端需要的 UTC ISO 字符串。 */
    fun pickerToUtc(year: Int, month0: Int, day: Int, hour: Int, minute: Int): String {
        val cal = Calendar.getInstance().apply {
            set(Calendar.YEAR, year)
            set(Calendar.MONTH, month0)
            set(Calendar.DAY_OF_MONTH, day)
            set(Calendar.HOUR_OF_DAY, hour)
            set(Calendar.MINUTE, minute)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        return formatUtc(cal.time)
    }

    fun nowParts(): LocalDateTimeParts {
        val cal = Calendar.getInstance()
        return LocalDateTimeParts(
            cal.get(Calendar.YEAR), cal.get(Calendar.MONTH), cal.get(Calendar.DAY_OF_MONTH),
            cal.get(Calendar.HOUR_OF_DAY), cal.get(Calendar.MINUTE)
        )
    }
}