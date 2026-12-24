package app.porda

import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject

/** Everything personal in one file: profiles, history, watchlists and settings. Not the films, the PIN or the TMDB key. */
class Backup(private val app: App) {
    private val left = setOf("place", "foldername", "avatar", "name", "theme", "lock", "tmdbset")
    fun write(): String {
        val a = JSONArray()
        for (x in app.profiles.all()) a.put(JSONObject().put("id", x.id).put("kids", x.kids).put("name", app.settings.of(x.id, "name")).put("avatar", app.settings.of(x.id, "avatar")).put("theme", app.settings.of(x.id, "theme"))
            .put("store", app.store.export(x.id)).also { o -> val f = app.profiles.photo(x.id); if (f.exists()) o.put("photo", Base64.encodeToString(f.readBytes(), Base64.NO_WRAP)) })
        val s = app.settings.json(); left.forEach { s.remove(it) }
        return JSONObject().put("zinema", 1).put("made", System.currentTimeMillis()).put("settings", s).put("profiles", a).toString()
    }
    /** @return how many profiles came back, or 0 when this is not a backup */
    fun read(text: String): Int {
        val o = try { JSONObject(text) } catch (e: Exception) { return 0 }
        val a = o.optJSONArray("profiles") ?: return 0; if (o.optInt("zinema") != 1 || a.length() == 0) return 0
        val people = ArrayList<Profiles.Person>()
        for (i in 0 until minOf(a.length(), 8)) {
            val x = a.optJSONObject(i) ?: continue; val id = x.optString("id"); if (id != Profiles.MAIN && !id.matches(Regex("p[a-z0-9]{4,14}"))) continue
            people.add(Profiles.Person(id, x.optBoolean("kids") && id != Profiles.MAIN)); for (k in listOf("name", "avatar", "theme")) app.settings.forPerson(id, k, x.optString(k))
            app.store.import(id, x.optJSONObject("store") ?: JSONObject())
            val p = x.optString("photo"); if (p.isNotEmpty() && p.length < 2_000_000) try { app.profiles.photo(id).writeBytes(Base64.decode(p, Base64.DEFAULT)) } catch (e: Exception) { }
        }
        if (people.isEmpty()) return 0
        o.optJSONObject("settings")?.let { s -> for (k in s.keys()) if (k !in left) app.settings[k] = s.optString(k) }
        app.profiles.restore(people); app.applyProfile(); return people.size
    }
}
