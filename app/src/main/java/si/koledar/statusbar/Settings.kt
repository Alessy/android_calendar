package si.koledar.statusbar

import android.content.Context

/** Nastavitve aplikacije (SharedPreferences). */
object Settings {
    private fun p(c: Context) = c.getSharedPreferences("settings", Context.MODE_PRIVATE)


    /** Glavno stikalo: prikaz v statusni vrstici vklopljen/izklopljen. */
    fun enabled(c: Context) = p(c).getBoolean("enabled", true)
    fun setEnabled(c: Context, v: Boolean) = p(c).edit().putBoolean("enabled", v).apply()

    fun maxEvents(c: Context) = p(c).getInt("max", 3).coerceIn(1, 10)
    fun setMaxEvents(c: Context, v: Int) = p(c).edit().putInt("max", v).apply()

    fun windowDays(c: Context) = p(c).getInt("days", 7).coerceIn(1, 30)
    fun setWindowDays(c: Context, v: Int) = p(c).edit().putInt("days", v).apply()

    const val MARKER_DOT = 0
    const val MARKER_BAR = 1
    fun marker(c: Context) = p(c).getInt("marker", MARKER_DOT).coerceIn(0, 1)
    fun setMarker(c: Context, v: Int) = p(c).edit().putInt("marker", v).apply()

    val STYLES = listOf("Klasičen", "Agenda")
    val STYLE_HINTS = listOf("Ena vrstica na dogodek: datum, čas in naslov", "Datum kot naslov skupine, velik naslov in čas desno")
    const val STYLE_CLASSIC = 0
    const val STYLE_AGENDA = 1
    fun style(c: Context) = p(c).getInt("style", STYLE_CLASSIC).coerceIn(0, STYLES.size - 1)
    fun setStyle(c: Context, v: Int) = p(c).edit().putInt("style", v).apply()

    /** Lokacija v tretji vrstici (prej stikalo "detailed"). */
    fun showPlace(c: Context) = p(c).getBoolean("place", p(c).getBoolean("detailed", true))
    fun setShowPlace(c: Context, v: Boolean) = p(c).edit().putBoolean("place", v).apply()

    /** Opis dogodka v drugi vrstici. */
    fun showDesc(c: Context) = p(c).getBoolean("desc", false)
    fun setShowDesc(c: Context, v: Boolean) = p(c).edit().putBoolean("desc", v).apply()

    /** ID-ji skritih koledarjev (novi koledarji so privzeto prikazani). */
    fun hiddenCalendars(c: Context): Set<String> = p(c).getStringSet("hidden", emptySet()) ?: emptySet()
    fun setCalendarVisible(c: Context, id: Long, visible: Boolean) {
        val s = hiddenCalendars(c).toMutableSet()
        if (visible) s.remove(id.toString()) else s.add(id.toString())
        p(c).edit().putStringSet("hidden", s).apply()
    }

    fun hasCustomColor(c: Context, id: Long) = p(c).contains("color_$id")
    fun calColor(c: Context, id: Long, default: Int) = p(c).getInt("color_$id", default)
    fun setCalColor(c: Context, id: Long, color: Int?) {
        val e = p(c).edit()
        if (color == null) e.remove("color_$id") else e.putInt("color_$id", color)
        e.apply()
    }

    // --- slog pisave po elementih ---
    const val EL_TITLE = 0
    const val EL_DATE = 1
    const val EL_TIME = 2
    const val EL_DESC = 3
    const val EL_PLACE = 4
    val FONT_ELEMENTS = listOf("Naslov dogodka", "Datum", "Čas", "Opis", "Lokacija")
    private val FONT_KEYS = listOf("title", "date", "time", "desc", "place")
    val FAMILY_NAMES = listOf("Privzeta", "Sans", "Sans srednja", "Sans tanka", "Zgoščena", "Serif", "Monospace", "Rokopisna")
    val FAMILY_KEYS = listOf(null, "sans-serif", "sans-serif-medium", "sans-serif-light", "sans-serif-condensed", "serif", "monospace", "casual")

    /** family: indeks v FAMILY_*, size: 0 = privzeta velikost, sicer sp. */
    /** color: 0 = privzeta barva, sicer ARGB. */
    data class Font(val family: Int, val size: Int, val bold: Boolean, val italic: Boolean, val color: Int = 0)

    fun font(c: Context, el: Int): Font {
        val k = "font_${FONT_KEYS[el]}"
        return Font(
            p(c).getInt(k + "_family", 0).coerceIn(0, FAMILY_KEYS.size - 1),
            p(c).getInt(k + "_size", 0).coerceIn(0, 30),
            p(c).getBoolean(k + "_bold", false), p(c).getBoolean(k + "_italic", false),
            p(c).getInt(k + "_color", 0)
        )
    }
    fun setFont(c: Context, el: Int, f: Font) {
        val k = "font_${FONT_KEYS[el]}"
        p(c).edit().putInt(k + "_family", f.family).putInt(k + "_size", f.size)
            .putBoolean(k + "_bold", f.bold).putBoolean(k + "_italic", f.italic).putInt(k + "_color", f.color).apply()
    }
    fun resetFonts(c: Context) {
        val e = p(c).edit()
        p(c).all.keys.filter { it.startsWith("font_") }.forEach { e.remove(it) }
        e.apply()
    }

    /** Barva naslova, datuma in časa današnjih dogodkov (0 = ni posebne barve). */
    fun todayColor(c: Context) = p(c).getInt("today_color", 0)
    fun setTodayColor(c: Context, v: Int) = p(c).edit().putInt("today_color", v).apply()

    /** Največ vrstic naslova in opisa; omejuje višino enega dogodka v obvestilu. */
}
