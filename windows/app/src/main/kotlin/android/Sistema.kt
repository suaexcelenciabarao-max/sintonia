@file:Suppress("unused", "UNUSED_PARAMETER")
package android.content

import tv.sintonia.janela.Pasta
import java.io.File

/** No Windows, o "contexto" do Android vira só: onde guardar as coisas. */
open class Context {
    open val applicationContext: Context get() = tv.sintonia.app.App.it
    val filesDir: File get() = Pasta.data; val cacheDir: File get() = Pasta.cache
    val packageName get() = "tv.sintonia.app"
    fun getSharedPreferences(name: String, mode: Int): SharedPreferences = SharedPreferences.of(name)
    /** Abre um endereço no navegador da pessoa. */
    fun open(url: String): Boolean = try { java.awt.Desktop.getDesktop().browse(java.net.URI(url)); true } catch (e: Exception) { false }
    companion object { const val MODE_PRIVATE = 0 }
}

/** As preferências num arquivo só, gravado inteiro e trocado de uma vez: desligar o computador no meio não estraga nada. */
class SharedPreferences private constructor(private val file: File) {
    private val map = java.util.concurrent.ConcurrentHashMap<String, Any>(); private val lock = Any(); private val line = java.util.concurrent.Executors.newSingleThreadScheduledExecutor { Thread(it, "prefs").apply { isDaemon = true } }; @Volatile private var due = false
    init { val old = File(file.path + ".antes"); for (f in listOf(file, old)) if (f.exists()) try { val o = org.json.JSONObject(f.readText()); for (k in o.keySet()) { val a = o.getJSONArray(k); map[k] = when (a.getString(0)) { "i" -> a.getInt(1); "l" -> a.getLong(1); "f" -> a.getDouble(1).toFloat(); "b" -> a.getBoolean(1); "s" -> a.getString(1); else -> a.getJSONArray(1).map { it.toString() }.toSet() } }; break } catch (e: org.json.JSONException) { map.clear() }
        tv.sintonia.janela.Shut.todo += { if (due) save() } }
    private fun save() = synchronized(lock) { due = false; val o = org.json.JSONObject(); map.forEach { (k, v) -> o.put(k, org.json.JSONArray().put(when (v) { is Int -> "i"; is Long -> "l"; is Float -> "f"; is Boolean -> "b"; is String -> "s"; else -> "t" }).put(if (v is Set<*>) org.json.JSONArray(v) else v)) }
        try { file.parentFile.mkdirs(); val t = File(file.path + ".novo"); t.writeText(o.toString()); if (file.exists()) java.nio.file.Files.copy(file.toPath(), File(file.path + ".antes").toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING); java.nio.file.Files.move(t.toPath(), file.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING, java.nio.file.StandardCopyOption.ATOMIC_MOVE) } catch (e: java.io.IOException) { android.util.Log.w("Preferências", "não gravou", e) } }
    val all: Map<String, Any?> get() = HashMap(map)
    fun getString(k: String, d: String?): String? = map[k] as? String ?: d; fun getInt(k: String, d: Int) = map[k] as? Int ?: d; fun getLong(k: String, d: Long) = map[k] as? Long ?: d; fun getFloat(k: String, d: Float) = map[k] as? Float ?: d
    fun getBoolean(k: String, d: Boolean) = map[k] as? Boolean ?: d; @Suppress("UNCHECKED_CAST") fun getStringSet(k: String, d: Set<String>?): Set<String>? = map[k] as? Set<String> ?: d; fun contains(k: String) = map.containsKey(k)
    fun edit() = Editor()
    inner class Editor { private val todo = ArrayList<Pair<String, Any?>>(); private var wipe = false
        private fun p(k: String, v: Any?) = apply { todo += k to v }
        fun putString(k: String, v: String?) = p(k, v); fun putInt(k: String, v: Int) = p(k, v); fun putLong(k: String, v: Long) = p(k, v); fun putFloat(k: String, v: Float) = p(k, v); fun putBoolean(k: String, v: Boolean) = p(k, v); fun putStringSet(k: String, v: Set<String>?) = p(k, v?.toSet()); fun remove(k: String) = p(k, null); fun clear() = apply { wipe = true }
        fun apply() { if (wipe) map.clear(); todo.forEach { (k, v) -> if (v == null) map.remove(k) else map[k] = v }; if (!due) { due = true; line.schedule({ if (due) save() }, 300, java.util.concurrent.TimeUnit.MILLISECONDS) } }
        fun commit(): Boolean { apply(); return true } }
    companion object { private val open = HashMap<String, SharedPreferences>(); fun of(name: String) = synchronized(open) { open.getOrPut(name) { SharedPreferences(File(Pasta.data, "$name.json")) } } }
}
