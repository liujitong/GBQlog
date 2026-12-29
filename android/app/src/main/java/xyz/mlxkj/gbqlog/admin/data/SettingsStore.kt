package xyz.mlxkj.gbqlog.admin.data

import android.content.Context
import android.content.SharedPreferences
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import xyz.mlxkj.gbqlog.admin.ui.AccentChoice
import xyz.mlxkj.gbqlog.admin.ui.AppThemeMode

/** 应用级外观与快速通联默认值，保存在应用私有 SharedPreferences。 */
data class AppSettings(
    val themeMode: AppThemeMode = AppThemeMode.SYSTEM,
    val accent: AccentChoice = AccentChoice.BLUE,
    val defaultPower: String = "100",
    val autoSync: Boolean = true
)

object SettingsStore {
    private const val PREFS = "gbqlog_app_settings"
    private val gson = Gson()
    private var prefs: SharedPreferences? = null

    fun init(context: Context) {
        if (prefs == null) {
            prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        }
    }

    fun load(): AppSettings {
        val sp = prefs ?: return AppSettings()
        return AppSettings(
            themeMode = AppThemeMode.fromKey(sp.getString("theme_mode", null)),
            accent = AccentChoice.fromKey(sp.getString("accent", null)),
            defaultPower = sp.getString("quick_power", null)?.takeIf { it.toDoubleOrNull()?.let { p -> p > 0 } == true }
                ?: "100",
            autoSync = sp.getBoolean("quick_auto_sync", true)
        )
    }

    fun save(settings: AppSettings) {
        prefs?.edit()
            ?.putString("theme_mode", settings.themeMode.key)
            ?.putString("accent", settings.accent.key)
            ?.putString("quick_power", settings.defaultPower)
            ?.putBoolean("quick_auto_sync", settings.autoSync)
            ?.apply()
    }

    /** Wavelog 风格：每个波段记住上次使用的频率（MHz），切换波段时自动恢复。 */
    fun bandFrequencies(): MutableMap<String, String> {
        val raw = prefs?.getString("band_freqs", null) ?: return mutableMapOf()
        return try {
            gson.fromJson<Map<String, String>>(raw, object : TypeToken<Map<String, String>>() {}.type)
                ?.toMutableMap() ?: mutableMapOf()
        } catch (e: Exception) {
            mutableMapOf()
        }
    }

    fun saveBandFrequency(band: String, freq: String) {
        if (band.isBlank() || freq.toDoubleOrNull() == null) return
        val map = bandFrequencies()
        map[band] = freq.trim()
        prefs?.edit()?.putString("band_freqs", gson.toJson(map))?.apply()
    }
}