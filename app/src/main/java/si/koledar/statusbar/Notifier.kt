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

data class Event(val title: String, val begin: Long, val end: Long, val allDay: Boolean, val place: String?, val desc: String?, val calId: Long = 0, val color: Int = Color.GRAY)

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
                CalendarContract.Instances.CALENDAR_COLOR, CalendarContract.Instances.DESCRIPTION
            ),
            null, null, "${CalendarContract.Instances.BEGIN} ASC"
        )?.use { cur ->
            while (cur.moveToNext() && out.size < max) {
                val id = cur.getLong(5)
                if (id.toString() in hidden) continue
                val e = Event(
                    cur.getString(0) ?: "(brez naslova)", cur.getLong(1), cur.getLong(2),
                    cur.getInt(3) == 1, cur.getString(4), cur.getString(7), id, Settings.calColor(c, id, cur.getInt(6))
                )
                if (e.end > now) out.add(e)
            }
        }
        return out
    }

    @Volatile var serviceRunning = false

    fun refresh(c: Context) {
        val nm = c.getSystemService(NotificationManager::class.java)
        if (!Settings.enabled(c) || !hasCalendar(c) ||
            c.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) { c.stopService(Intent(c, NextEventsService::class.java)); nm.cancel(ID); if (!Settings.enabled(c)) cancelAlarm(c); return }

        // Alarm za naslednje osveževanje nastavimo vedno, tudi če spodaj pride do napake,
        // sicer se veriga osveževanja prekine in obvestilo po nekaj urah izgine.
        scheduleAt(c, System.currentTimeMillis() + HEARTBEAT_MS)
        val events = try { query(c) } catch (e: Exception) { emptyList() }
        if (events.isEmpty()) {
            c.stopService(Intent(c, NextEventsService::class.java)); nm.cancel(ID)
            return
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
        scheduleNext(c, events)
    }

    private const val HEARTBEAT_MS = 15 * 60_000L

    /** Naslednje osveževanje: ob začetku/koncu prvega dogodka, najkasneje čez 15 min (ali opolnoči). */
    fun scheduleNext(c: Context, events: List<Event>) {
        val now = System.currentTimeMillis()
        var at = now + HEARTBEAT_MS
        events.firstOrNull()?.let {
            val t = (if (it.begin > now) it.begin else it.end) + 1000
            if (t > now && t < at) at = t
        }
        scheduleAt(c, at)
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
        val first = events[0]
        val iconLabel = java.util.Calendar.getInstance().get(java.util.Calendar.DAY_OF_MONTH).toString()
        val del = PendingIntent.getBroadcast(
            c, 2, Intent(c, RefreshReceiver::class.java).setAction("si.koledar.statusbar.REFRESH"),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        fun row(e: Event) = RemoteViews(c.packageName, R.layout.notif_event).apply {
            marker(c, e, R.id.dot, R.id.bar)
            setTextViewText(R.id.line1, titleLine(c, e))
            extraLines(c, e, R.id.line2, R.id.line3)
        }
        val agenda = Settings.style(c) == Settings.STYLE_AGENDA
        val big = RemoteViews(c.packageName, R.layout.notif_list)
        events.forEachIndexed { i, e ->
            big.addView(R.id.list, if (agenda) agendaRow(c, e, i == 0 || !sameDay(events[i - 1].begin, e.begin)) else row(e))
        }
        fun anyRow(e: Event) = if (agenda) agendaRow(c, e) else row(e)
        return Notification.Builder(c, CHANNEL)
            .setSmallIcon(textIcon(iconLabel))
            .setStyle(Notification.DecoratedCustomViewStyle())
            .setCustomContentView(anyRow(first))
            .setCustomBigContentView(big)
            .setCategory(Notification.CATEGORY_NAVIGATION)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setShowWhen(false)
            .setDeleteIntent(del)
            .setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE)
            .build()
    }

    const val NOTIFICATION_ID = ID

    /** Slog "Agenda": majhen naslov z datumom in črto, pod njim velik naslov, čas desno. */
    fun agendaRow(c: Context, e: Event, showHeader: Boolean = true) =
        RemoteViews(c.packageName, R.layout.notif_agenda_event).apply {
            val day = java.text.SimpleDateFormat("EEEE, d. MMMM", java.util.Locale.getDefault()).format(Date(e.begin))
            val rel = when {
                isToday(e.begin) -> "Danes · "
                isToday(e.begin - 24L * 3600_000) -> "Jutri · "
                else -> ""
            }
            setViewVisibility(R.id.header_row, if (showHeader) View.VISIBLE else View.GONE)
            setTextViewText(R.id.header, styled(c, (rel + day).uppercase(java.util.Locale.getDefault()), Settings.EL_DATE, false, isToday(e.begin)))
            setTextViewText(R.id.title, styled(c, e.title, Settings.EL_TITLE, isToday(e.begin), isToday(e.begin)))
            marker(c, e, R.id.dot, R.id.bar)
            setInt(R.id.divider, "setBackgroundColor", 0x40808080)
            val tf = DateFormat.getTimeInstance(DateFormat.SHORT)
            setTextViewText(R.id.time, if (e.allDay) "" else styled(c, tf.format(Date(e.begin)), Settings.EL_TIME, false, isToday(e.begin)))
            setViewVisibility(R.id.time, if (e.allDay) View.GONE else View.VISIBLE)
            extraLines(c, e, R.id.desc, R.id.place)
        }

    private fun RemoteViews.marker(c: Context, e: Event, dotId: Int, barId: Int) {
        val bar = Settings.marker(c) == Settings.MARKER_BAR
        setViewVisibility(dotId, if (bar) View.GONE else View.VISIBLE)
        setViewVisibility(barId, if (bar) View.VISIBLE else View.GONE)
        setTextColor(dotId, e.color)
        setInt(barId, "setBackgroundColor", e.color)
    }

    private fun RemoteViews.extraLines(c: Context, e: Event, descId: Int, placeId: Int) {
        val d = if (Settings.showDesc(c)) descLine(e) else ""
        val p = if (Settings.showPlace(c)) detailLine(e) else ""
        setTextViewText(descId, styled(c, d, Settings.EL_DESC)); setViewVisibility(descId, if (d.isEmpty()) View.GONE else View.VISIBLE)
        setTextViewText(placeId, styled(c, p, Settings.EL_PLACE)); setViewVisibility(placeId, if (p.isEmpty()) View.GONE else View.VISIBLE)
    }

    /** Opis v eni vrstici brez HTML oznak in odvečnih presledkov. */
    fun descLine(e: Event): String =
        (e.desc ?: "").let { android.text.Html.fromHtml(it, android.text.Html.FROM_HTML_MODE_COMPACT).toString() }
            .replace(Regex("\\s+"), " ").trim()

    private fun dateText(t: Long) = java.text.SimpleDateFormat("dd.MM.yy", java.util.Locale.getDefault()).format(Date(t))

    private fun timeText(e: Event): String {
        val tf = DateFormat.getTimeInstance(DateFormat.SHORT)
        return tf.format(Date(e.begin)) + "–" + tf.format(Date(e.end))
    }

    /** Besedilu doda slog pisave, ki ga je uporabnik nastavil za dani element. */
    fun styled(c: Context, text: CharSequence, el: Int, forceBold: Boolean = false, today: Boolean = false): CharSequence {
        val sp = android.text.SpannableString(text)
        if (sp.isEmpty()) return sp
        val f = Settings.font(c, el)
        val n = sp.length
        Settings.FAMILY_KEYS[f.family]?.let { sp.setSpan(android.text.style.TypefaceSpan(it), 0, n, 0) }
        val tc = if (today && el in listOf(Settings.EL_TITLE, Settings.EL_DATE, Settings.EL_TIME)) Settings.todayColor(c) else 0
        val color = if (tc != 0) tc else f.color
        if (color != 0) sp.setSpan(android.text.style.ForegroundColorSpan(color), 0, n, 0)
        if (f.size > 0) sp.setSpan(android.text.style.AbsoluteSizeSpan(f.size, true), 0, n, 0)
        val bold = f.bold || forceBold
        val style = when { bold && f.italic -> Typeface.BOLD_ITALIC; bold -> Typeface.BOLD; f.italic -> Typeface.ITALIC; else -> Typeface.NORMAL }
        if (style != Typeface.NORMAL) sp.setSpan(android.text.style.StyleSpan(style), 0, n, 0)
        return sp
    }

    /** Prva vrstica: "dd.mm.yy (čas) naslov"; odebeljena le, če je datum dogodka danes. */
    fun titleLine(c: Context, e: Event): CharSequence {
        val today = isToday(e.begin)
        val sb = android.text.SpannableStringBuilder()
        sb.append(styled(c, dateText(e.begin), Settings.EL_DATE, today, today))
        if (!e.allDay) sb.append(styled(c, " (${timeText(e)})", Settings.EL_TIME, today, today))
        sb.append(styled(c, "  ", Settings.EL_TITLE, today, today))
        sb.append(styled(c, e.title, Settings.EL_TITLE, today, today))
        return sb
    }

    /** Lokacija. Prazno, če je ni. */
    fun detailLine(e: Event): String = e.place?.takeIf { it.isNotBlank() } ?: ""

    /** Besedilo za predogled v nastavitvah: vsi dogodki. */
    fun body(c: Context, events: List<Event>): CharSequence {
        val sb = android.text.SpannableStringBuilder()
        events.forEachIndexed { i, e ->
            if (i > 0) sb.append("\n")
            val st = sb.length
            sb.append(if (Settings.marker(c) == Settings.MARKER_BAR) "▌" else "● ")
            sb.setSpan(android.text.style.ForegroundColorSpan(e.color), st, st + 1, 0)
            sb.append(titleLine(c, e))
            if (Settings.showDesc(c)) descLine(e).takeIf { it.isNotEmpty() }?.let { sb.append("\n   ").append(styled(c, it, Settings.EL_DESC)) }
            if (Settings.showPlace(c)) detailLine(e).takeIf { it.isNotEmpty() }?.let { sb.append("\n   ").append(styled(c, it, Settings.EL_PLACE)) }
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

    fun cancelAlarm(c: Context) {
        val pi = PendingIntent.getBroadcast(
            c, 1, Intent(c, RefreshReceiver::class.java).setAction("si.koledar.statusbar.REFRESH"),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        c.getSystemService(AlarmManager::class.java).cancel(pi)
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
