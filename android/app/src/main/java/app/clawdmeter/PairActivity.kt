package app.clawdmeter

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.TextView
import android.widget.ViewFlipper

/**
 * Setup wizard: 1 what you need, 2 install the bridge on the PC, 3 pair (QR link or typed code), 4 alerts + widget.
 * The QR printed by `clawd_bridge.py pair` is a clawdmeter://pair?topic=... link that opens this screen.
 */
class PairActivity : Activity() {
    companion object {
        /** Notification permission (Android 13+), battery exemption (so Doze does not cut the link), then start. */
        fun enableAlerts(a: Activity) {
            Store.setLive(a, true)
            if (Build.VERSION.SDK_INT >= 33) a.requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1)
            val pm = a.getSystemService(PowerManager::class.java)
            if (!pm.isIgnoringBatteryOptimizations(a.packageName)) {
                runCatching {
                    a.startActivity(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:" + a.packageName)))
                }
            }
            LiveService.sync(a)
        }
    }

    private lateinit var steps: ViewFlipper

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_pair)
        steps = findViewById(R.id.steps)
        findViewById<Button>(R.id.next1).setOnClickListener { steps.displayedChild = 1 }
        findViewById<Button>(R.id.next2).setOnClickListener { steps.displayedChild = 2 }
        findViewById<Button>(R.id.back2).setOnClickListener { steps.displayedChild = 0 }
        findViewById<Button>(R.id.back3).setOnClickListener { steps.displayedChild = 1 }
        findViewById<Button>(R.id.connect).setOnClickListener {
            check(findViewById<EditText>(R.id.code).text.toString().trim())
        }
        findViewById<Button>(R.id.alerts).setOnClickListener {
            enableAlerts(this)
            it.isEnabled = false
            (it as Button).setText(R.string.alerts_on)
        }
        findViewById<Button>(R.id.done).setOnClickListener {
            startActivity(Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP))
            finish()
        }
        handleLink(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleLink(intent)
    }

    private fun handleLink(i: Intent?) {
        val t = i?.data?.takeIf { it.scheme == "clawdmeter" }?.getQueryParameter("topic") ?: return
        steps.displayedChild = 2
        findViewById<EditText>(R.id.code).setText(t)
        check(t)
    }

    /** Validates the code, then asks ntfy for the latest reading before saving it. */
    private fun check(topic: String) {
        val msg = findViewById<TextView>(R.id.pair_msg)
        if (!Store.validTopic(topic)) {
            msg.setText(R.string.pair_invalid)
            return
        }
        msg.setText(R.string.pair_checking)
        findViewById<View>(R.id.connect).isEnabled = false
        Thread {
            val result = try {
                Store.refresh(this, topic)?.let { 1 } ?: 0
            } catch (e: Exception) {
                -1
            }
            runOnUiThread {
                findViewById<View>(R.id.connect).isEnabled = true
                if (result < 0) {
                    msg.setText(R.string.pair_offline)
                    return@runOnUiThread
                }
                Store.setTopic(this, topic)
                LiveService.sync(this, reconnect = true)
                Thread {
                    runCatching { Clawd.download(this) }
                    runCatching { Store.refresh(this) }
                    UsageWidget.updateAll(this)
                }.start()
                findViewById<TextView>(R.id.done_text).text = getString(
                    if (result == 1) R.string.done_text else R.string.done_text_empty
                )
                if (Store.live(this)) findViewById<Button>(R.id.alerts).apply { isEnabled = false; setText(R.string.alerts_on) }
                steps.displayedChild = 3
            }
        }.start()
    }
}
