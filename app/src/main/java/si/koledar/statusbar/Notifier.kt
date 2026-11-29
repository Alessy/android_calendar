package si.koledar.statusbar

import android.Manifest
import android.app.*
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.*
import android.graphics.drawable.Icon
import android.provider.CalendarContract
import android.view.View
import android.widget.RemoteViews
import java.text.DateFormat
import java.util.Date

data class Event(val title: String, val begin: Long, val end: Long, val allDay: Boolean, val place: String?, val calId: Long = 0, val color: Int = Color.GRAY)

object Notifier {
    private const val CHANNEL = "next_events_v2"
    private const val ID = 1

    fun hasCalendar(c: Context) =
        c.checkSelfPermission(Manifest.permission.READ_CALENDAR) == PackageManager.PERMISSION_GRANTED

    /** Dogodki, ki se še niso končali, v nastavljenem časovnem oknu. */
    fun query(c: Context): List<Event> {
        val now = System.currentTimeMillis()
        val uri = CalendarContract.Instances.CONTENT_URI.buildUpon().let {
            android.content.ContentUris.appendId(it, now)
            android.content.ContentUris.appendId(it, now + Settings.windowDays(c) * 24L * 3600 * 1000)
            it.build()
        }
        val out = ArrayList<Event>()
        val max = Settings.maxEvents(c)
        val hidden = Settings.hiddenCalendars(c)
        c.contentResolver.query(
            uri,
            arrayOf(
                CalendarContract.Instances.TITLE, CalendarContract.Instances.BEGIN,
                CalendarContract.Instances.END, CalendarContract.Instances.ALL_DAY,
                CalendarContract.Instances.EVENT_LOCATION, CalendarContract.Instances.CALENDAR_ID,
                CalendarContract.Instances.CALENDAR_COLOR
            ),
            null, null, "${CalendarContract.Instances.BEGIN} ASC"
        )?.use { cur ->
            while (cur.moveToNext() && out.size < max) {
                val id = cur.getLong(5)
                if (id.toString() in hidden) continue
                val e = Event(
                    cur.getString(0) ?: "(brez naslova)", cur.getLong(1), cur.getLong(2),
                    cur.getInt(3) == 1, cur.getString(4), id, Settings.calColor(c, id, cur.getInt(6))
                )
                if (e.end > now) out.add(e)
            }
        }
        return out
    }

    @Volatile var serviceRunning = false

    fun refresh(c: Context) {
        val nm = c.getSystemService(NotificationManager::class.java)
        if (!hasCalendar(c) ||
            c.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) { c.stopService(Intent(c, NextEventsService::class.java)); nm.cancel(ID); return }

        val events = try { query(c) } catch (e: Exception) { emptyList() }
        if (events.isEmpty()) {
            c.stopService(Intent(c, NextEventsService::class.java)); nm.cancel(ID)
            scheduleAt(c, System.currentTimeMillis() + 6 * 3600_000L); return
        }
        if (serviceRunning) {
            nm.notify(ID, build(c, events))
        } else {
            try {
                c.startForegroundService(Intent(c, NextEventsService::class.java))
            } catch (e: Exception) {
                nm.notify(ID, build(c, events)) // zagon servisa iz ozadja ni dovoljen
            }
        }
        val first = events[0]
        val next = if (first.begin > System.currentTimeMillis()) first.begin else first.end
        scheduleAt(c, next + 1000)
    }

    /** Sestavi obvestilo; kliče ga tudi servis v ospredju. */
    fun build(c: Context, events: List<Event> = try { query(c) } catch (e: Exception) { emptyList() }): Notification {
        val nm = c.getSystemService(NotificationManager::class.java)
        nm.deleteNotificationChannel("next_events")
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL, "Naslednji dogodki", NotificationManager.IMPORTANCE_DEFAULT).apply {
                setSound(null, null); enableVibration(false); enableLights(false); setShowBadge(false)
            }
        )
        val now = System.currentTimeMillis()
        val tf = DateFormat.getTimeInstance(DateFormat.SHORT)
        val first = events[0]
        val iconLabel = when (Settings.iconStyle(c)) {
            Settings.ICON_COUNT -> events.size.toString()
            Settings.ICON_DATE -> java.util.Calendar.getInstance().get(java.util.Calendar.DAY_OF_MONTH).toString()
            else -> if (first.allDay) "•" else if (first.begin <= now) "Zdaj"
                else if (isToday(first.begin)) tf.format(Date(first.begin)) else "+"
        }
        val detailed = Settings.detailed(c)
        val open = PendingIntent.getActivity(
            c, 0, Intent(c, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE
        )
        val del = PendingIntent.getBroadcast(
            c, 2, Intent(c, RefreshReceiver::class.java).setAction("si.koledar.statusbar.REFRESH"),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        fun row(e: Event) = RemoteViews(c.packageName, R.layout.notif_event).apply {
            setTextViewText(R.id.dot, "●"); setTextColor(R.id.dot, e.color)
            setTextViewText(R.id.line1, titleLine(e))
            val d = if (detailed) detailLine(e) else ""
            setTextViewText(R.id.line2, d)
            setViewVisibility(R.id.line2, if (d.isEmpty()) View.GONE else View.VISIBLE)
        }
        val agenda = Settings.style(c) == Settings.STYLE_AGENDA
        val big = RemoteViews(c.packageName, R.layout.notif_list)
        events.forEachIndexed { i, e ->
            big.addView(R.id.list, if (agenda) agendaRow(c, e, detailed, i == 0 || !sameDay(events[i - 1].begin, e.begin)) else row(e))
        }
        fun anyRow(e: Event) = if (agenda) agendaRow(c, e, detailed) else row(e)
        return Notification.Builder(c, CHANNEL)
            .setSmallIcon(textIcon(iconLabel))
            .setStyle(Notification.DecoratedCustomViewStyle())
            .setCustomContentView(anyRow(first))
            .setCustomBigContentView(big)
            .setCategory(Notification.CATEGORY_NAVIGATION)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setShowWhen(false)
            .setContentIntent(open)
            .setDeleteIntent(del)
            .setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE)
            .build()
    }

    const val NOTIFICATION_ID = ID

    /** Slog "Agenda": majhen naslov z datumom in črto, pod njim velik naslov, čas desno. */
    fun agendaRow(c: Context, e: Event, detailed: Boolean, showHeader: Boolean = true) =
        RemoteViews(c.packageName, R.layout.notif_agenda_event).apply {
            val day = java.text.SimpleDateFormat("EEEE, d. MMMM", java.util.Locale.getDefault()).format(Date(e.begin))
            val rel = when {
                isToday(e.begin) -> "Danes · "
                isToday(e.begin - 24L * 3600_000) -> "Jutri · "
                else -> ""
            }
            setViewVisibility(R.id.header_row, if (showHeader) View.VISIBLE else View.GONE)
            setTextViewText(R.id.header, (rel + day).uppercase(java.util.Locale.getDefault()))
            val title = android.text.SpannableString(e.title)
            if (isToday(e.begin)) title.setSpan(android.text.style.StyleSpan(Typeface.BOLD), 0, title.length, 0)
            setTextViewText(R.id.title, title)
            setInt(R.id.bar, "setBackgroundColor", e.color)
            setInt(R.id.divider, "setBackgroundColor", 0x40808080)
            val tf = DateFormat.getTimeInstance(DateFormat.SHORT)
            setTextViewText(R.id.time, if (e.allDay) "" else tf.format(Date(e.begin)))
            setViewVisibility(R.id.time, if (e.allDay) View.GONE else View.VISIBLE)
            val place = if (detailed) detailLine(e) else ""
            setTextViewText(R.id.place, place)
            setViewVisibility(R.id.place, if (place.isEmpty()) View.GONE else View.VISIBLE)
        }

    private fun dateText(t: Long) = java.text.SimpleDateFormat("dd.MM.yy", java.util.Locale.getDefault()).format(Date(t))

    private fun timeText(e: Event): String {
        val tf = DateFormat.getTimeInstance(DateFormat.SHORT)
        return tf.format(Date(e.begin)) + "–" + tf.format(Date(e.end))
    }

    /** Prva vrstica: "dd.mm.yy (čas) naslov"; odebeljena le, če je datum dogodka danes. */
    fun titleLine(e: Event): CharSequence {
        val time = if (e.allDay) "" else " (${timeText(e)})"
        val sp = android.text.SpannableString("${dateText(e.begin)}$time  ${e.title}")
        if (isToday(e.begin)) sp.setSpan(android.text.style.StyleSpan(Typeface.BOLD), 0, sp.length, 0)
        return sp
    }

    /** Druga vrstica: lokacija. Prazno, če je ni. */
    fun detailLine(e: Event): String = e.place?.takeIf { it.isNotBlank() } ?: ""

    /** Besedilo za predogled v nastavitvah: vsi dogodki. */
    fun body(events: List<Event>, detailed: Boolean): CharSequence {
        val sb = android.text.SpannableStringBuilder()
        events.forEachIndexed { i, e ->
            if (i > 0) sb.append("\n")
            val st = sb.length
            sb.append("● ")
            sb.setSpan(android.text.style.ForegroundColorSpan(e.color), st, st + 1, 0)
            sb.append(titleLine(e))
            if (detailed) detailLine(e).takeIf { it.isNotEmpty() }?.let { sb.append("\n   ").append(it) }
        }
        return sb
    }

    fun sameDay(a: Long, b: Long): Boolean {
        val x = java.util.Calendar.getInstance().apply { timeInMillis = a }
        val y = java.util.Calendar.getInstance().apply { timeInMillis = b }
        return x.get(java.util.Calendar.YEAR) == y.get(java.util.Calendar.YEAR) &&
            x.get(java.util.Calendar.DAY_OF_YEAR) == y.get(java.util.Calendar.DAY_OF_YEAR)
    }

    fun isToday(t: Long): Boolean {
        val a = java.util.Calendar.getInstance(); val b = java.util.Calendar.getInstance().apply { timeInMillis = t }
        return a.get(java.util.Calendar.YEAR) == b.get(java.util.Calendar.YEAR) &&
            a.get(java.util.Calendar.DAY_OF_YEAR) == b.get(java.util.Calendar.DAY_OF_YEAR)
    }

    private fun scheduleAt(c: Context, at: Long) {
        val am = c.getSystemService(AlarmManager::class.java)
        val pi = PendingIntent.getBroadcast(
            c, 1, Intent(c, RefreshReceiver::class.java).setAction("si.koledar.statusbar.REFRESH"),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        am.setAndAllowWhileIdle(AlarmManager.RTC, at, pi)
    }

    /** Ikona v obliki koledarja; besedilo je izrezano iz polnega ozadja (statusna vrstica uporablja samo alfa kanal). */
    private fun textIcon(text: String): Icon {
        val size = 128
        val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val cv = Canvas(bmp)
        val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }
        cv.drawRoundRect(RectF(2f, 16f, size - 2f, size - 2f), 18f, 18f, fill)
        cv.drawRoundRect(RectF(30f, 0f, 44f, 30f), 7f, 7f, fill)
        cv.drawRoundRect(RectF(size - 44f, 0f, size - 30f, 30f), 7f, 7f, fill)
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            xfermode = PorterDuffXfermode(PorterDuff.Mode.CLEAR)
            typeface = Typeface.DEFAULT_BOLD; textAlign = Paint.Align.CENTER
            textSize = 84f
            val w = measureText(text)
            val maxW = size - 16f
            if (w > maxW) textSize = 84f * maxW / w
        }
        val cy = 16f + (size - 18f - 16f) / 2f
        cv.drawText(text, size / 2f, cy - (p.ascent() + p.descent()) / 2f, p)
        return Icon.createWithBitmap(bmp)
    }
}
