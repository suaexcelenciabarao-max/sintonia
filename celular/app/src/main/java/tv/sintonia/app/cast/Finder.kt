package tv.sintonia.app.cast

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import tv.sintonia.app.Phone
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.HttpURLConnection
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.SocketTimeoutException
import java.net.URL

/** Uma TV achada na rede de casa. [control] vazio: Chromecast ou Google TV; senão, uma TV que recebe vídeo pela rede (Samsung, LG e outras). */
data class Tv(val name: String, val host: String, val port: Int, val model: String = "", val control: String = "", val volume: String = "") {
    val chrome get() = control.isEmpty()
    fun pack() = listOf(name, host, "$port", model, control, volume).joinToString("\u0001")
    companion object { fun unpack(s: String?): Tv? = s?.split('\u0001')?.takeIf { it.size == 6 }?.let { Tv(it[0], it[1], it[2].toIntOrNull() ?: return null, it[3], it[4], it[5]) } }
}

/** A rede de casa. Com VPN ligada, a rede principal do celular é outra: por isso o Wi-Fi é procurado pelo nome. */
class Lan(val net: Network?, val host: InetAddress) {
    fun open(u: URL): HttpURLConnection = (net?.openConnection(u) ?: u.openConnection()) as HttpURLConnection
    companion object {
        fun of(c: Context): Lan? { Phone.forced?.let { return Lan(null, it) }
            val m = c.getSystemService(ConnectivityManager::class.java)
            @Suppress("DEPRECATION") for (n in m.allNetworks) { val k = m.getNetworkCapabilities(n) ?: continue
                if (k.hasTransport(NetworkCapabilities.TRANSPORT_VPN) || !k.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) && !k.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)) continue
                val a = m.getLinkProperties(n)?.linkAddresses?.map { it.address }?.firstOrNull { it is Inet4Address && !it.isLoopbackAddress } ?: continue
                return Lan(n, a) }
            return null }
    }
}

/** Pergunta à rede de casa que TVs estão ligadas. As respostas voltam direto para quem perguntou. */
object Finder {
    private const val CAST = "_googlecast._tcp.local"
    /** Trava por [ms]; chama [found] a cada TV nova. */
    fun look(lan: Lan, ms: Long, going: () -> Boolean, found: (Tv) -> Unit) {
        val s = try { DatagramSocket(InetSocketAddress(lan.host, 0)) } catch (e: IOException) { return }
        s.use { try { lan.net?.bindSocket(s) } catch (_: IOException) { }
            s.soTimeout = 400; val seen = HashSet<String>(); val end = System.currentTimeMillis() + ms; var ask = 0L; val b = ByteArray(9000)
            val mdns = query(CAST); val ssdp = "M-SEARCH * HTTP/1.1\r\nHOST: 239.255.255.250:1900\r\nMAN: \"ssdp:discover\"\r\nMX: 1\r\nST: urn:schemas-upnp-org:service:AVTransport:1\r\n\r\n".toByteArray()
            while (going() && System.currentTimeMillis() < end) {
                // Uma pergunta pode se perder no Wi-Fi: repete de tempos em tempos.
                if (System.currentTimeMillis() - ask > 1_500) { ask = System.currentTimeMillis()
                    try { s.send(DatagramPacket(mdns, mdns.size, InetAddress.getByName("224.0.0.251"), 5353)) } catch (_: IOException) { }
                    try { s.send(DatagramPacket(ssdp, ssdp.size, InetAddress.getByName("239.255.255.250"), 1900)) } catch (_: IOException) { } }
                val p = DatagramPacket(b, b.size); try { s.receive(p) } catch (e: SocketTimeoutException) { continue } catch (e: IOException) { break }
                val from = p.address.hostAddress ?: continue; val d = b.copyOf(p.length)
                val t = if (String(d, 0, minOf(5, d.size), Charsets.ISO_8859_1) == "HTTP/") { val u = String(d, Charsets.ISO_8859_1).lines().firstOrNull { it.startsWith("LOCATION:", true) }?.substringAfter(':')?.trim() ?: continue; if (!seen.add(u)) continue; try { describe(lan, u, from) } catch (e: IOException) { null } }
                    else answer(d, from)
                if (t != null && seen.add("${t.chrome}${t.host}:${t.port}")) found(t) } }
    }

    internal fun query(name: String): ByteArray = ByteArrayOutputStream().apply { write(byteArrayOf(0, 0, 0, 0, 0, 1, 0, 0, 0, 0, 0, 0)); name.split('.').forEach { write(it.length); write(it.toByteArray()) }; write(0); write(byteArrayOf(0, 12, 0x80.toByte(), 1)) }.toByteArray()

    /** Lê a resposta de um Chromecast. Nulo se não for um, ou se for só uma caixa de som. */
    internal fun answer(d: ByteArray, from: String): Tv? { try {
        fun u16(i: Int) = (d[i].toInt() and 255 shl 8) or (d[i + 1].toInt() and 255)
        /** o nome e onde ele termina */
        fun name(at: Int): Pair<String, Int> { val o = StringBuilder(); var i = at; var end = -1; var hops = 0
            while (true) { val n = d[i].toInt() and 255
                if (n == 0) { i++; break }
                if (n >= 192) { if (end < 0) end = i + 2; if (++hops > 20) break; i = u16(i) and 0x3FFF; continue }
                if (o.isNotEmpty()) o.append('.'); o.append(String(d, i + 1, n, Charsets.UTF_8)); i += n + 1 }
            return o.toString() to if (end >= 0) end else i }
        var i = 12; repeat(u16(4)) { i = name(i).second + 4 }
        var ours = false; var port = 8009; var host = from; val txt = HashMap<String, String>()
        repeat(u16(6) + u16(8) + u16(10)) { if (i >= d.size) return@repeat
            val (n, a) = name(i); val type = u16(a); val len = u16(a + 8); val z = a + 10; if (n.endsWith(CAST, true)) ours = true
            when (type) { 33 -> if (n.endsWith(CAST, true)) port = u16(z + 4)
                1 -> if (len == 4) host = InetAddress.getByAddress(d.copyOfRange(z, z + 4)).hostAddress ?: from
                16 -> if (n.endsWith(CAST, true)) { var k = z; while (k < z + len) { val m = d[k].toInt() and 255; val kv = String(d, k + 1, m, Charsets.UTF_8); if ('=' in kv) txt[kv.substringBefore('=')] = kv.substringAfter('='); k += m + 1 } } }
            i = z + len }
        // "ca" diz o que o aparelho faz; sem o primeiro bit, ele não tem imagem.
        if (!ours || txt["fn"].isNullOrEmpty() || (txt["ca"]?.toIntOrNull() ?: 1) and 1 == 0) return null
        return Tv(txt["fn"]!!, host, port, txt["md"].orEmpty())
    } catch (e: IndexOutOfBoundsException) { return null } }

    private fun describe(lan: Lan, u: String, from: String): Tv? { val at = try { URL(u) } catch (e: java.net.MalformedURLException) { return null }
        // O endereço tem de ser de quem respondeu: ninguém manda o celular buscar outra coisa.
        if (at.protocol != "http" || at.host != from) return null
        val x = lan.open(at).run { connectTimeout = 2_000; readTimeout = 2_500; try { inputStream.use { i -> val o = ByteArrayOutputStream(); val b = ByteArray(8192); while (o.size() < 300_000) { val n = i.read(b); if (n < 0) break; o.write(b, 0, n) }; o.toString("UTF-8") } } finally { disconnect() } }
        return device(x, at) }
    internal fun device(x: String, at: URL): Tv? { fun tag(s: String, n: String) = Regex("<$n>\\s*(.*?)\\s*</$n>", RegexOption.DOT_MATCHES_ALL).find(s)?.groupValues?.get(1).orEmpty()
        fun service(n: String) = Regex("<service>(.*?)</service>", RegexOption.DOT_MATCHES_ALL).findAll(x).map { it.groupValues[1] }.firstOrNull { "service:$n:" in it }?.let { tag(it, "controlURL") }?.takeIf { it.isNotEmpty() }?.let { URL(at, it) }?.takeIf { it.host == at.host }?.toString().orEmpty()
        val c = service("AVTransport"); if (c.isEmpty()) return null
        return Tv(Soap.plain(tag(x, "friendlyName")).ifEmpty { "TV" }, at.host, if (at.port > 0) at.port else 80, Soap.plain(tag(x, "manufacturer")), c, service("RenderingControl")) }
}
