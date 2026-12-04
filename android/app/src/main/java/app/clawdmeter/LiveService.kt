package app.clawdmeter

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/**
 * Real-time link, like the ntfy app's "instant delivery": one streaming connection to both channels.
 * <topic>-alert -> "Claude needs you" notification with vibration; <topic> -> new reading, widget updated at once.
 * Android requires a visible (silent) notification while it runs.
 */
class LiveService : Service() {
    @Volatile private var running = true
    @Volatile private var conn: HttpURLConnection? = null
    private var lastId: String? = null

    override fun onBind(intent: Intent?) = null

    override fun onCreate() {
        super.onCreate()
        channels(this)
        val n = Notification.Builder(this, CH_LIVE)
            .setSmallIcon(R.drawable.ic_fg)
            .setContentTitle(getString(R.string.live_title))
            .setContentText(getString(R.string.live_text))
            .setContentIntent(openApp(this))
            .setOngoing(true)
            .build()
        if (Build.VERSION.SDK_INT >= 34) startForeground(1, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        else startForeground(1, n)
        Thread(::loop).start()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == RECONNECT) Thread { conn?.disconnect() }.start() // the loop reconnects, reading the channel again
        return START_STICKY
    }

    override fun onDestroy() {
        running = false
        Thread { conn?.disconnect() }.start() // may touch the socket: not on the main thread
        super.onDestroy()
    }

    private fun loop() {
        var wait = 5_000L
        var lastTopic: String? = null
        while (running) {
            val topic = Store.topic(this) ?: break
            if (topic != lastTopic) {
                lastId = null
                lastTopic = topic
                wait = 1_000L // after a new pairing, reconnect at once
            }
            try {
                runCatching { Store.refresh(this); UsageWidget.updateAll(this) } // catch up after a gap
                // since=<last id>: messages published while we were reconnecting are not lost
                val c = URL("https://ntfy.sh/$topic,$topic-alert/json" + (lastId?.let { "?since=$it" } ?: ""))
                    .openConnection() as HttpURLConnection
                conn = c
                c.connectTimeout = 15_000
                c.readTimeout = 120_000 // ntfy sends a keepalive every ~45 s
                c.setRequestProperty("User-Agent", "clawdmeter-android/1.0")
                val r = c.inputStream.bufferedReader()
                while (running) {
                    val line = r.readLine() ?: break
                    handle(topic, JSONObject(line))
                    wait = 5_000L
                }
            } catch (e: Exception) {
                // network gone or stream closed: retry with backoff
            }
            if (!running) break
            try { Thread.sleep(wait) } catch (e: InterruptedException) { break }
            wait = (wait * 2).coerceAtMost(300_000L)
        }
        stopSelf()
    }

    private fun handle(topic: String, j: JSONObject) {
        if (j.optString("event") != "message") return
        lastId = j.optString("id")
        val msg = j.optString("message")
        val nm = getSystemService(NotificationManager::class.java)
        if (j.optString("topic") == "$topic-alert") {
            nm.notify(
                ALERT, Notification.Builder(this, CH_ALERT)
                    .setSmallIcon(R.drawable.ic_fg)
                    .setContentTitle(getString(R.string.status_alert))
                    .setContentText(msg)
                    .setStyle(Notification.BigTextStyle().bigText(msg))
                    .setContentIntent(openApp(this))
                    .setAutoCancel(true)
                    .build()
            )
        } else {
            val u = Store.save(this, msg) ?: return
            UsageWidget.updateAll(this)
            if (!u.alert) nm.cancel(ALERT) // answered on the PC
        }
    }

    companion object {
        private const val CH_LIVE = "live"
        private const val CH_ALERT = "alert"
        private const val ALERT = 2
        private const val RECONNECT = "reconnect"

        fun channels(c: Context) {
            val nm = c.getSystemService(NotificationManager::class.java)
            nm.createNotificationChannel(
                NotificationChannel(CH_LIVE, c.getString(R.string.ch_live), NotificationManager.IMPORTANCE_MIN)
            )
            nm.createNotificationChannel(
                NotificationChannel(CH_ALERT, c.getString(R.string.ch_alert), NotificationManager.IMPORTANCE_HIGH)
                    .apply { enableVibration(true) }
            )
        }

        fun openApp(c: Context): PendingIntent = PendingIntent.getActivity(
            c, 0, Intent(c, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE
        )

        /** Starts or stops the service to match the user's choice; [reconnect] after the channel changed. */
        fun sync(c: Context, reconnect: Boolean = false) {
            val i = Intent(c, LiveService::class.java).setAction(if (reconnect) RECONNECT else null)
            if (Store.live(c) && Store.topic(c) != null) c.startForegroundService(i) else c.stopService(i)
        }
    }
}

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) {
        if (i.action == Intent.ACTION_BOOT_COMPLETED) LiveService.sync(c)
    }
}
