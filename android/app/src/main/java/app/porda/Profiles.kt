package app.porda

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest
import java.security.SecureRandom

/** The people who share this phone. A kids profile sees only animation, and leaving it takes the PIN. */
class Profiles(private val context: Context, private val settings: Settings) {
    companion object { const val MAIN = "main"; val KIDS = setOf("animation", "animation-1080p") }
    class Person(val id: String, val kids: Boolean)
    private val p = context.getSharedPreferences("profiles", Context.MODE_PRIVATE)

    @Synchronized fun all(): List<Person> { val l = arrayListOf(Person(MAIN, false)); try { val a = JSONArray(p.getString("all", "[]")); for (i in 0 until a.length()) a.getJSONObject(i).let { l.add(Person(it.getString("id"), it.optBoolean("kids"))) } } catch (e: Exception) { }; return l }
    private fun keep(l: List<Person>) { val a = JSONArray(); l.filter { it.id != MAIN }.forEach { a.put(JSONObject().put("id", it.id).put("kids", it.kids)) }; p.edit().putString("all", a.toString()).apply() }
    val current: Person get() = all().let { l -> l.firstOrNull { it.id == p.getString("now", MAIN) } ?: l[0] }
    val hasPin: Boolean get() = p.contains("pin")
    /** What a kids profile may see, or null for everything. */
    fun sections(): Set<String>? = if (!current.kids) null else if (settings.on("kidsanime")) KIDS + "anime" else KIDS

    fun json(): String { val a = JSONArray(); for (x in all()) a.put(JSONObject().put("id", x.id).put("kids", x.kids).put("name", settings.of(x.id, "name")).put("avatar", settings.of(x.id, "avatar"))); return JSONObject().put("now", current.id).put("kids", current.kids).put("pin", hasPin).put("all", a).toString() }

    @Synchronized fun add(kids: Boolean): String { if (current.kids || (kids && !hasPin) || all().size >= 8) return ""; val id = "p" + System.currentTimeMillis().toString(36); keep(all() + Person(id, kids)); settings.forPerson(id, "avatar", ((all().size * 5) % 12).toString()); return id }
    @Synchronized fun remove(id: String): Boolean {
        if (id == MAIN || id == current.id || current.kids) return false
        keep(all().filter { it.id != id }); settings.dropPerson(id); photo(id).delete(); context.app.store.drop(id); return true
    }
    /** @return false when a kids profile was open and the PIN was wrong */
    fun switch(id: String, pin: String): Boolean {
        if (all().none { it.id == id }) return false
        if (current.kids && id != current.id && hasPin && !right(pin)) return false
        p.edit().putString("now", id).apply(); context.app.applyProfile(); return true
    }

    // ---- PIN: only its salted fingerprint is kept; after five wrong tries it waits a minute
    private var wrong = 0; private var until = 0L
    private fun mix(pin: String, salt: String): String { var d = (salt + pin).toByteArray(); val m = MessageDigest.getInstance("SHA-256"); repeat(20_000) { d = m.digest(d) }; return d.joinToString("") { "%02x".format(it) } }
    @Synchronized fun right(pin: String): Boolean {
        if (System.currentTimeMillis() < until) return false
        val ok = p.getString("pin", null) == mix(pin, p.getString("salt", "")!!)
        if (ok) wrong = 0 else if (++wrong >= 5) { wrong = 0; until = System.currentTimeMillis() + 60_000 }
        return ok
    }
    /** @return what went wrong, or empty */
    fun setPin(old: String, new: String): String {
        if (current.kids) return "Leave the kids profile first."
        if (hasPin && !right(old)) return "That is not the PIN."
        if (!new.matches(Regex("\\d{4}"))) return "A PIN has 4 digits."
        val salt = ByteArray(12).also { SecureRandom().nextBytes(it) }.joinToString("") { "%02x".format(it) }
        p.edit().putString("salt", salt).putString("pin", mix(new, salt)).apply(); return ""
    }
    /** From a profile that is not a kids one: whoever is there has no need of the PIN. */
    fun dropPin(): String { if (current.kids) return "Leave the kids profile first."; forgetPin(); return "" }
    /** After the owner proved it with the phone's own lock. */
    fun forgetPin() { p.edit().remove("pin").remove("salt").apply(); wrong = 0; until = 0 }

    fun photo(id: String = current.id) = File(context.filesDir, if (id == MAIN) "avatar.jpg" else "avatar-$id.jpg")
    fun restore(l: List<Person>) { keep(l); p.edit().putString("now", MAIN).apply() }
}
