package app.porda

import android.content.Context
import org.json.JSONObject

/** Every choice of the Settings pages, kept as text on the phone. */
class Settings(context: Context) {
    private val p = context.getSharedPreferences("settings", Context.MODE_PRIVATE)
    companion object {
        /** What the player starts with; "Reset player settings" goes back to this. */
        val PLAYER = mapOf(
            "autonext" to "1", "pip" to "0", "background" to "0", "fit" to "0", "speed" to "1", "skip" to "10", "audio" to "", "audiosync" to "0", "timeleft" to "0", "rotlock" to "0",
            "gbright" to "1", "gvolume" to "1", "gseek" to "1", "gtap" to "1", "ghold" to "0", "holdspeed" to "2",
            "bmute" to "1", "block" to "1", "bskip" to "1", "baudio" to "1", "bsubs" to "1", "bfit" to "1", "bmore" to "1", "bpip" to "0", "bsleep" to "1", "blist" to "1", "boost" to "1", "preview" to "1", "nightsound" to "0", "voicelevel" to "60", "bright" to "",
            "suboff" to "0", "subs" to "", "subsize" to "100", "subcolor" to "FFFFFF", "subpos" to "0", "subback" to "0", "subedge" to "shadow")
        val OTHER = mapOf("parallel" to "2", "place" to "phone", "folder" to "", "foldername" to "", "theme" to "light", "avatar" to "0", "name" to "", "autoupdate" to "1",
            "lock" to "0", "alerts" to "1", "autoget" to "0", "smart" to "0", "night" to "0", "autodelete" to "0", "deleteafter" to "24", "hidewatched" to "0", "kidsanime" to "0", "tmdb" to "", "introsound" to "1", "glass" to "auto")
        /** These belong to a person, the rest to the phone. */
        private val PERSONAL = setOf("name", "avatar", "theme")
        /** Not shown to the pages and not in a backup. */
        private val SECRET = setOf("folder", "tmdb")
    }
    init {
        if (!p.contains("moved")) {   // choices made in the first versions
            val old = context.getSharedPreferences("player", Context.MODE_PRIVATE); val e = p.edit().putString("moved", "1")
            try { old.getString("audio", null)?.let { e.putString("audio", it) }; old.getString("subs", null)?.let { e.putString("subs", it) }; e.putString("fit", old.getInt("fit", 0).toString()) } catch (x: ClassCastException) { }
            e.apply()
        }
    }
    /** Whose name, avatar and theme are used. */
    @Volatile var who = Profiles.MAIN
    private fun key(k: String, person: String = who) = if (k in PERSONAL && person != Profiles.MAIN) "$person:$k" else k
    fun of(person: String, k: String): String = p.getString(key(k, person), null) ?: OTHER[k] ?: ""
    fun forPerson(person: String, k: String, v: String) { if (k in PERSONAL) p.edit().putString(key(k, person), v.take(100)).apply() }
    fun dropPerson(person: String) { val e = p.edit(); PERSONAL.forEach { e.remove("$person:$it") }; e.apply() }
    operator fun get(k: String): String = p.getString(key(k), null) ?: PLAYER[k] ?: OTHER[k] ?: ""
    operator fun set(k: String, v: String) { if (k in PLAYER || k in OTHER) p.edit().putString(key(k), v.take(1000)).apply() }
    fun on(k: String) = this[k] == "1"
    fun int(k: String) = this[k].toIntOrNull() ?: PLAYER[k]?.toIntOrNull() ?: 0
    fun float(k: String) = this[k].toFloatOrNull() ?: PLAYER[k]?.toFloatOrNull() ?: 0f
    fun resetPlayer() { val e = p.edit(); PLAYER.keys.forEach { e.remove(it) }; e.apply() }
    fun json(): JSONObject = JSONObject().also { j -> (PLAYER.keys + OTHER.keys).forEach { if (it !in SECRET) j.put(it, this[it]) }; j.put("tmdbset", this["tmdb"].isNotEmpty()) }
}
