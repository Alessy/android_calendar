package si.koledar.statusbar

import android.content.Context

/** Nastavitve aplikacije (SharedPreferences). */
object Settings {
    private fun p(c: Context) = c.getSharedPreferences("settings", Context.MODE_PRIVATE)

    val WINDOW_DAYS = intArrayOf(1, 3, 7, 14, 30)
    val ICON_STYLES = listOf("Ura prvega dogodka", "Število dogodkov", "Današnji datum")
    val ICON_HINTS = listOf("Npr. 14:30, »Zdaj« ali + za drug dan", "Koliko dogodkov je na seznamu", "Dan v mesecu")
    const val ICON_TIME = 0
    const val ICON_COUNT = 1
    const val ICON_DATE = 2

    fun maxEvents(c: Context) = p(c).getInt("max", 3).coerceIn(1, 10)
    fun setMaxEvents(c: Context, v: Int) = p(c).edit().putInt("max", v).apply()

    fun windowDays(c: Context) = p(c).getInt("days", 7)
    fun setWindowDays(c: Context, v: Int) = p(c).edit().putInt("days", v).apply()

    fun iconStyle(c: Context) = p(c).getInt("icon", ICON_TIME).coerceIn(0, ICON_STYLES.size - 1)
    fun setIconStyle(c: Context, v: Int) = p(c).edit().putInt("icon", v).apply()

    val STYLES = listOf("Klasičen", "Agenda")
    val STYLE_HINTS = listOf("Ena vrstica na dogodek: datum, čas in naslov", "Datum kot naslov skupine, velik naslov in čas desno")
    const val STYLE_CLASSIC = 0
    const val STYLE_AGENDA = 1
    fun style(c: Context) = p(c).getInt("style", STYLE_CLASSIC).coerceIn(0, STYLES.size - 1)
    fun setStyle(c: Context, v: Int) = p(c).edit().putInt("style", v).apply()

    /** true = čas, naslov in lokacija; false = samo naslovi. */
    fun detailed(c: Context) = p(c).getBoolean("detailed", true)
    fun setDetailed(c: Context, v: Boolean) = p(c).edit().putBoolean("detailed", v).apply()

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
}
