package com.android.abdullah.app.surahindex.quranulkarim.data

import android.content.Context
import android.content.SharedPreferences
import android.os.Handler
import android.os.Looper
import com.android.abdullah.app.surahindex.quranulkarim.domain.AutomationLogEntry
import com.android.abdullah.app.surahindex.quranulkarim.domain.IndexerConfig
import com.android.abdullah.app.surahindex.quranulkarim.domain.OperationMode
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.CopyOnWriteArrayList

class SettingsRepository private constructor(context: Context) {

    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val mainHandler = Handler(Looper.getMainLooper())
    private val listeners = CopyOnWriteArrayList<() -> Unit>()

    @Volatile
    var currentConfig: IndexerConfig = loadConfig()
        private set

    @Volatile
    var currentLogs: List<AutomationLogEntry> = loadLogs()
        private set

    fun addListener(listener: () -> Unit) {
        listeners.addIfAbsent(listener)
    }

    fun removeListener(listener: () -> Unit) {
        listeners.remove(listener)
    }

    private fun notifyListeners() {
        mainHandler.post {
            for (listener in listeners) {
                listener.invoke()
            }
        }
    }

    @Synchronized
    fun updateConfig(transform: (IndexerConfig) -> IndexerConfig) {
        val rawNext = transform(currentConfig)
        val clampedStart = rawNext.startSurah.coerceIn(1, 114)
        val clampedEnd = rawNext.endSurah.coerceIn(clampedStart, 114)
        val next = rawNext.copy(
            startSurah = clampedStart,
            endSurah = clampedEnd,
            tapDelayMs = rawNext.tapDelayMs.coerceIn(100, 2000),
            longPressMs = rawNext.longPressMs.coerceIn(300, 2000),
            scrollWaitMs = rawNext.scrollWaitMs.coerceIn(150, 2500)
        )
        currentConfig = next
        prefs.edit()
            .putString(KEY_OPERATION_MODE, next.operationMode.name)
            .putString(KEY_DEST_SCRIPT, next.destinationScript)
            .putInt(KEY_TAP_DELAY, next.tapDelayMs)
            .putInt(KEY_LONG_PRESS, next.longPressMs)
            .putInt(KEY_SCROLL_WAIT, next.scrollWaitMs)
            .putInt(KEY_START_SURAH, next.startSurah)
            .putInt(KEY_END_SURAH, next.endSurah)
            .putBoolean(KEY_AUTO_SCROLL, next.autoScrollToFind)
            .putBoolean(KEY_AUTO_ACTION, next.autoTapActionAfterSelect)
            .putBoolean(KEY_PREFIX_INDEX, next.prefixWithIndex)
            .apply {
                if (next.sourceTreeUri != null) {
                    putString(KEY_SOURCE_URI, next.sourceTreeUri)
                } else {
                    remove(KEY_SOURCE_URI)
                }
                if (next.destinationRootUri != null) {
                    putString(KEY_DEST_ROOT_URI, next.destinationRootUri)
                } else {
                    remove(KEY_DEST_ROOT_URI)
                }
            }
            .putString(KEY_CUSTOM_ALIASES, serializeAliases(next.customAliases))
            .apply()
        notifyListeners()
    }

    @Synchronized
    fun appendLogAsync(
        mode: String,
        summary: String,
        countProcessed: Int,
        targetPath: String,
        isSuccess: Boolean
    ) {
        val timestamp = SimpleDateFormat("MMM dd, HH:mm", Locale.US).format(Date())
        val entry = AutomationLogEntry(
            id = System.currentTimeMillis(),
            timestampFormatted = timestamp,
            mode = mode,
            summary = summary,
            countProcessed = countProcessed,
            targetPath = targetPath,
            isSuccess = isSuccess
        )
        val updated = (listOf(entry) + currentLogs).take(40)
        currentLogs = updated
        prefs.edit().putString(KEY_LOGS, serializeLogs(updated)).apply()
        notifyListeners()
    }

    @Synchronized
    fun clearLogs() {
        currentLogs = emptyList()
        prefs.edit().putString(KEY_LOGS, "[]").apply()
        notifyListeners()
    }

    private fun loadConfig(): IndexerConfig {
        val modeName = prefs.getString(KEY_OPERATION_MODE, OperationMode.MOVE.name)
            ?: OperationMode.MOVE.name
        val mode = runCatching { OperationMode.valueOf(modeName) }.getOrDefault(OperationMode.MOVE)
        val aliasesJson = prefs.getString(KEY_CUSTOM_ALIASES, "{}") ?: "{}"
        val start = prefs.getInt(KEY_START_SURAH, 1).coerceIn(1, 114)
        val end = prefs.getInt(KEY_END_SURAH, 114).coerceIn(start, 114)
        return IndexerConfig(
            operationMode = mode,
            destinationScript = prefs.getString(KEY_DEST_SCRIPT, "%SDCARD%/Music") ?: "%SDCARD%/Music",
            tapDelayMs = prefs.getInt(KEY_TAP_DELAY, 320),
            longPressMs = prefs.getInt(KEY_LONG_PRESS, 650),
            scrollWaitMs = prefs.getInt(KEY_SCROLL_WAIT, 550),
            startSurah = start,
            endSurah = end,
            autoScrollToFind = prefs.getBoolean(KEY_AUTO_SCROLL, true),
            autoTapActionAfterSelect = prefs.getBoolean(KEY_AUTO_ACTION, true),
            prefixWithIndex = prefs.getBoolean(KEY_PREFIX_INDEX, true),
            sourceTreeUri = prefs.getString(KEY_SOURCE_URI, null),
            destinationRootUri = prefs.getString(KEY_DEST_ROOT_URI, null),
            customAliases = parseAliases(aliasesJson)
        )
    }

    private fun loadLogs(): List<AutomationLogEntry> {
        return parseLogs(prefs.getString(KEY_LOGS, "[]") ?: "[]")
    }

    private fun parseAliases(json: String): Map<Int, List<String>> {
        return runCatching {
            val obj = JSONObject(json)
            val result = mutableMapOf<Int, List<String>>()
            obj.keys().forEach { key ->
                val surahNum = key.toIntOrNull() ?: return@forEach
                val arr = obj.getJSONArray(key)
                val list = (0 until arr.length()).map { arr.getString(it) }
                result[surahNum] = list
            }
            result
        }.getOrDefault(emptyMap())
    }

    private fun serializeAliases(map: Map<Int, List<String>>): String {
        val obj = JSONObject()
        map.forEach { (k, v) ->
            obj.put(k.toString(), JSONArray(v))
        }
        return obj.toString()
    }

    private fun parseLogs(json: String): List<AutomationLogEntry> {
        return runCatching {
            val arr = JSONArray(json)
            (0 until arr.length()).map { i ->
                val obj = arr.getJSONObject(i)
                AutomationLogEntry(
                    id = obj.optLong("id"),
                    timestampFormatted = obj.optString("ts"),
                    mode = obj.optString("mode"),
                    summary = obj.optString("summary"),
                    countProcessed = obj.optInt("count"),
                    targetPath = obj.optString("target"),
                    isSuccess = obj.optBoolean("ok", true)
                )
            }
        }.getOrDefault(emptyList())
    }

    private fun serializeLogs(list: List<AutomationLogEntry>): String {
        val arr = JSONArray()
        list.forEach { entry ->
            arr.put(
                JSONObject().apply {
                    put("id", entry.id)
                    put("ts", entry.timestampFormatted)
                    put("mode", entry.mode)
                    put("summary", entry.summary)
                    put("count", entry.countProcessed)
                    put("target", entry.targetPath)
                    put("ok", entry.isSuccess)
                }
            )
        }
        return arr.toString()
    }

    companion object {
        private const val PREFS_NAME = "surah_indexer_prefs"
        private const val KEY_OPERATION_MODE = "operation_mode"
        private const val KEY_DEST_SCRIPT = "dest_script"
        private const val KEY_TAP_DELAY = "tap_delay_ms"
        private const val KEY_LONG_PRESS = "long_press_ms"
        private const val KEY_SCROLL_WAIT = "scroll_wait_ms"
        private const val KEY_START_SURAH = "start_surah"
        private const val KEY_END_SURAH = "end_surah"
        private const val KEY_AUTO_SCROLL = "auto_scroll"
        private const val KEY_AUTO_ACTION = "auto_action"
        private const val KEY_PREFIX_INDEX = "prefix_index"
        private const val KEY_SOURCE_URI = "source_tree_uri"
        private const val KEY_DEST_ROOT_URI = "dest_root_uri"
        private const val KEY_CUSTOM_ALIASES = "custom_aliases"
        private const val KEY_LOGS = "automation_logs"

        @Volatile
        private var instance: SettingsRepository? = null

        fun getInstance(context: Context): SettingsRepository {
            return instance ?: synchronized(this) {
                instance ?: SettingsRepository(context.applicationContext).also { instance = it }
            }
        }
    }
}
