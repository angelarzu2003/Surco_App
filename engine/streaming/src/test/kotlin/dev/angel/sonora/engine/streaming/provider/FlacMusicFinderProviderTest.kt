package dev.angel.sonora.engine.streaming.provider

import dev.angel.sonora.core.domain.model.TrackSource
import dev.angel.sonora.engine.streaming.provider.FlacMusicFinderProvider.Companion.durationMs
import dev.angel.sonora.engine.streaming.provider.FlacMusicFinderProvider.Companion.flacInfo
import dev.angel.sonora.engine.streaming.provider.FlacMusicFinderProvider.Companion.hostujeFileId
import dev.angel.sonora.engine.streaming.provider.FlacMusicFinderProvider.Companion.parseDispositionFilename
import dev.angel.sonora.engine.streaming.provider.FlacMusicFinderProvider.Companion.parseFlacMeta
import dev.angel.sonora.engine.streaming.provider.FlacMusicFinderProvider.Companion.parseHostujeForm
import dev.angel.sonora.engine.streaming.provider.FlacMusicFinderProvider.Companion.parsePreloadUrl
import dev.angel.sonora.engine.streaming.provider.FlacMusicFinderProvider.Companion.parseSearch
import dev.angel.sonora.engine.streaming.provider.FlacMusicFinderProvider.Companion.parseSize
import dev.angel.sonora.engine.streaming.provider.FlacMusicFinderProvider.Companion.parseTrackPage
import dev.angel.sonora.engine.streaming.provider.FlacMusicFinderProvider.Companion.rank
import java.io.IOException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Con respuestas reales de flacmusicfinder.top y hostuje.net (recortadas). */
class FlacMusicFinderProviderTest {

    private val always = parseSearch(
        """<div class="post-item">
            <h1 class="post-title">
                <a href="https://flacmusicfinder.top/s/6e6fc73d0339e3a60d6fdb1a2191903f/Panic%21+At+The+Disco+-+Always.flac.html">Panic! At The Disco - Always.flac</a>
            </h1>
            <div class="m-yt-search-time"><span class="glyphicon glyphicon-time"></span> 18 MB <span style="opacity:0.2;">|</span></div>
        </div>
        <div class="post-item">
            <h1 class="post-title">
                <a href="https://flacmusicfinder.top/s/0bb84e9f2885e2344b254cc692bde098/Death+Metal+Disco+Scene+-+In+My+Arms.flac.html">Death Metal Disco Scene - In My Arms.flac</a>
            </h1>
            <div class="m-yt-search-time"><span class="glyphicon glyphicon-time"></span> 41 MB <span style="opacity:0.2;">|</span></div>
        </div>""",
    )

    private val houseOfMemories = FlacMusicFinderProvider.TrackHit(
        "Panic! At The Disco - House of Memories.flac",
        "https://flacmusicfinder.top/s/b0e2fa1ae087063b3d72445d0c579fea/Panic%21+At+The+Disco+-+House+of+Memories.flac.html",
        26_000_000,
    )

    @Test
    fun `reads the track hits of a search`() {
        assertEquals(2, always.size)
        val first = always.first()
        assertEquals("Panic! At The Disco - Always.flac", first.title)
        assertEquals(
            "https://flacmusicfinder.top/s/6e6fc73d0339e3a60d6fdb1a2191903f/Panic%21+At+The+Disco+-+Always.flac.html",
            first.pageUrl,
        )
        assertEquals(18_000_000, first.sizeBytes)
    }

    @Test
    fun `a track becomes a remote track in the FLAC source`() {
        val song = rank("house of memories", listOf(houseOfMemories, always.first())).single()
        assertEquals(TrackSource.OWNED_FLAC, song.source)
        assertEquals(houseOfMemories.pageUrl, song.sourceId)
        assertEquals("House of Memories", song.title)
        assertEquals("Panic! At The Disco", song.artist)
        assertEquals("", song.album)
        assertEquals(0L, song.durationMs)
        assertNull(song.artworkUrl)
        assertEquals(true, song.downloadable)
    }

    @Test
    fun `only HTTPS track pages from the configured finder are accepted`() {
        val provider = FlacMusicFinderProvider()
        assertEquals(true, provider.isFinderTrack("https://flacmusicfinder.top/s/abc/track.flac.html"))
        assertEquals(false, provider.isFinderTrack("https://example.com/s/abc/track.flac.html"))
        assertEquals(false, provider.isFinderTrack("http://flacmusicfinder.top/s/abc/track.flac.html"))
    }

    @Test
    fun `searching the artist name ranks their tracks first`() {
        // "death of a bachelor panic at the disco": Panic! matchea 4 palabras, la web lo lista primero
        val songs = rank("death of a bachelor panic at the disco", always)
        assertEquals("Panic! At The Disco", songs.first().artist)
        assertEquals(2, songs.size)
    }

    @Test(expected = IOException::class)
    fun `an error page is not a track`() {
        // la página del reto anti-bot sin resolver no trae enlace /d/
        parseTrackPage(
            """<title>Loading...</title><script>var cid=1796420665;[][(![]+[])[+[]]](document.write(
               '<div style="text-align:center;"><img src="//flacmusicfinder.top/load.gif?id=1796420665"></div>'))</script>""",
            "x",
        )
    }

    @Test
    fun `a track page exposes the download token and size`() {
        val page = parseTrackPage(
            """<div class="btn-group">
                <a target="_blank" href="//flacmusicfinder.top/d/?id=NUNDU0xTYjBMU25YSjMyMzUycnQxcnRDclBEdUM4am8wUlZqSlc2YnNyNXhObEIwUlc0d1dEQmhTMXBUTWprNGR6WkNWSEI0THl0T1NuUnhaMUZOYVhKd09ETlNMM1F3Vm5vdlRsQkpPVU5GT0hSalpHUnFZbEl5ZEd0alFXVjA="
                 class="btn btn-primary dropdown-toggle btn-lg"><i class="fa fa-cloud-download"></i> Download (26 MB)</a>
               </div>""",
            "https://flacmusicfinder.top/s/b0e2fa1ae087063b3d72445d0c579fea/Panic%21+At+The+Disco+-+House+of+Memories.flac.html",
        )
        assertEquals("Panic! At The Disco - House of Memories.flac", page.fileName)
        assertEquals(
            "https://flacmusicfinder.top/d/?id=NUNDU0xTYjBMU25YSjMyMzUycnQxcnRDclBEdUM4am8wUlZqSlc2YnNyNXhObEIwUlc0d1dEQmhTMXBUTWprNGR6WkNWSEI0THl0T1NuUnhaMUZOYVhKd09ETlNMM1F3Vm5vdlRsQkpPVU5GT0hSalpHUnFZbEl5ZEd0alFXVjA=",
            page.downloadUrl,
        )
        assertEquals(26_000_000, page.sizeBytes)
    }

    @Test
    fun `reads the hostuje download form`() {
        val form = parseHostujeForm(
            """<script src="cfbc434f72bc18b5f85bc0fc97918552.php"></script>
               <form method="post" action="file.php?id=ef730d6313cae2613bf03d9901a9fd66" onsubmit="download_link();">
                 <input type="hidden" value="1" name="REG"><input type="hidden" name="OK" value="1">
                 <input type="hidden" name="hasz" value="ef730d6313cae2613bf03d9901a9fd66">
                 <input type="hidden" name="id" value="ef730d6313cae2613bf03d9901a9fd66">
                 <input type="hidden" name="name" value="Panic! At The Disco - Always.flac">
                 <input type="hidden" name="mime" value="audio/x-flac">
                 <input type="hidden" name="k" value="b4.hostuje.info">
                 <input type="hidden" name="filea" id="filea" value="1">
                 <button type="submit" id="pobierz">Download .flac<br /><i class="fa fa-download"></i> (18 MB)</button>
               </form>""",
        )
        assertEquals("ef730d6313cae2613bf03d9901a9fd66", form.fileId)
        assertEquals("1", form.fields["REG"])
        assertEquals("1", form.fields["OK"])
        assertEquals("ef730d6313cae2613bf03d9901a9fd66", form.fields["hasz"])
        assertEquals("Panic! At The Disco - Always.flac", form.fields["name"])
        assertEquals("audio/x-flac", form.fields["mime"])
        assertEquals("b4.hostuje.info", form.fields["k"])
        assertEquals("1", form.fields["filea"])
        assertEquals("cfbc434f72bc18b5f85bc0fc97918552.php", form.preloadScriptSrc)
        assertEquals(18_000_000, form.sizeBytes)
    }

    @Test
    fun `the preload script holds the warm-up image`() {
        // Respuesta real de cfbc434f72bc18b5f85bc0fc97918552.php (recortada)
        val js = """var Imgi = new Array(); var Bledy = 0;
            function I2e67a515cc1a203038964f980d32b72e(url) {if (document.images) {var i = Imgi.length;Imgi[i] = new Image();Imgi[i].onerror = preloadOnError;Imgi[i].src = url;}}
            I2e67a515cc1a203038964f980d32b72e('Ic30f3ec6eedc55dc58e0827eff3b64a5.php?i=Ic30f3ec6eedc55dc58e0827eff3b64a5');"""
        assertEquals("Ic30f3ec6eedc55dc58e0827eff3b64a5.php?i=Ic30f3ec6eedc55dc58e0827eff3b64a5", parsePreloadUrl(js))
    }

    @Test
    fun `reads the flac metadata hostuje shows`() {
        // Bloque real "Audio Flac extra info" de la página de hostuje (ISO-8859-2)
        val meta = parseFlacMeta(
            """<b>Opis pliku:</b> Panic! At The Disco - Always.flac, <b>Typ pliku:</b> audio/x-flac
               <br><br><!-- flac-info --><b>Audio Flac extra info:</b><br> Artysta: Panic! At The Disco, Tytuł: Always
               <br>Częstotliwość próbkowania: 44100 Hz, Kanały: 2, Bits per sample: 24
               <br>Album: Viva Las Vengeance z roku 2022, gatunek: Pop, Rock, Alternatif et Indé, ścieżka: 32""",
        )!!
        assertEquals("Panic! At The Disco", meta.artist)
        assertEquals("Always", meta.title)
        assertEquals(44_100, meta.sampleRateHz)
        assertEquals(2, meta.channels)
        assertEquals(24, meta.bitsPerSample)
        assertEquals("Viva Las Vengeance", meta.album)
        assertEquals(2_022, meta.year)
        assertEquals("Pop, Rock, Alternatif et Indé", meta.genre)
        assertEquals(32, meta.trackNumber)
        assertNull(parseFlacMeta("<html>sin metadatos</html>"))
    }

    @Test
    fun `extracts the hostuje file id from the redirect chain`() {
        val finalUrl = "https://hostuje.net/file.php?id=ef730d6313cae2613bf03d9901a9fd66"
        assertEquals("ef730d6313cae2613bf03d9901a9fd66", hostujeFileId(finalUrl))
    }

    @Test
    fun `reads the direct file name from content disposition`() {
        val header = """attachment; filename="Panic_ At The Disco - Always.flac""""
        assertEquals("Panic_ At The Disco - Always.flac", parseDispositionFilename(header))
        assertNull(parseDispositionFilename(null))
    }

    @Test
    fun `the real flac header says 16 bit 44,1 kHz`() {
        // Primeros 42 bytes del FLAC "Panic! At The Disco - Always" descargado de hostuje.
        val hex = "664c614300000022100010000008a70035e30ac442f000676530b8027a16eb1e0790b87cde706f3a161e"
        val bytes = hex.chunked(2).map { it.toInt(16).toByte() }.toByteArray()
        assertEquals(FlacMusicFinderProvider.FlacInfo(44_100, 2, 16, 6_776_112), flacInfo(bytes))
        assertNull(flacInfo(ByteArray(42)))
    }

    @Test
    fun `durations come from the streaminfo`() {
        assertEquals(153_653L, durationMs(6_776_112, 44_100)) // Panic! At The Disco - Always
        assertEquals(180_470L, durationMs(8_662_577, 48_000)) // el FLAC 24 bit de Korok Forest
        assertEquals(0L, durationMs(100, 0))
    }

    @Test
    fun `sizes like 18 MB become bytes`() {
        assertEquals(18_000_000, parseSize("18 MB"))
        assertEquals(8_900_000, parseSize("8.9 MB"))
        assertEquals(720_000, parseSize("720 KB"))
        assertEquals(0L, parseSize(null))
        assertEquals(0L, parseSize("tamaño raro"))
    }
}
