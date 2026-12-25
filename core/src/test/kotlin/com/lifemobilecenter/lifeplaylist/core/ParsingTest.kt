package com.lifemobilecenter.lifeplaylist.core

import org.junit.Assert.*
import org.junit.Test

class ParsingTest {
    private val pl = "PLrAXtmErZgOeiKm4sgNOknGvNjby9efdf"

    @Test fun youTubePlaylistLinks() {
        listOf(
            "https://www.youtube.com/playlist?list=$pl",
            "https://m.youtube.com/watch?v=abc&list=$pl&index=2",
            "https://youtu.be/abc?si=x&list=$pl",
            "https://music.youtube.com/playlist?list=$pl",
            "youtube.com/playlist?list=$pl",
            "My playlist https://youtube.com/playlist?list=$pl",
            pl,
        ).forEach { assertEquals(it, ParsedLink.YouTubePlaylist(pl), LinkParser.parse(it)) }
    }

    @Test fun rejectedLinks() {
        listOf("", "hello world", "https://youtube.com/watch?v=abc", "https://youtube.com/playlist?list=WL",
            "https://youtube.com/watch?v=a&list=RDabcdefghijk", "https://r1.googlevideo.com/videoplayback?x=1",
            "https://youtube.com/playlist?list=../../etc/passwd")
            .forEach { assertTrue(it, LinkParser.parse(it) is ParsedLink.Invalid) }
    }

    @Test fun otherSources() {
        assertEquals(ParsedLink.ArchiveItem("BigBuckBunny_124"), LinkParser.parse("https://archive.org/details/BigBuckBunny_124"))
        assertEquals(ParsedLink.DirectMedia("https://example.com/a.mp4"), LinkParser.parse("http://example.com/a.mp4"))
        assertTrue(LinkParser.parse("https://archive.org/download/x1/a.mp4") is ParsedLink.DirectMedia)
        assertTrue(LinkParser.parse("https://example.com/feed.xml") is ParsedLink.FeedOrMedia)
    }

    @Test fun policyIsNotFooledByLookalikes() {
        assertNotNull(SourcePolicy.blockedReason("https://rr3---sn.googlevideo.com/x"))
        assertNotNull(SourcePolicy.blockedReason("https://YOUTUBE.com./x"))
        assertNotNull(SourcePolicy.blockedReason("http://example.com/a.mp4"))
        assertNotNull(SourcePolicy.blockedReason("file:///etc/passwd"))
        assertNull(SourcePolicy.blockedReason("https://notyoutube.com/a.mp4"))
    }

    @Test fun durations() {
        assertEquals(3723L, Formats.parseIsoDuration("PT1H2M3S"))
        assertEquals(0L, Formats.parseIsoDuration("P0D"))
        assertNull(Formats.parseIsoDuration("junk"))
        assertEquals(596L, Formats.parseClockDuration("596.5"))
        assertEquals(3723L, Formats.parseClockDuration("1:02:03"))
        assertNull(Formats.parseClockDuration("NaN"))
        assertEquals("1:02:03", Formats.duration(3723))
        assertEquals("1.5 MB", Formats.bytes(1_572_864))
    }

    @Test fun fileNames() {
        assertEquals("a b c (720p MP4).mp4", FileNames.build("a/b:c", "720p MP4", "video/mp4"))
        assertEquals("video", FileNames.safe("???"))
        assertEquals("etc passwd", FileNames.safe("../etc/passwd"))
        assertTrue(FileNames.safe("زندگی پلے لسٹ".repeat(40)).toByteArray().size <= 150)
        assertFalse(FileNames.safe("😀".repeat(80)).last().isHighSurrogate())
    }

    // Shape and values copied from archive.org/metadata/BigBuckBunny_124.
    private fun bunny(license: String) = """{"metadata":{"title":"Big Buck Bunny","mediatype":"movies"$license},"files":[
      {"name":"Content/bbb surround.avi","source":"derivative","original":"bbb.torrent","format":"Cinepack","size":"332243668","length":"596.46","height":"720"},
      {"name":"Content/bbb surround.mp4","source":"derivative","original":"Content/bbb surround.avi","format":"h.264","size":"61878609","length":"596.5","height":"360"},
      {"name":"Content/bbb surround.ogv","source":"derivative","original":"Content/bbb surround.avi","height":"300"},
      {"name":"x_meta.xml","source":"original","format":"Metadata"},{"name":"bbb.torrent","source":"original"}]}"""

    @Test fun archiveItem() {
        val c = ArchiveClient(HttpClient())
        val p = c.parse("BigBuckBunny_124", bunny(""","licenseurl":"http://creativecommons.org/licenses/by/3.0/""""))
        assertEquals("CC BY 3.0", p.license)
        val item = p.items.single()
        assertEquals("Big Buck Bunny", item.title)
        assertEquals(596L, item.durationSec)
        assertEquals("https://archive.org/download/BigBuckBunny_124/Content/bbb%20surround.mp4", item.variants.single().url)
        assertEquals("360p MP4", item.variants.single().label)
    }

    @Test fun archiveWithoutOpenLicenceIsBlocked() {
        val c = ArchiveClient(HttpClient())
        for (l in listOf("", ""","licenseurl":"https://evil.com/creativecommons.org/"""")) {
            val item = c.parse("x", bunny(l)).items.single()
            assertTrue(item.variants.isEmpty()); assertNotNull(item.blockedReason)
        }
    }

    @Test fun archiveNaturalOrder() {
        assertEquals(listOf("p1", "p2", "p10"), listOf("p10", "p2", "p1").sortedWith(ArchiveClient::naturalCompare))
    }

    @Test fun feed() {
        val p = FeedClient(HttpClient()).parse("https://e.com/rss", """<?xml version="1.0"?>
          <rss xmlns:itunes="http://www.itunes.com/dtds/podcast-1.0.dtd"><channel><title>My Show</title>
          <itunes:author>Ali</itunes:author><itunes:image href="https://e.com/i.jpg"/>
          <item><title>One &amp; Two</title><guid>1</guid><itunes:duration>12:30</itunes:duration>
            <enclosure url="http://e.com/1.mp3" type="audio/mpeg" length="5000000"/></item>
          <item><title>Text only</title></item>
          <item><title>YT</title><enclosure url="https://www.youtube.com/x.mp4" type="video/mp4"/></item>
          </channel></rss>""")
        val e = p.items.single()
        assertEquals("One & Two", e.title); assertEquals(750L, e.durationSec)
        assertEquals("https://e.com/1.mp3", e.variants.single().url); assertTrue(e.variants.single().isAudio)
    }

    @Test fun badFeeds() {
        for (x in listOf("<html></html>", "nope", "<!DOCTYPE r [<!ENTITY a SYSTEM 'file:///etc/passwd'>]><rss><channel/></rss>"))
            assertThrows(UserFacingException::class.java) { FeedClient(HttpClient()).parse("https://e.com", x) }
    }

    @Test fun qualityPicking() {
        fun v(h: Int?, mime: String = "video/mp4", a: Boolean = false) = MediaVariant("$h", "u$h$mime", mime, null, a, h)
        val all = listOf(v(1080), v(720), v(720, "video/webm"), v(360), v(null, "audio/ogg", true), v(null, "audio/mpeg", true))
        assertEquals(1080, VariantPicker.pick(all, QualityChoice.BEST)!!.height)
        VariantPicker.pick(all, QualityChoice.P720)!!.let { assertEquals(720, it.height); assertEquals("video/mp4", it.mime) }
        assertEquals("audio/mpeg", VariantPicker.pick(all, QualityChoice.AUDIO)!!.mime)
        assertEquals(1080, VariantPicker.pick(listOf(v(1080)), QualityChoice.P480)!!.height)
        assertNull(VariantPicker.pick(listOf(v(720)), QualityChoice.AUDIO))
        assertEquals("audio/mpeg", VariantPicker.pick(listOf(v(null, "audio/mpeg", true)), QualityChoice.P720)!!.mime)
    }

    @Test fun variantsSurviveStorage() {
        val list = listOf(MediaVariant("720p \"HD\"", "https://e.com/a?b=1&c=2", "video/mp4", 5_000_000_000, false, 720), MediaVariant("A", "u", "audio/mpeg", null, true))
        assertEquals(list, VariantCodec.decode(VariantCodec.encode(list)))
        assertTrue(VariantCodec.decode("broken").isEmpty())
    }
}
