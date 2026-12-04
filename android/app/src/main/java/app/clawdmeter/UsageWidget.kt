package app.clawdmeter

import android.app.PendingIntent
import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.res.ColorStateList
import android.os.Build
import android.view.View
import android.widget.RemoteViews

/** Home screen / lock screen widget. Tap opens the app (which refreshes at once). */
class UsageWidget : AppWidgetProvider() {
    override fun onUpdate(c: Context, m: AppWidgetManager, ids: IntArray) {
        schedule(c)
        updateAll(c)
    }

    override fun onDisabled(c: Context) {
        c.getSystemService(JobScheduler::class.java).cancel(JOB)
    }

    companion object {
        private const val JOB = 1

        /** Android lets a background job run at most every 15 minutes: that is the widget's refresh rate. */
        fun schedule(c: Context) {
            val js = c.getSystemService(JobScheduler::class.java)
            if (js.getPendingJob(JOB) != null) return
            js.schedule(
                JobInfo.Builder(JOB, ComponentName(c, RefreshJob::class.java))
                    .setPeriodic(15 * 60 * 1000L)
                    .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                    .setPersisted(true)
                    .build()
            )
        }

        fun updateAll(c: Context) {
            val m = AppWidgetManager.getInstance(c)
            val ids = m.getAppWidgetIds(ComponentName(c, UsageWidget::class.java))
            if (ids.isEmpty()) return
            val u = Store.last(c)
            val v = RemoteViews(c.packageName, R.layout.widget)
            v.setOnClickPendingIntent(
                R.id.widget_root, PendingIntent.getActivity(
                    c, 0, Intent(c, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE
                )
            )
            try {
                v.setImageViewBitmap(R.id.w_clawd, Clawd.still(c, Clawd.pose(u), 240))
            } catch (e: Exception) {
                v.setViewVisibility(R.id.w_clawd, View.GONE)
            }
            v.setTextViewText(R.id.w_status, Clawd.status(c, u))
            v.setTextViewText(R.id.w_session_label, u?.let { Clawd.sessionLine(c, it) } ?: c.getString(R.string.session))
            v.setTextViewText(R.id.w_week_label, u?.let { Clawd.weekLine(c, it) } ?: c.getString(R.string.week))
            v.setTextViewText(R.id.w_session_pct, Clawd.percent(u?.session ?: -1))
            v.setTextViewText(R.id.w_week_pct, Clawd.percent(u?.week ?: -1))
            v.setProgressBar(R.id.w_session_bar, 100, (u?.session ?: 0).coerceIn(0, 100), false)
            v.setProgressBar(R.id.w_week_bar, 100, (u?.week ?: 0).coerceIn(0, 100), false)
            if (Build.VERSION.SDK_INT >= 31) {
                for ((bar, pct) in listOf(R.id.w_session_bar to u?.session, R.id.w_week_bar to u?.week)) {
                    val color = c.getColor(if ((pct ?: 0) >= 90) R.color.red else R.color.orange)
                    v.setColorStateList(bar, "setProgressTintList", ColorStateList.valueOf(color))
                }
            }
            v.setTextViewText(R.id.w_updated, u?.let { Clawd.updated(c, it) } ?: c.getString(R.string.no_data))
            m.updateAppWidget(ids, v)
        }
    }
}

class RefreshJob : JobService() {
    override fun onStartJob(params: JobParameters): Boolean {
        Thread {
            runCatching { Clawd.download(this) }
            val failed = runCatching { Store.refresh(this) }.isFailure
            UsageWidget.updateAll(this)
            jobFinished(params, failed)
        }.start()
        return true
    }

    override fun onStopJob(params: JobParameters) = true
}
