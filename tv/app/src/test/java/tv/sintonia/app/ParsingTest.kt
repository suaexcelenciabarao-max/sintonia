package tv.sintonia.app

import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import tv.sintonia.app.data.*
import java.io.StringReader

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], application = android.app.Application::class)
class ParsingTest {
    private fun m3u(text: String): Pair<String?, List<M3uEntry>> {
        val out = mutableListOf<M3uEntry>()
        val epg = M3uParser.parse(StringReader(text)) { out += it }
        return epg to out
    }

    @Test fun `le canal com atributos, virgula no nome e guia no cabecalho`() {
        val (epg, l) = m3u("""
            #EXTM3U url-tvg="http://guia/epg.xml.gz"
            #EXTINF:-1 tvg-id="Globo.br" tvg-logo="http://l/g.png" group-title="Canais | Abertos, HD",Globo SP, HD
            http://s:80/user/pass/12
        """.trimIndent())
        assertEquals("http://guia/epg.xml.gz", epg)
        assertEquals("Globo SP, HD", l[0].name)
        assertEquals("Canais | Abertos, HD", l[0].group)
        assertEquals("Globo.br", l[0].tvgId)
        assertEquals(Kind.LIVE, l[0].kind)
    }

    @Test fun `separa canal, filme e serie`() {
        val (_, l) = m3u("""
            #EXTM3U
            #EXTINF:-1 group-title="Filmes",Matrix (1999)
            http://s/movie/u/p/1.mp4
            #EXTINF:-1 group-title="Series",Dark S01E02
            http://s/series/u/p/2.mkv
            #EXTINF:-1 group-title="Séries",Dark S01 E03
            http://s/x/3.mp4
            #EXTINF:-1,Canal
            http://s/live/u/p/4.ts
        """.trimIndent())
        assertEquals(listOf(Kind.MOVIE, Kind.SERIES, Kind.SERIES, Kind.LIVE), l.map { it.kind })
    }

    @Test fun `aceita BOM, EXTGRP, linhas vazias e entrada sem url`() {
        val (_, l) = m3u("\uFEFF#EXTM3U\r\n\r\n#EXTINF:-1,Perdido\r\n#EXTINF:-1,Canal A\r\n#EXTGRP:Notícias\r\nhttp://a/1\r\n")
        assertEquals(1, l.size)
        assertEquals("Canal A", l[0].name)
        assertEquals("Notícias", l[0].group)
    }

    @Test fun `limpa titulo de filme`() {
        assertEquals(CleanTitle("Matrix", 1999), Titles.clean("Matrix (1999) [Dublado] 4K"))
        assertEquals(CleanTitle("Duna: Parte Dois", 2024), Titles.clean("Duna: Parte Dois - 2024 (LEG) FHD"))
        assertEquals(CleanTitle("Blade Runner 2049", null), Titles.clean("Blade Runner 2049"))
        assertEquals(CleanTitle("1917", 2019), Titles.clean("1917 (2019)"))
    }

    @Test fun `extrai temporada e episodio`() {
        assertEquals(EpisodeName("Dark", 1, 2, ""), Titles.episode("Dark S01E02"))
        assertEquals(EpisodeName("The Office", 3, 11, "De volta"), Titles.episode("The Office (US) S03 E11 - De volta".replace(" (US)", "")))
        assertEquals(EpisodeName("Lost", 2, 4, ""), Titles.episode("Lost 2x04"))
        assertNull(Titles.episode("Matrix (1999)"))
    }

    @Test fun `normaliza acentos e qualidade do canal`() {
        assertEquals("sportv 2", Titles.channelKey("SporTV 2 FHD [H265]"))
        assertEquals("sao paulo", Titles.norm("São  Paulo!"))
    }

    @Test fun `le guia xmltv com fuso`() {
        val xml = """<?xml version="1.0"?><!DOCTYPE tv SYSTEM "xmltv.dtd"><tv>
            <channel id="Globo.br"><display-name>Globo SP HD</display-name></channel>
            <programme start="20261222203000 -0300" stop="20261222213000 -0300" channel="Globo.br">
              <title lang="pt">Jornal &amp; Nacional</title><desc>Notícias.</desc><category>Jornal</category><icon src="http://i/j.jpg"/>
            </programme>
            <programme start="lixo" stop="" channel="Globo.br"><title>X</title></programme></tv>"""
        val names = mutableMapOf<String, String>(); val ps = mutableListOf<XmltvProgramme>()
        kotlinx.coroutines.runBlocking { Xmltv.parse(xml.byteInputStream(), { id, n -> names[n] = id }, { ps += it }) }
        assertEquals("Globo.br", names["Globo SP HD"])
        assertEquals(1, ps.size)
        assertEquals("Jornal & Nacional", ps[0].title)
        assertEquals("http://i/j.jpg", ps[0].icon)
        assertEquals(java.time.Instant.parse("2026-12-22T23:30:00Z").toEpochMilli(), ps[0].start)
    }

    @Test fun `horario xmltv sem fuso usa utc`() {
        assertEquals(java.time.Instant.parse("2026-01-01T00:00:00Z").toEpochMilli(), Xmltv.time("20260101000000"))
        assertNull(Xmltv.time("2026"))
    }
}
