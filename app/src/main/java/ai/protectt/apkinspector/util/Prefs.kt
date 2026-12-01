package ai.protectt.apkinspector.util

import android.content.Context
import android.content.SharedPreferences
import android.os.Build
import androidx.appcompat.app.AppCompatDelegate
import org.json.JSONArray
import org.json.JSONObject

data class RecentApk(
    val name: String,
    val uri: String?,
    val filePath: String?,
    val packageName: String?,
    val size: Long,
    val openedAt: Long
)

object Prefs {

    private const val FILE = "apk_inspector"
    private const val KEY_THEME = "theme_mode"
    private const val KEY_DYNAMIC = "dynamic_color"
    private const val KEY_RECENTS = "recents"
    private const val KEY_WRAP = "code_wrap"
    private const val KEY_LINE_NUMBERS = "code_line_numbers"
    private const val KEY_FONT = "code_font"
    private const val KEY_JAVA = "java_decompiler"
    private const val KEY_SYNTHETIC = "hide_synthetic"
    private const val MAX_RECENTS = 12

    const val FONT_SMALL = 0
    const val FONT_MEDIUM = 1
    const val FONT_LARGE = 2

    private fun prefs(context: Context): SharedPreferences =
        context.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    fun themeMode(context: Context): Int =
        prefs(context).getInt(KEY_THEME, AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM)

    fun setThemeMode(context: Context, mode: Int) {
        prefs(context).edit().putInt(KEY_THEME, mode).apply()
        AppCompatDelegate.setDefaultNightMode(mode)
    }

    fun dynamicColor(context: Context): Boolean =
        Build.VERSION.SDK_INT >= 31 && prefs(context).getBoolean(KEY_DYNAMIC, false)

    fun setDynamicColor(context: Context, value: Boolean) {
        prefs(context).edit().putBoolean(KEY_DYNAMIC, value).apply()
    }

    fun wrap(context: Context): Boolean = prefs(context).getBoolean(KEY_WRAP, true)

    fun setWrap(context: Context, value: Boolean) {
        prefs(context).edit().putBoolean(KEY_WRAP, value).apply()
    }

    fun lineNumbers(context: Context): Boolean =
        prefs(context).getBoolean(KEY_LINE_NUMBERS, true)

    fun setLineNumbers(context: Context, value: Boolean) {
        prefs(context).edit().putBoolean(KEY_LINE_NUMBERS, value).apply()
    }

    fun fontChoice(context: Context): Int = prefs(context).getInt(KEY_FONT, FONT_MEDIUM)

    fun setFontChoice(context: Context, value: Int) {
        prefs(context).edit().putInt(KEY_FONT, value).apply()
    }

    fun fontSizeSp(context: Context): Float = when (fontChoice(context)) {
        FONT_SMALL -> 10.5f
        FONT_LARGE -> 14f
        else -> 12f
    }

    fun javaEnabled(context: Context): Boolean = prefs(context).getBoolean(KEY_JAVA, true)

    fun setJavaEnabled(context: Context, value: Boolean) {
        prefs(context).edit().putBoolean(KEY_JAVA, value).apply()
    }

    fun hideSynthetic(context: Context): Boolean =
        prefs(context).getBoolean(KEY_SYNTHETIC, true)

    fun setHideSynthetic(context: Context, value: Boolean) {
        prefs(context).edit().putBoolean(KEY_SYNTHETIC, value).apply()
    }

    fun recents(context: Context): List<RecentApk> {
        val raw = prefs(context).getString(KEY_RECENTS, null) ?: return emptyList()
        return try {
            val array = JSONArray(raw)
            (0 until array.length()).mapNotNull { i ->
                val o = array.optJSONObject(i) ?: return@mapNotNull null
                RecentApk(
                    name = o.optString("name", "APK"),
                    uri = o.optString("uri").ifEmpty { null },
                    filePath = o.optString("path").ifEmpty { null },
                    packageName = o.optString("pkg").ifEmpty { null },
                    size = o.optLong("size", 0L),
                    openedAt = o.optLong("at", 0L)
                )
            }
        } catch (t: Throwable) {
            emptyList()
        }
    }

    fun addRecent(context: Context, item: RecentApk) {
        val current = recents(context).toMutableList()
        current.removeAll {
            (item.uri != null && it.uri == item.uri) ||
                    (item.filePath != null && it.filePath == item.filePath)
        }
        current.add(0, item)
        while (current.size > MAX_RECENTS) current.removeAt(current.size - 1)
        save(context, current)
    }

    fun clearRecents(context: Context) = save(context, emptyList())

    private fun save(context: Context, items: List<RecentApk>) {
        val array = JSONArray()
        for (it in items) {
            array.put(
                JSONObject().apply {
                    put("name", it.name)
                    put("uri", it.uri ?: "")
                    put("path", it.filePath ?: "")
                    put("pkg", it.packageName ?: "")
                    put("size", it.size)
                    put("at", it.openedAt)
                }
            )
        }
        prefs(context).edit().putString(KEY_RECENTS, array.toString()).apply()
    }
}
