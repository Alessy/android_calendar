package si.koledar.statusbar

import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.os.IBinder

/** Servis v ospredju, ki drži trajno obvestilo (uporabnik ga ne more odmakniti). */
class NextEventsService : Service() {
    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (!Settings.enabled(this)) {
            startForeground(Notifier.NOTIFICATION_ID, Notifier.build(this, emptyList()), type())
            stopForeground(STOP_FOREGROUND_REMOVE); stopSelf()
            return START_NOT_STICKY
        }
        val events = try { Notifier.query(this) } catch (e: Exception) { emptyList() }
        Notifier.scheduleNext(this, events)
        if (events.isEmpty()) {
            // startForeground je obvezen po startForegroundService; nato se ustavimo
            startForeground(Notifier.NOTIFICATION_ID, Notifier.build(this, events), type())
            stopForeground(STOP_FOREGROUND_REMOVE); stopSelf()
            return START_NOT_STICKY
        }
        startForeground(Notifier.NOTIFICATION_ID, Notifier.build(this, events), type())
        Notifier.serviceRunning = true
        return START_STICKY
    }

    private fun type() = ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE

    private val screenReceiver = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) { Notifier.refresh(c) }
    }

    override fun onCreate() {
        super.onCreate()
        // osveži ob prižigu zaslona in odklepu (manifest teh dogodkov ne dovoli)
        registerReceiver(screenReceiver, IntentFilter(Intent.ACTION_SCREEN_ON).apply { addAction(Intent.ACTION_USER_PRESENT) })
    }

    override fun onDestroy() {
        try { unregisterReceiver(screenReceiver) } catch (e: Exception) {}; Notifier.serviceRunning = false; super.onDestroy() }
}
