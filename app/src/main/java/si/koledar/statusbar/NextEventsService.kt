package si.koledar.statusbar

import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.IBinder

/** Servis v ospredju, ki drži trajno obvestilo (uporabnik ga ne more odmakniti). */
class NextEventsService : Service() {
    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val events = try { Notifier.query(this) } catch (e: Exception) { emptyList() }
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

    override fun onDestroy() { Notifier.serviceRunning = false; super.onDestroy() }
}
