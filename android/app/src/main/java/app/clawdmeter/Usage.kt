package app.clawdmeter

import android.content.Context
import android.content.SharedPreferences
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/** One reading published by the PC bridge: "v1,<5h %>,<5h reset>,<week %>,<week reset>,<busy>,<alert>,<published>". */
data class Usage(
    val session: Int, val sessionReset: Long, val week: Int, val weekReset: Long,
    val busy: Boolean, val alert: Boolean, val at: Long,
) {
    /** Busy without news for 30 min = the session died without a Stop hook (same rule as the watch face). */
    fun working(now: Long) = busy && now - at < 30 * 60

    companion object {
        fun parse(text: String?): Usage? {
            val line = text?.trim()?.lineSequence()?.firstOrNull() ?: return null
            if (!line.startsWith("v1,")) return null
            val n = line.substring(3).split(",").map { it.trim().toLongOrNull() ?: return null }
            if (n.size != 7) return null
            return Usage(n[0].toInt(), n[1], n[2].toInt(), n[3], n[4] == 1L, n[5] == 1L, n[6])
        }
    }
}

/** Pairing (the ntfy channel) and the last reading. */
object Store {
    private val TOPIC = Regex("^[A-Za-z0-9_-]{1,64}$")
    private fun prefs(c: Context) = c.getSharedPreferences("clawdmeter", Context.MODE_PRIVATE)

    fun validTopic(t: String?) = t != null && TOPIC.matches(t)
    fun topic(c: Context): String? = prefs(c).getString("topic", null)
    fun setTopic(c: Context, t: String?) = prefs(c).edit().putString("topic", t).remove("line").apply()
    fun last(c: Context): Usage? = Usage.parse(prefs(c).getString("line", null))
    fun live(c: Context) = prefs(c).getBoolean("live", false)

    /** Called on the main thread whenever a new reading is saved (also by LiveService, same process). */
    fun watch(c: Context, l: SharedPreferences.OnSharedPreferenceChangeListener, on: Boolean) = prefs(c).run {
        if (on) registerOnSharedPreferenceChangeListener(l) else unregisterOnSharedPreferenceChangeListener(l)
    }
    fun setLive(c: Context, on: Boolean) = prefs(c).edit().putBoolean("live", on).apply()

    /** Keeps a bridge line if it is valid; returns it parsed. */
    fun save(c: Context, line: String): Usage? =
        Usage.parse(line)?.also { prefs(c).edit().putString("line", line.trim()).apply() }

    /** Blocking network call: never on the main thread. Returns the latest reading, or null if the channel is empty. */
    @Throws(IOException::class)
    fun refresh(c: Context, topic: String? = topic(c)): Usage? {
        require(validTopic(topic)) { "invalid channel" }
        val conn = URL("https://ntfy.sh/$topic/raw?poll=1&since=latest").openConnection() as HttpURLConnection
        try {
            conn.connectTimeout = 10_000
            conn.readTimeout = 10_000
            conn.setRequestProperty("User-Agent", "clawdmeter-android/1.0")
            if (conn.responseCode != 200) throw IOException("HTTP ${conn.responseCode}")
            val body = conn.inputStream.bufferedReader().use { it.readText() }
            // ntfy keeps messages ~12 h: an empty answer keeps the last reading, whose age is shown
            return if (topic == topic(c)) save(c, body) else Usage.parse(body)
        } finally {
            conn.disconnect()
        }
    }
}
