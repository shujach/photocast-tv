package com.photocast.tv

import com.photocast.tv.data.db.CachedPhotoEntity
import com.photocast.tv.data.db.PlayMode
import com.photocast.tv.data.local.ImageExtensions
import com.photocast.tv.data.photos.SlideshowEngine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class SlideshowEngineTest {

    private fun makePhoto(sourceId: Long, folder: String, name: String): CachedPhotoEntity {
        return CachedPhotoEntity(
            sourceId = sourceId,
            folderKey = folder,
            folderDisplayName = folder.substringAfterLast('/'),
            uriOrPath = "file:///$folder/$name",
            fileName = name
        )
    }

    @Test
    fun `random mix gives small folder fair representation against huge folder`() {
        val hugeFolder = (1..500).map { makePhoto(1, "Huge", "img_$it.jpg") }
        val smallFolder = (1..10).map { makePhoto(2, "Small", "pic_$it.jpg") }
        val engine = SlideshowEngine(Random(42))
        engine.updateLibrary(hugeFolder + smallFolder, PlayMode.RANDOM_MIX)

        var smallCount = 0
        val draws = 100
        repeat(draws) {
            val picked = engine.next()
            assertNotNull(picked)
            if (picked!!.folderKey == "Small") smallCount++
        }

        // With 2 folders weighted equally (~50/50), small folder should appear many times (not ~2%).
        assertTrue("Expected small folder >= 25 times, got $smallCount", smallCount >= 25)
    }

    @Test
    fun `shuffle plays every photo once before repeating`() {
        val photos = (1..25).map { makePhoto(1, "FolderA", "p_$it.jpg") }
        val engine = SlideshowEngine(Random(7))
        engine.updateLibrary(photos, PlayMode.SHUFFLE)

        val firstPass = (1..25).map { engine.next()!!.uriOrPath }.toSet()
        assertEquals(25, firstPass.size)
    }

    @Test
    fun `sequential iterates folder by folder in sorted order`() {
        val photos = listOf(
            makePhoto(1, "B_Folder", "2.jpg"),
            makePhoto(1, "A_Folder", "2.jpg"),
            makePhoto(1, "A_Folder", "1.jpg"),
            makePhoto(1, "B_Folder", "1.jpg")
        )
        val seqEngine = SlideshowEngine()
        seqEngine.updateLibrary(photos, PlayMode.SEQUENTIAL)
        val result = (1..4).map {
            val item = seqEngine.next()!!
            "${item.folderKey}/${item.fileName}"
        }
        assertEquals(
            listOf("A_Folder/1.jpg", "A_Folder/2.jpg", "B_Folder/1.jpg", "B_Folder/2.jpg"),
            result
        )
    }

    @Test
    fun `previous and next navigate history accurately`() {
        val photos = (1..5).map { makePhoto(1, "Trip", "img_$it.jpg") }
        val engine = SlideshowEngine(Random(12))
        engine.updateLibrary(photos, PlayMode.SEQUENTIAL)

        val p1 = engine.next()!!
        val p2 = engine.next()!!
        val p3 = engine.next()!!
        assertEquals(p2.uriOrPath, engine.previous()!!.uriOrPath)
        assertEquals(p1.uriOrPath, engine.previous()!!.uriOrPath)
        assertEquals(p2.uriOrPath, engine.next()!!.uriOrPath)
        assertEquals(p3.uriOrPath, engine.next()!!.uriOrPath)
    }

    @Test
    fun `random mix spreads folders without back-to-back repeats and favors large folders mildly`() {
        val photos = mutableListOf<CachedPhotoEntity>()
        photos += (1..700).map { makePhoto(1, "BigAlbum", "big_$it.jpg") }
        for (f in 1..20) {
            photos += (1..10).map { makePhoto(2, "Small_$f", "s_${f}_$it.jpg") }
        }
        val engine = SlideshowEngine(Random(99))
        engine.updateLibrary(photos, PlayMode.RANDOM_MIX)

        var prevFolder: String? = null
        val seenFolders = mutableSetOf<String>()
        var bigCount = 0
        val draws = 23 // 1 full weighted cycle (20*1 + 1*3 = 23)
        repeat(draws) {
            val pic = engine.next()!!
            assertTrue("Folder ${pic.folderKey} repeated back-to-back!", pic.folderKey != prevFolder)
            prevFolder = pic.folderKey
            seenFolders.add(pic.folderKey)
            if (pic.folderKey == "BigAlbum") bigCount++
        }
        assertEquals("Expected all 21 folders within one weighted cycle", 21, seenFolders.size)
        assertTrue("Expected BigAlbum (600+) 2..4 times, got $bigCount", bigCount in 2..4)
    }

    @Test
    fun `small icon and thumbnail filtering excludes tiny images`() {
        val minBytes = 40L * 1024L
        assertFalse(ImageExtensions.shouldIncludeImage("icon.png", 8_000L, minBytes))
        assertFalse(ImageExtensions.shouldIncludeImage("Folder.jpg", 75_000L, minBytes))
        assertFalse(ImageExtensions.shouldIncludeImage("AlbumArtSmall.jpg", 55_000L, minBytes))
        assertTrue(ImageExtensions.shouldIncludeImage("vacation.jpg", 120_000L, minBytes))
        assertTrue(ImageExtensions.shouldIncludeImage("small_icon.png", 4_000L, 0L))

        assertTrue(ImageExtensions.isTinyRenderedImage(128, 128, filterEnabled = true))
        assertFalse(ImageExtensions.isTinyRenderedImage(800, 600, filterEnabled = true))
        assertFalse(ImageExtensions.isTinyRenderedImage(128, 128, filterEnabled = false))
    }

    @Test
    fun `skipping unshown photos keeps previous pointing to exact last displayed photo`() {
        val photos = (1..5).map { makePhoto(1, "Album", "p_$it.jpg") }
        val engine = SlideshowEngine(Random(3))
        engine.updateLibrary(photos, PlayMode.SEQUENTIAL)

        val shown1 = engine.next()!!       // p_1 (shown)
        engine.next()                      // p_2 (suppose skipped/unshown)
        engine.markCurrentSkippedAndNext() // p_3 (suppose skipped/unshown)
        val shown2 = engine.markCurrentSkippedAndNext()!! // p_4 (shown)

        assertEquals("Album/p_1.jpg", "${shown1.folderKey}/${shown1.fileName}")
        assertEquals("Album/p_4.jpg", "${shown2.folderKey}/${shown2.fileName}")
        // 1 click Back must go straight back to p_1 (not p_3 or p_2!)
        val backOne = engine.previous()!!
        assertEquals(shown1.uriOrPath, backOne.uriOrPath)
    }

    @Test
    fun `dropping broken upcoming during preload advances cleanly without touching backStack`() {
        val photos = (1..4).map { makePhoto(1, "Album", "p_$it.jpg") }
        val engine = SlideshowEngine(Random(1))
        engine.updateLibrary(photos, PlayMode.SEQUENTIAL)

        val first = engine.next()!!                         // p_1
        assertEquals("p_2.jpg", engine.peekUpcoming()!!.fileName)
        val afterDrop = engine.dropQueuedUpcomingAndPeekNext()!!
        assertEquals("p_3.jpg", afterDrop.fileName)
        val nextShown = engine.next()!!
        assertEquals("p_3.jpg", nextShown.fileName)
        assertEquals(first.uriOrPath, engine.previous()!!.uriOrPath)
    }
}
