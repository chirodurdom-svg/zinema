package app.porda

import android.content.Context
import org.json.JSONObject

/** Every choice of the Settings pages, kept as text on the phone. */
class Settings(context: Context) {
    private val p = context.getSharedPreferences("settings", Context.MODE_PRIVATE)
    companion object {
        /** What the player starts with; "Reset player settings" goes back to this. */
        val PLAYER = mapOf(
            "autonext" to "1", "pip" to "1", "background" to "0", "fit" to "0", "speed" to "1", "skip" to "10", "audio" to "", "audiosync" to "0", "timeleft" to "0", "rotlock" to "0",
            "gbright" to "1", "gvolume" to "1", "gseek" to "1", "gtap" to "1", "ghold" to "1", "gzoom" to "1", "holdspeed" to "2",
            "bmute" to "1", "block" to "1", "bskip" to "1", "baudio" to "1", "bsubs" to "1", "bfit" to "1", "bmore" to "1", "bpip" to "1",
            "suboff" to "0", "subs" to "", "subsize" to "100", "subcolor" to "FFFFFF", "subpos" to "0", "subback" to "0", "subedge" to "shadow")
        val OTHER = mapOf("connections" to "0", "place" to "phone", "folder" to "", "foldername" to "", "theme" to "amber", "avatar" to "0", "name" to "", "autoupdate" to "1")
    }
    init {
        if (!p.contains("moved")) {   // choices made in the first versions
            val old = context.getSharedPreferences("player", Context.MODE_PRIVATE); val e = p.edit().putString("moved", "1")
            try { old.getString("audio", null)?.let { e.putString("audio", it) }; old.getString("subs", null)?.let { e.putString("subs", it) }; e.putString("fit", old.getInt("fit", 0).toString()) } catch (x: ClassCastException) { }
            e.apply()
        }
    }
    operator fun get(k: String): String = p.getString(k, null) ?: PLAYER[k] ?: OTHER[k] ?: ""
    operator fun set(k: String, v: String) { if (k in PLAYER || k in OTHER) p.edit().putString(k, v.take(500)).apply() }
    fun on(k: String) = this[k] == "1"
    fun int(k: String) = this[k].toIntOrNull() ?: PLAYER[k]?.toIntOrNull() ?: 0
    fun float(k: String) = this[k].toFloatOrNull() ?: PLAYER[k]?.toFloatOrNull() ?: 0f
    fun resetPlayer() { val e = p.edit(); PLAYER.keys.forEach { e.remove(it) }; e.apply() }
    fun json(): JSONObject = JSONObject().also { j -> (PLAYER.keys + OTHER.keys).forEach { if (it != "folder") j.put(it, this[it]) } }
}
