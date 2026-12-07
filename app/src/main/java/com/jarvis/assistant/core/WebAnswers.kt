package com.jarvis.assistant.core

import java.io.BufferedReader
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

/**
 * Free, no-key web lookups: Wikipedia summaries, dictionary definitions and weather.
 */
object WebAnswers {

    data class Answer(val text: String, val title: String? = null)

    suspend fun wikipedia(query: String): Answer? = withContext(Dispatchers.IO) {
        runCatching {
            val encoded = URLEncoder.encode(query, "UTF-8")
            val url = "https://en.wikipedia.org/w/api.php?action=query&generator=search" +
                "&gsrsearch=$encoded&gsrlimit=1&prop=extracts&exintro=1&explaintext=1" +
                "&redirects=1&format=json"
            val json = getJson(url) ?: return@runCatching null
            val pages = json.optJSONObject("query")?.optJSONObject("pages") ?: return@runCatching null
            val keys = pages.keys()
            while (keys.hasNext()) {
                val page = pages.optJSONObject(keys.next()) ?: continue
                val extract = page.optString("extract", "").trim()
                if (extract.isBlank()) continue
                val title = page.optString("title", query)
                val clean = extract.replace(Regex("\\s+"), " ").trim()
                val short = shorten(clean, maxSentences = 3, maxChars = 700)
                if (short.isNotBlank()) return@runCatching Answer(short, title)
            }
            null
        }.getOrNull()
    }

    suspend fun dictionary(word: String): Answer? = withContext(Dispatchers.IO) {
        runCatching {
            val encoded = URLEncoder.encode(word, "UTF-8")
            val json = getJsonArray("https://api.dictionaryapi.dev/api/v2/entries/en/$encoded")
                ?: return@runCatching null
            if (json.length() == 0) return@runCatching null
            val entry = json.optJSONObject(0) ?: return@runCatching null
            val meanings = entry.optJSONArray("meanings") ?: return@runCatching null
            val meaning = meanings.optJSONObject(0) ?: return@runCatching null
            val part = meaning.optString("partOfSpeech", "")
            val definitions = meaning.optJSONArray("definitions") ?: return@runCatching null
            val def = definitions.optJSONObject(0)?.optString("definition", "").orEmpty()
            if (def.isBlank()) return@runCatching null
            val text = buildString {
                append(word)
                if (part.isNotBlank()) append(" ($part)")
                append(": ")
                append(def.trim().replace(Regex("\\s+"), " "))
            }
            Answer(text)
        }.getOrNull()
    }

    suspend fun weather(city: String): Answer? = withContext(Dispatchers.IO) {
        runCatching {
            val encoded = URLEncoder.encode(city, "UTF-8")
            val json = getJson("https://wttr.in/$encoded?format=j1") ?: return@runCatching null
            val current = json.optJSONArray("current_condition")?.optJSONObject(0)
                ?: return@runCatching null
            val temp = current.optString("temp_C", "?")
            val feels = current.optString("FeelsLikeC", "?")
            val humidity = current.optString("humidity", "?")
            val wind = current.optString("windspeedKmph", "?")
            val desc = current.optJSONArray("weatherDesc")
                ?.optJSONObject(0)
                ?.optString("value", "")
                .orEmpty()
                .lowercase()
            val place = json.optJSONArray("nearest_area")
                ?.optJSONObject(0)
                ?.optJSONArray("areaName")
                ?.optJSONObject(0)
                ?.optString("value", city)
                ?: city
            val text = buildString {
                append("It's $temp°C")
                if (desc.isNotBlank()) append(" and $desc")
                append(" in $place. Feels like $feels°C, humidity $humidity%, wind $wind km/h.")
            }
            Answer(text)
        }.getOrNull()
    }

    private fun shorten(text: String, maxSentences: Int, maxChars: Int): String {
        val parts = text.split(Regex("(?<=[.!?])\\s+"))
        val out = StringBuilder()
        var count = 0
        for (part in parts) {
            if (count >= maxSentences) break
            if (out.isNotEmpty() && out.length + part.length + 1 > maxChars) break
            if (out.isNotEmpty()) out.append(' ')
            out.append(part.trim())
            count++
        }
        if (out.isEmpty()) return text.take(maxChars)
        if (out.length > maxChars) return out.substring(0, maxChars).trimEnd() + "…"
        return out.toString()
    }

    private fun getJson(url: String): JSONObject? {
        val body = get(url) ?: return null
        return runCatching { JSONObject(body) }.getOrNull()
    }

    private fun getJsonArray(url: String): JSONArray? {
        val body = get(url) ?: return null
        return runCatching { JSONArray(body) }.getOrNull()
    }

    private fun get(url: String): String? {
        var connection: HttpURLConnection? = null
        return try {
            connection = (URL(url).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 9000
                readTimeout = 9000
                instanceFollowRedirects = true
                setRequestProperty("User-Agent", "JarvisAssistant/1.0 (Android; voice assistant)")
                setRequestProperty("Accept", "application/json,text/plain,*/*")
            }
            val code = connection.responseCode
            if (code !in 200..299) return null
            val stream = connection.inputStream ?: return null
            BufferedReader(stream.bufferedReader()).use { it.readText() }
        } catch (_: Exception) {
            null
        } finally {
            connection?.disconnect()
        }
    }
}
