package com.kazuma.music.master

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/** 저장해 둔 대기열의 곡 하나(URI + 표시 이름). */
data class SavedQueueItem(val uri: String, val title: String)

/** 마지막 재생 상태 한 벌. 앱을 껐다 켜도 이어서 들을 수 있게 남겨 둔다. */
data class SavedPlaybackState(
    val queue: List<SavedQueueItem>,
    val index: Int,
    val positionMs: Long,
    val shuffleOn: Boolean,
    val repeatMode: Int,
    val playbackSpeed: Float,
    val eqEnabled: Boolean,
    val preampDb: Float,
    val eqGains: List<Float>
)

/**
 * "이어 듣기" 저장소.
 * - 대기열(곡 목록), 마지막으로 듣던 곡 위치, 재생 위치, 셔플/반복/속도, EQ 설정을
 *   SharedPreferences 에 JSON 하나로 남긴다.
 * - 앱이 다음에 열릴 때 읽어서 같은 대기열·같은 위치에서 바로 이어 들을 수 있다.
 */
object PlaybackStateStore {
    private const val PREFS_NAME = "kazuma_playback_state"
    private const val KEY_STATE = "last_state"

    fun save(context: Context, state: SavedPlaybackState) {
        val queue = JSONArray()
        state.queue.forEach { item ->
            queue.put(JSONObject().put("uri", item.uri).put("title", item.title))
        }
        val gains = JSONArray()
        state.eqGains.forEach { gains.put(it.toDouble()) }
        val json = JSONObject()
            .put("queue", queue)
            .put("index", state.index)
            .put("positionMs", state.positionMs)
            .put("shuffleOn", state.shuffleOn)
            .put("repeatMode", state.repeatMode)
            .put("playbackSpeed", state.playbackSpeed.toDouble())
            .put("eqEnabled", state.eqEnabled)
            .put("preampDb", state.preampDb.toDouble())
            .put("eqGains", gains)
        context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_STATE, json.toString())
            .apply()
    }

    fun load(context: Context): SavedPlaybackState? {
        val raw = context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getString(KEY_STATE, null) ?: return null
        return runCatching {
            val json = JSONObject(raw)
            val queueJson = json.optJSONArray("queue") ?: JSONArray()
            val queue = ArrayList<SavedQueueItem>()
            for (i in 0 until queueJson.length()) {
                val entry = queueJson.optJSONObject(i) ?: continue
                val uri = entry.optString("uri").trim()
                if (uri.isEmpty()) continue
                queue.add(SavedQueueItem(uri, entry.optString("title").ifBlank { "제목 없는 곡" }))
            }
            if (queue.isEmpty()) return null
            val gainsJson = json.optJSONArray("eqGains") ?: JSONArray()
            val gains = ArrayList<Float>()
            for (i in 0 until gainsJson.length()) gains.add(gainsJson.optDouble(i, 0.0).toFloat())
            SavedPlaybackState(
                queue = queue,
                index = json.optInt("index", 0).coerceIn(0, queue.lastIndex),
                positionMs = json.optLong("positionMs", 0L).coerceAtLeast(0L),
                shuffleOn = json.optBoolean("shuffleOn", false),
                repeatMode = json.optInt("repeatMode", 0),
                playbackSpeed = json.optDouble("playbackSpeed", 1.0).toFloat().let { if (it in 0.25f..4f) it else 1f },
                eqEnabled = json.optBoolean("eqEnabled", true),
                preampDb = json.optDouble("preampDb", 0.0).toFloat(),
                eqGains = gains
            )
        }.getOrNull()
    }

    fun clear(context: Context) {
        context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .remove(KEY_STATE)
            .apply()
    }
}
