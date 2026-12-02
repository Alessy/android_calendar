package si.koledar.statusbar

import android.Manifest
import android.app.Activity
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.provider.Settings as AndroidSettings
import android.content.Intent
import android.net.Uri
import android.view.Gravity
import android.view.View
import android.widget.*

class MainActivity : Activity() {
    private lateinit var col: LinearLayout
    private lateinit var preview: TextView
    private lateinit var agendaPreview: LinearLayout
    private lateinit var permCard: LinearLayout
    private lateinit var calList: LinearLayout

    private val palette = listOf("#D50000", "#E67C73", "#F4511E", "#F6BF26", "#33B679", "#0B8043",
        "#039BE5", "#3F51B5", "#7986CB", "#8E24AA", "#616161", "#795548",
        "#000000", "#9E9E9E", "#FFFFFF", "#00ACC1").map { Color.parseColor(it) }

    private fun dot(color: Int, size: Int) = View(this).apply {
        background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(color); setStroke(dp(1), Color.parseColor("#BDC1C6")) }
        layoutParams = LinearLayout.LayoutParams(dp(size), dp(size))
    }

    /** Izbira barve; onPick(null) pomeni "privzeta". */
    private fun pickColorDialog(title: String, onPick: (Int?) -> Unit) {
        val grid = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(16), dp(12), dp(16), 0) }
        var dlg: android.app.AlertDialog? = null
        palette.chunked(4).forEach { rowColors ->
            val r = LinearLayout(this)
            rowColors.forEach { col ->
                r.addView(dot(col, 44).apply {
                    (layoutParams as LinearLayout.LayoutParams).setMargins(dp(8), dp(8), dp(8), dp(8))
                    setOnClickListener { dlg?.dismiss(); onPick(col) }
                })
            }
            grid.addView(r)
        }
        dlg = android.app.AlertDialog.Builder(this).setTitle(title).setView(grid)
            .setNeutralButton("Privzeta") { _, _ -> onPick(null) }
            .setNegativeButton("Prekliči", null).show()
    }

    /** Vrstica "Barva: [krog]" za izbiro barve besedila; 0 = privzeta. */
    private fun colorRow(label: String, current: Int, onChange: (Int) -> Unit): View {
        val swatch = dot(if (current == 0) Color.TRANSPARENT else current, 28)
        val name = TextView(this).apply {
            text = label + if (current == 0) " (privzeta)" else ""; textSize = 14f
            setTextColor(Color.parseColor("#202124"))
        }
        return LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL; setPadding(0, dp(6), 0, dp(6))
            addView(name, LinearLayout.LayoutParams(0, -2, 1f)); addView(swatch)
            setOnClickListener { pickColorDialog(label) { onChange(it ?: 0) } }
        }
    }

    private fun pickColor(id: Long, default: Int) =
        pickColorDialog("Barva koledarja") { Settings.setCalColor(this, id, it); loadCalendars(); update() }

    private fun loadCalendars() {
        calList.removeAllViews()
        if (!Notifier.hasCalendar(this)) return
        val hidden = Settings.hiddenCalendars(this)
        try {
            contentResolver.query(
                android.provider.CalendarContract.Calendars.CONTENT_URI,
                arrayOf(android.provider.CalendarContract.Calendars._ID,
                    android.provider.CalendarContract.Calendars.CALENDAR_DISPLAY_NAME,
                    android.provider.CalendarContract.Calendars.ACCOUNT_NAME,
                    android.provider.CalendarContract.Calendars.CALENDAR_COLOR),
                null, null, android.provider.CalendarContract.Calendars.ACCOUNT_NAME
            )?.use { cur ->
                while (cur.moveToNext()) {
                    val id = cur.getLong(0); val def = cur.getInt(3)
                    val row = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL; setPadding(0, dp(4), 0, dp(4)) }
                    row.addView(CheckBox(this).apply {
                        text = (cur.getString(1) ?: "?") + "\n" + (cur.getString(2) ?: "")
                        textSize = 14f; isChecked = id.toString() !in hidden
                        setOnCheckedChangeListener { _, v -> Settings.setCalendarVisible(this@MainActivity, id, v); update() }
                    }, LinearLayout.LayoutParams(0, -2, 1f))
                    row.addView(dot(Settings.calColor(this, id, def), 28).apply { setOnClickListener { pickColor(id, def) } })
                    calList.addView(row)
                }
            }
        } catch (e: Exception) {}
    }

    private val accent = Color.parseColor("#1A73E8")
    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    private fun bg(color: Int, radius: Int, stroke: Int? = null) = GradientDrawable().apply {
        setColor(color); cornerRadius = dp(radius).toFloat()
        if (stroke != null) setStroke(dp(1), stroke)
    }

    private fun card(title: String, hint: String? = null): LinearLayout {
        val c = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = bg(Color.WHITE, 16, Color.parseColor("#E0E0E0"))
            setPadding(dp(16), dp(14), dp(16), dp(16))
            layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(12) }
        }
        c.addView(TextView(this).apply {
            text = title; textSize = 16f; setTypeface(null, Typeface.BOLD); setTextColor(Color.parseColor("#202124"))
        })
        if (hint != null) c.addView(TextView(this).apply {
            text = hint; textSize = 13f; setTextColor(Color.parseColor("#5F6368")); setPadding(0, dp(2), 0, dp(8))
        })
        col.addView(c)
        return c
    }

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(16), dp(16), dp(16), dp(24)) }
        col.addView(TextView(this).apply {
            text = "Koledar v statusni vrstici"; textSize = 22f; setTypeface(null, Typeface.BOLD)
            setTextColor(Color.parseColor("#202124"))
        })

        // dovoljenja
        permCard = card("Potrebno dovoljenje", "Brez dovoljenj aplikacija ne more prikazati dogodkov.")
        permCard.addView(Button(this).apply {
            text = "Odobri dovoljenja"
            setOnClickListener { askPermissions() }
        })

        // glavno stikalo
        val ec = card("Prikaz v statusni vrstici", "Zaženi ali ustavi prikaz koledarja v obvestilu.")
        ec.addView(Switch(this).apply {
            text = "Prikaži koledar"; textSize = 16f
            isChecked = Settings.enabled(this@MainActivity)
            setOnCheckedChangeListener { _, v ->
                Settings.setEnabled(this@MainActivity, v)
                if (v) update() else {
                    stopService(Intent(this@MainActivity, NextEventsService::class.java))
                    getSystemService(android.app.NotificationManager::class.java).cancel(Notifier.NOTIFICATION_ID)
                    Notifier.cancelAlarm(this@MainActivity)
                }
            }
        })

        // predogled
        val pv = card("Predogled obvestila", "Tako bodo videti dogodki v obvestilu.")
        preview = TextView(this).apply {
            textSize = 14f; setTextColor(Color.parseColor("#202124")); setLineSpacing(0f, 1.15f)
            background = bg(Color.parseColor("#F1F3F4"), 12); setPadding(dp(12), dp(10), dp(12), dp(10))
        }
        pv.addView(preview)
        agendaPreview = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = bg(Color.parseColor("#F1F3F4"), 12); setPadding(0, dp(4), dp(12), dp(4))
        }
        pv.addView(agendaPreview)

        // slog obvestila
        val sc = card("Slog obvestila", "Kako naj izgleda seznam dogodkov.")
        val sg = RadioGroup(this)
        Settings.STYLES.forEachIndexed { i, name ->
            sg.addView(RadioButton(this).apply {
                id = 200 + i; text = name + "\n" + Settings.STYLE_HINTS[i]; textSize = 15f
                setPadding(dp(4), dp(6), 0, dp(6))
            })
        }
        sg.check(200 + Settings.style(this))
        sg.setOnCheckedChangeListener { _, id -> Settings.setStyle(this, id - 200); update() }
        sc.addView(sg)

        // število dogodkov
        val cc = card("Število dogodkov", "Koliko dogodkov naj prikaže obvestilo.")
        val countLabel = TextView(this).apply { textSize = 15f; setTextColor(accent); setTypeface(null, Typeface.BOLD) }
        fun setCount(n: Int) { countLabel.text = n.toString() }
        val seek = SeekBar(this).apply { max = 9; progress = Settings.maxEvents(this@MainActivity) - 1 }
        setCount(seek.progress + 1)
        seek.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(s: SeekBar?, p: Int, user: Boolean) = setCount(p + 1)
            override fun onStartTrackingTouch(s: SeekBar?) {}
            override fun onStopTrackingTouch(s: SeekBar?) {
                Settings.setMaxEvents(this@MainActivity, seek.progress + 1); update()
            }
        })
        cc.addView(LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            addView(seek, LinearLayout.LayoutParams(0, -2, 1f))
            addView(countLabel, LinearLayout.LayoutParams(dp(32), -2))
        })

        // časovno okno
        val wc = card("Časovno okno", "Za koliko dni vnaprej iskati dogodke.")
        val dayLabel = TextView(this).apply { textSize = 15f; setTextColor(accent); setTypeface(null, Typeface.BOLD); gravity = Gravity.END }
        fun setDays(n: Int) { dayLabel.text = if (n == 1) "1 dan" else "$n dni" }
        val dseek = SeekBar(this).apply { max = 29; progress = Settings.windowDays(this@MainActivity) - 1 }
        setDays(dseek.progress + 1)
        dseek.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(s: SeekBar?, p: Int, user: Boolean) = setDays(p + 1)
            override fun onStartTrackingTouch(s: SeekBar?) {}
            override fun onStopTrackingTouch(s: SeekBar?) {
                Settings.setWindowDays(this@MainActivity, dseek.progress + 1); update()
            }
        })
        wc.addView(LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            addView(dseek, LinearLayout.LayoutParams(0, -2, 1f))
            addView(dayLabel, LinearLayout.LayoutParams(dp(64), -2))
        })

        // koledarji
        val cal = card("Koledarji", "Izberi, kateri koledarji so prikazani, in tapni barvni krog za spremembo barve.")
        calList = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        cal.addView(calList)

        // označevalec
        val mc = card("Oznaka koledarja", "Kako se pokaže barva koledarja pred dogodkom.")
        val mg = RadioGroup(this)
        listOf("Barvna pika", "Barvna črta").forEachIndexed { i, name ->
            mg.addView(RadioButton(this).apply { id = 300 + i; text = name; textSize = 15f; setPadding(dp(4), dp(6), 0, dp(6)) })
        }
        mg.check(300 + Settings.marker(this))
        mg.setOnCheckedChangeListener { _, id -> Settings.setMarker(this, id - 300); update() }
        mc.addView(mg)

        // podrobnosti
        val dc = card("Podrobnosti", "Dodatne vrstice pod naslovom dogodka.")
        dc.addView(Switch(this).apply {
            text = "Opis v drugi vrstici"; textSize = 15f
            isChecked = Settings.showDesc(this@MainActivity)
            setOnCheckedChangeListener { _, v -> Settings.setShowDesc(this@MainActivity, v); update() }
        })
        dc.addView(Switch(this).apply {
            text = "Lokacija v tretji vrstici"; textSize = 15f; setPadding(0, dp(8), 0, 0)
            isChecked = Settings.showPlace(this@MainActivity)
            setOnCheckedChangeListener { _, v -> Settings.setShowPlace(this@MainActivity, v); update() }
        })
        dc.addView(TextView(this).apply {
            text = "Čas dogodka je v klasičnem slogu v oklepaju, v Agendi desno. Današnji dogodki so vedno odebeljeni."
            textSize = 13f; setTextColor(Color.parseColor("#5F6368")); setPadding(0, dp(6), 0, 0)
        })

        // današnji dogodek
        val tc = card("Današnji dogodki", "Barva naslova, datuma in časa dogodkov, ki so danes. Današnji dogodki so vedno odebeljeni.")
        val todayBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        fun buildToday() {
            todayBox.removeAllViews()
            todayBox.addView(colorRow("Barva današnjih dogodkov", Settings.todayColor(this)) { Settings.setTodayColor(this, it); buildToday(); update() })
        }
        buildToday(); tc.addView(todayBox)

        // pisava po elementih
        val fc = card("Pisava", "Za vsak element izberi vrsto pisave, velikost, poudarek in barvo. Velikost »Privzeta« obdrži vgrajeno velikost sloga.")
        val fontBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        fun buildFonts() {
            fontBox.removeAllViews()
            Settings.FONT_ELEMENTS.forEachIndexed { el, name ->
                var f = Settings.font(this, el)
                fun save(n: Settings.Font) { f = n; Settings.setFont(this, el, n); update() }
                fontBox.addView(TextView(this).apply {
                    text = name; textSize = 14f; setTypeface(null, Typeface.BOLD)
                    setTextColor(Color.parseColor("#202124")); setPadding(0, dp(14), 0, dp(2))
                })
                fontBox.addView(Spinner(this).apply {
                    adapter = ArrayAdapter(this@MainActivity, android.R.layout.simple_spinner_dropdown_item, Settings.FAMILY_NAMES)
                    setSelection(f.family)
                    onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
                        override fun onItemSelected(p: AdapterView<*>?, v: View?, pos: Int, id: Long) { if (pos != f.family) save(f.copy(family = pos)) }
                        override fun onNothingSelected(p: AdapterView<*>?) {}
                    }
                })
                val sizeLabel = TextView(this).apply { textSize = 14f; setTextColor(accent); gravity = Gravity.END }
                fun setSize(n: Int) { sizeLabel.text = if (n == 0) "Privzeta" else "$n sp" }
                // 0 = privzeta, sicer 7 + napredek (8..24 sp)
                val sb = SeekBar(this).apply { max = 17; progress = if (f.size == 0) 0 else (f.size - 7).coerceIn(1, 17) }
                setSize(f.size)
                sb.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                    override fun onProgressChanged(s: SeekBar?, p: Int, user: Boolean) = setSize(if (p == 0) 0 else p + 7)
                    override fun onStartTrackingTouch(s: SeekBar?) {}
                    override fun onStopTrackingTouch(s: SeekBar?) { save(f.copy(size = if (sb.progress == 0) 0 else sb.progress + 7)) }
                })
                fontBox.addView(LinearLayout(this).apply {
                    gravity = Gravity.CENTER_VERTICAL
                    addView(sb, LinearLayout.LayoutParams(0, -2, 1f))
                    addView(sizeLabel, LinearLayout.LayoutParams(dp(72), -2))
                })
                fontBox.addView(LinearLayout(this).apply {
                    addView(CheckBox(this@MainActivity).apply {
                        text = "Odebeljeno"; isChecked = f.bold
                        setOnCheckedChangeListener { _, v -> save(f.copy(bold = v)) }
                    }, LinearLayout.LayoutParams(0, -2, 1f))
                    addView(CheckBox(this@MainActivity).apply {
                        text = "Ležeče"; isChecked = f.italic
                        setOnCheckedChangeListener { _, v -> save(f.copy(italic = v)) }
                    }, LinearLayout.LayoutParams(0, -2, 1f))
                })
                fontBox.addView(colorRow("Barva", f.color) { c -> save(f.copy(color = c)); buildFonts() })
            }
        }
        buildFonts()
        fc.addView(fontBox)
        fc.addView(Button(this).apply {
            text = "Ponastavi pisavo in barve"
            setOnClickListener { Settings.resetFonts(this@MainActivity); buildFonts(); update() }
        })

        setContentView(ScrollView(this).apply {
            setBackgroundColor(Color.parseColor("#F8F9FA")); addView(col)
            clipToPadding = false
            setOnApplyWindowInsetsListener { v, ins ->
                val bars = ins.getInsets(android.view.WindowInsets.Type.systemBars())
                v.setPadding(0, bars.top, 0, bars.bottom); ins
            }
        })

        val need = missing()
        if (need.isNotEmpty()) requestPermissions(need.toTypedArray(), 1) else update()
        loadCalendars(); refreshUi()
    }

    private fun missing() = listOf(Manifest.permission.READ_CALENDAR, Manifest.permission.POST_NOTIFICATIONS)
        .filter { checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED }

    private fun askPermissions() {
        val need = missing()
        if (need.any { shouldShowRequestPermissionRationale(it) }.not() && need.isNotEmpty() && askedBefore) {
            // trajno zavrnjeno: odpri sistemske nastavitve aplikacije
            startActivity(Intent(AndroidSettings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName")))
        } else requestPermissions(need.toTypedArray(), 1)
    }
    private var askedBefore = false

    override fun onResume() { super.onResume(); if (Notifier.hasCalendar(this)) { update(); loadCalendars() }; refreshUi() }

    override fun onRequestPermissionsResult(r: Int, p: Array<out String>, g: IntArray) {
        askedBefore = true; update(); loadCalendars(); refreshUi()
    }

    private fun refreshUi() { permCard.visibility = if (missing().isEmpty()) View.GONE else View.VISIBLE }

    private fun update() {
        Notifier.refresh(this)
        agendaPreview.removeAllViews()
        var msg: String? = null
        var ev = emptyList<Event>()
        if (!Notifier.hasCalendar(this)) msg = "Za predogled je potrebno dovoljenje za koledar."
        else {
            ev = try { Notifier.query(this) } catch (e: Exception) { emptyList() }
            if (ev.isEmpty()) msg = "Ni prihajajočih dogodkov v naslednjih ${Settings.windowDays(this)} dneh."
        }
        var agenda = msg == null && Settings.style(this) == Settings.STYLE_AGENDA
        if (agenda) {
            try {
                ev.forEachIndexed { i, e -> agendaPreview.addView(Notifier.agendaRow(this, e, i == 0 || !Notifier.sameDay(ev[i - 1].begin, e.begin)).apply(this, agendaPreview)) }
            } catch (e: Exception) {
                android.util.Log.e("Koledar", "Predogled agende ni uspel", e)
                agendaPreview.removeAllViews()
                agenda = false
                msg = "Predogled agende ni na voljo: ${e.cause?.javaClass?.simpleName ?: e.javaClass.simpleName}"
            }
        }
        if (!agenda) {
            preview.text = msg ?: Notifier.body(this, ev)
        }
        agendaPreview.visibility = if (agenda) View.VISIBLE else View.GONE
        preview.visibility = if (agenda) View.GONE else View.VISIBLE
    }
}
