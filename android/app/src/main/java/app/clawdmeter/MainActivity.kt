package app.clawdmeter

import android.app.Activity
import android.content.Intent
import android.content.SharedPreferences
import android.content.res.ColorStateList
import android.graphics.drawable.AnimatedImageDrawable
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.View
import android.widget.ImageView
import android.widget.ProgressBar
import android.widget.TextView

/** OLED dashboard: black screen, Clawd, the two meters. Refreshes every minute while open; tap to refresh now. */
class MainActivity : Activity() {
    private val ui = Handler(Looper.getMainLooper())
    private var turn = 0
    private var pose: Clawd.Pose? = null
    private var error = false
    private val onData = SharedPreferences.OnSharedPreferenceChangeListener { _, key -> if (key == "line") render() }

    private val tick = object : Runnable {
        override fun run() {
            refresh()
            ui.postDelayed(this, 60_000)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        findViewById<View>(R.id.root).setOnClickListener { refresh() }
        findViewById<View>(R.id.repair).setOnClickListener {
            startActivity(Intent(this, PairActivity::class.java))
        }
        findViewById<TextView>(R.id.alerts_toggle).setOnClickListener {
            if (Store.live(this)) {
                Store.setLive(this, false)
                LiveService.sync(this)
            } else {
                PairActivity.enableAlerts(this)
            }
            render()
        }
    }

    override fun onResume() {
        super.onResume()
        if (Store.topic(this) == null) {
            startActivity(Intent(this, PairActivity::class.java))
            finish()
            return
        }
        turn++
        pose = null
        UsageWidget.schedule(this)
        LiveService.sync(this)
        render()
        Store.watch(this, onData, true)
        ui.post(tick)
    }

    override fun onPause() {
        super.onPause()
        ui.removeCallbacks(tick)
        Store.watch(this, onData, false)
    }

    private fun refresh() {
        Thread {
            val hadClawd = Clawd.ready(this)
            runCatching { Clawd.download(this) }
            if (!hadClawd && Clawd.ready(this)) pose = null // show the animation now
            error = try {
                Store.refresh(this); false
            } catch (e: Exception) {
                true
            }
            UsageWidget.updateAll(this)
            ui.post { if (!isFinishing) render() }
        }.start()
    }

    private fun render() {
        val u = Store.last(this)
        val p = Clawd.pose(u, turn)
        if (p != pose) {
            pose = p
            val img = findViewById<ImageView>(R.id.clawd)
            try {
                val d = Clawd.animation(this, p, resources.displayMetrics.widthPixels * 3 / 4)
                img.setImageDrawable(d)
                (d as? AnimatedImageDrawable)?.start()
            } catch (e: Exception) {
                img.setImageDrawable(null) // animations not downloaded yet: the meters still work
            }
        }
        findViewById<TextView>(R.id.status).text = Clawd.status(this, u)
        findViewById<View>(R.id.frame).visibility = if (u?.alert == true) View.VISIBLE else View.INVISIBLE
        meter(R.id.session_label, R.id.session_pct, R.id.session_bar, u?.let { Clawd.sessionLine(this, it) }, u?.session)
        meter(R.id.week_label, R.id.week_pct, R.id.week_bar, u?.let { Clawd.weekLine(this, it) }, u?.week)
        findViewById<TextView>(R.id.alerts_toggle).setText(if (Store.live(this)) R.string.alerts_toggle_on else R.string.alerts_toggle_off)
        findViewById<TextView>(R.id.updated).text = when {
            error -> getString(R.string.offline)
            u == null -> getString(R.string.no_data)
            else -> Clawd.updated(this, u)
        }
    }

    private fun meter(label: Int, pct: Int, bar: Int, text: String?, value: Int?) {
        findViewById<TextView>(label).text = text ?: getString(if (label == R.id.session_label) R.string.session else R.string.week)
        findViewById<TextView>(pct).text = Clawd.percent(value ?: -1)
        findViewById<ProgressBar>(bar).apply {
            progress = (value ?: 0).coerceIn(0, 100)
            progressTintList = ColorStateList.valueOf(getColor(if ((value ?: 0) >= 90) R.color.red else R.color.orange))
        }
    }
}
