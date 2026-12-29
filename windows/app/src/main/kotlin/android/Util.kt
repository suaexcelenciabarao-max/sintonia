@file:Suppress("unused")
package android.util

import com.google.gson.stream.JsonReader as G
object Log { fun w(t: String, m: String, e: Throwable? = null): Int { System.err.println("$t: $m${e?.let { " (${it.javaClass.simpleName}: ${it.message})" } ?: ""}"); return 0 }; fun e(t: String, m: String, e: Throwable? = null) = w(t, m, e); fun i(t: String, m: String) = 0; fun d(t: String, m: String) = 0 }
object Xml { fun newPullParser(): org.xmlpull.v1.XmlPullParser = org.kxml2.io.KXmlParser() }
typealias JsonReader = G
typealias JsonToken = com.google.gson.stream.JsonToken
object Base64 { const val NO_WRAP = 2; const val DEFAULT = 0; const val URL_SAFE = 8; fun decode(s: String, f: Int): ByteArray = java.util.Base64.getMimeDecoder().decode(s.replace('-', '+').replace('_', '/')); fun encodeToString(b: ByteArray, f: Int): String = java.util.Base64.getEncoder().encodeToString(b) }
