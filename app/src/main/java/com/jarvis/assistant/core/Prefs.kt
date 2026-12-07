package com.jarvis.assistant.core

import android.content.Context
import android.content.SharedPreferences
import org.json.JSONArray
import org.json.JSONObject

class Prefs(context: Context) {

    private val sp: SharedPreferences =
        context.applicationContext.getSharedPreferences("jarvis_prefs", Context.MODE_PRIVATE)

    var speechEnabled: Boolean
        get() = sp.getBoolean("speech_enabled", true)
        set(value) = sp.edit().putBoolean("speech_enabled", value).apply()

    var speechRate: Float
        get() = sp.getFloat("speech_rate", 1.0f)
        set(value) = sp.edit().putFloat("speech_rate", value.coerceIn(0.6f, 1.5f)).apply()

    var alwaysOn: Boolean
        get() = sp.getBoolean("always_on", true)
        set(value) = sp.edit().putBoolean("always_on", value).apply()

    var userName: String
        get() = sp.getString("user_name", "").orEmpty()
        set(value) = sp.edit().putString("user_name", value.trim()).apply()

    var lastVolume: Int
        get() = sp.getInt("last_volume", 8)
        set(value) = sp.edit().putInt("last_volume", value).apply()

    var flixPlaying: Boolean
        get() = sp.getBoolean("flix_playing", false)
        set(value) = sp.edit().putBoolean("flix_playing", value).apply()

    var torchOn: Boolean
        get() = sp.getBoolean("torch_on", false)
        set(value) = sp.edit().putBoolean("torch_on", value).apply()

    fun addNote(text: String) {
        val array = JSONArray(sp.getString("notes", "[]"))
        array.put(JSONObject().put("text", text).put("at", System.currentTimeMillis()))
        // Keep the last 100 notes.
        val trimmed = JSONArray()
        val start = (array.length() - 100).coerceAtLeast(0)
        for (i in start until array.length()) trimmed.put(array.get(i))
        sp.edit().putString("notes", trimmed.toString()).apply()
    }

    fun notes(): List<Note> {
        val array = JSONArray(sp.getString("notes", "[]"))
        val out = ArrayList<Note>(array.length())
        for (i in 0 until array.length()) {
            val obj = array.optJSONObject(i) ?: continue
            val text = obj.optString("text", "")
            if (text.isNotBlank()) out.add(Note(text, obj.optLong("at", 0L)))
        }
        return out
    }

    fun clearNotes() {
        sp.edit().remove("notes").apply()
    }

    data class Note(val text: String, val at: Long)
}
