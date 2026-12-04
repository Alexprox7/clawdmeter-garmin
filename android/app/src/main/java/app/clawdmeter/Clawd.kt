package app.clawdmeter

import android.content.Context
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.graphics.drawable.Drawable
import android.text.format.DateFormat
import java.io.File
import java.net.URL
import java.security.MessageDigest
import java.util.Date

/**
 * Clawd's poses and the text shared by the app and the widget.
 * Clawd is Anthropic's art, not ours to redistribute: the APK does not contain it. On first use the GIFs are
 * downloaded from the Clawdmeter repository at a pinned commit and checked against known hashes.
 */
object Clawd {
    enum class Pose(val file: String, val sha256: String) {
        IDLE("Clawd-Waving.gif", "16b6d33c9bb06248206c61671c010bb73bf9880981b74d0ca2cfec16f56a7f22"),
        ALERT("Clawd-Jumping.gif", "06378e8f4a53bbce7fced82599d91e3cafdbc15ca999c886a2aacc50b1621b1b"),
        SEARCH("Clawd-Magnifier.gif", "8470d42d30001a1a214579d270c458b9952592b2583bce473143a2aef20f2c44"),
        CRAB("Clawd-CrabWalking.gif", "a30f029d3df75d72bb11c13e84b6ae51ecbbdeb4ab70a0274eb169fa5909a95f"),
    }

    private const val URL_BASE =
        "https://raw.githubusercontent.com/HermannBjorgvin/Clawdmeter/c18bcc3f3cfeb5081c2759d6261d79e5bbc34ffa/research/clawd-official/"

    private fun file(c: Context, p: Pose) = File(c.filesDir, "clawd/" + p.file)

    fun ready(c: Context) = Pose.entries.all { file(c, it).exists() }

    /** Blocking (~0.9 MB once): never on the main thread. A file that does not match its hash is not kept. */
    fun download(c: Context) {
        for (p in Pose.entries) {
            val f = file(c, p)
            if (f.exists()) continue
            val data = URL(URL_BASE + p.file).openStream().use { it.readBytes() }
            val sha = MessageDigest.getInstance("SHA-256").digest(data).joinToString("") { "%02x".format(it) }
            check(sha == p.sha256) { "${p.file}: unexpected content" }
            f.parentFile?.mkdirs()
            val tmp = File(f.path + ".tmp")
            tmp.writeBytes(data)
            tmp.renameTo(f)
        }
    }

    fun now() = System.currentTimeMillis() / 1000

    /** [turn] changes on every visit, so Clawd does a different task each time (like the watch face). */
    fun pose(u: Usage?, turn: Int = 0): Pose = when {
        u == null -> Pose.IDLE
        u.alert -> Pose.ALERT
        u.working(now()) -> if (turn % 2 == 0) Pose.SEARCH else Pose.CRAB
        else -> Pose.IDLE
    }

    private fun source(c: Context, p: Pose) = ImageDecoder.createSource(file(c, p))

    /** The GIFs are ~2750 px wide: decode them at the size shown. */
    fun animation(c: Context, p: Pose, width: Int): Drawable =
        ImageDecoder.decodeDrawable(source(c, p)) { d, info, _ ->
            d.setTargetSize(width, width * info.size.height / info.size.width)
        }

    /** First frame, software bitmap (a widget cannot carry hardware bitmaps). */
    fun still(c: Context, p: Pose, width: Int): Bitmap =
        ImageDecoder.decodeBitmap(source(c, p)) { d, info, _ ->
            d.setTargetSize(width, width * info.size.height / info.size.width)
            d.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
        }

    fun status(c: Context, u: Usage?): String = c.getString(
        when {
            u == null -> R.string.status_waiting
            u.alert -> R.string.status_alert
            u.working(now()) -> R.string.status_working
            else -> R.string.status_idle
        }
    )

    fun countdown(s: Long): String {
        val m = s.coerceAtLeast(0) / 60
        return if (m >= 60) "%dh%02d".format(m / 60, m % 60) else "${m}m"
    }

    fun percent(p: Int) = if (p < 0) "--" else "$p%"

    fun sessionLine(c: Context, u: Usage): String =
        if (u.sessionReset > now()) c.getString(R.string.session_resets, countdown(u.sessionReset - now()))
        else c.getString(R.string.session)

    fun weekLine(c: Context, u: Usage): String =
        if (u.weekReset > now()) c.getString(R.string.week_resets, DateFormat.format("EEE HH:mm", Date(u.weekReset * 1000)))
        else c.getString(R.string.week)

    fun updated(c: Context, u: Usage): String =
        if (u.session < 0 && u.week < 0) c.getString(R.string.no_usage) // the PC cannot read the usage
        else c.getString(R.string.updated_ago, countdown(now() - u.at))
}
