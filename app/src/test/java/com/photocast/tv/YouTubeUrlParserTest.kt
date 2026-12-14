package com.photocast.tv

import com.photocast.tv.data.music.YouTubeUrlParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class YouTubeUrlParserTest {

    @Test
    fun `parses standard watch URL`() {
        val res = YouTubeUrlParser.parse("https://www.youtube.com/watch?v=jfKfPfyJRdk")
        assertNotNull(res)
        assertEquals("jfKfPfyJRdk", res!!.videoId)
        assertFalse(res.isPlaylist)
    }

    @Test
    fun `parses short youtu be URL`() {
        val res = YouTubeUrlParser.parse("https://youtu.be/DSGyEsJ17cI?si=abc123")
        assertNotNull(res)
        assertEquals("DSGyEsJ17cI", res!!.videoId)
        assertFalse(res.isPlaylist)
    }

    @Test
    fun `parses playlist URL`() {
        val res = YouTubeUrlParser.parse("https://www.youtube.com/playlist?list=PL1234567890ABCDEF")
        assertNotNull(res)
        assertEquals("PL1234567890ABCDEF", res!!.playlistId)
        assertTrue(res.isPlaylist)
    }

    @Test
    fun `rejects non youtube URL`() {
        assertNull(YouTubeUrlParser.parse("https://example.com/watch?v=12345678901"))
    }
}
