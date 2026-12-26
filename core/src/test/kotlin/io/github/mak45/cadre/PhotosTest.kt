package io.github.mak45.cadre

import io.github.mak45.cadre.photos.JpegCheck
import io.github.mak45.cadre.photos.PhotoFit
import io.github.mak45.cadre.photos.PhotoIndex
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class PhotosTest {
    @get:Rule
    val card = TemporaryFolder()

    @Test
    fun `seules les vraies photos sont retenues, rangees par dossier et par nom`() {
        add(
            "b.JPG", "A.jpg", "notes.txt", "film.mp4", "._A.jpg", ".cache/x.jpg", "Android/data/y.jpg", "LOST.DIR/z.png",
            "Vacances/2024/plage.jpeg", "Vacances/zoo.webp", "iphone.HEIC",
        )
        val index = PhotoIndex.scan(card.root, readsHeif = false)
        assertEquals(
            listOf("A.jpg", "b.JPG", "Vacances/zoo.webp", "Vacances/2024/plage.jpeg"),
            (0 until index.size).map { index.file(it).relativeTo(card.root).path },
        )
        assertEquals("les HEIC ignorés sont comptés pour prévenir l'utilisateur", 1, index.unreadable)
        assertEquals(5, PhotoIndex.scan(card.root, readsHeif = true).size)
        assertEquals(listOf("Vacances", "Vacances/2024"), index.folderNames(card.root))
    }

    @Test
    fun `on peut se limiter a un dossier`() {
        add("a.jpg", "Noel/1.jpg", "Noel/soir/2.jpg", "Noel 2/3.jpg")
        val index = PhotoIndex.scan(card.root, readsHeif = false)
        val names = index.order(card.root, "Noel", shuffle = false, seed = 0).map { index.file(it).name }
        assertEquals(listOf("1.jpg", "2.jpg"), names)
        assertEquals(4, index.order(card.root, "", shuffle = false, seed = 0).size)
        assertEquals(0, index.order(card.root, "Absent", shuffle = false, seed = 0).size)
        assertTrue(index.hasPhotosIn(card.root, "Noel/soir"))
        assertFalse(index.hasPhotosIn(card.root, "Absent"))
    }

    @Test
    fun `l'ordre aleatoire montre chaque photo une fois`() {
        add(*Array(40) { "$it.jpg" })
        val index = PhotoIndex.scan(card.root, readsHeif = false)
        val shuffled = index.order(card.root, "", shuffle = true, seed = 7)
        assertEquals((0 until 40).toList(), shuffled.sorted())
        assertFalse(shuffled.toList() == shuffled.sorted())
    }

    @Test
    fun `une carte absente donne une liste vide`() {
        assertEquals(0, PhotoIndex.scan(File(card.root, "absente"), readsHeif = false).size)
    }

    @Test
    fun `une photo coupee pendant la copie est reconnue`() {
        val header = bytes(0xFF, 0xD8, 0xFF, 0xE1, 0, 8, 0xFF, 0xD8, 1, 2, 0xFF, 0xD9) // avec une miniature
        val scan = bytes(0xFF, 0xDA, 0, 4, 1, 2, 9, 0xFF, 0, 9, 0xFF, 0xD0, 9)
        val end = bytes(0xFF, 0xD9)
        fun truncated(content: ByteArray) = JpegCheck.isTruncated(card.newFile().apply { writeBytes(content) })
        assertFalse(truncated(header + scan + end))
        assertFalse("vidéo d'une photo animée ajoutée après l'image", truncated(header + scan + end + ByteArray(100_000) { 7 }))
        assertTrue("coupée dans l'image", truncated(header + scan))
        assertTrue("coupée juste après un FF", truncated(header + scan + bytes(0xFF)))
        assertTrue("coupée dans l'en-tête", truncated(header.copyOf(9)))
        assertFalse("un PNG n'est pas concerné", truncated(bytes(0x89, 0x50, 0x4E, 0x47, 1, 2, 3)))
        assertFalse(truncated(ByteArray(0)))
    }

    @Test
    fun `une photo n'est jamais decodee beaucoup plus grande que l'ecran`() {
        for ((w, h) in listOf(4000 to 3000, 3000 to 4000, 8000 to 6000, 12000 to 9000, 1920 to 1080, 640 to 480)) {
            val scale = PhotoFit.scale("cover", w, h, 1280, 800)
            val sample = PhotoFit.sampleSize(scale)
            assertTrue("$w×$h reste net", sample == 1 || w / sample >= w * scale - 1 && h / sample >= h * scale - 1)
            assertTrue("$w×$h : moins du double", sample == 1 || w / sample < w * scale * 2)
        }
        val phonePhoto = PhotoFit.scale("cover", 4000, 3000, 1280, 800)
        assertEquals("une photo de 12 Mpx est réduite dès le décodage", 2, PhotoFit.sampleSize(phonePhoto))
    }

    @Test
    fun `le cadrage automatique remplit l'ecran sans massacrer les portraits`() {
        fun gaps(w: Int, h: Int) = PhotoFit.leavesGaps(PhotoFit.scale("auto", w, h, 1280, 800), w, h, 1280, 800)
        assertFalse("4:3 en paysage", gaps(4000, 3000))
        assertFalse("16:9", gaps(1920, 1080))
        assertTrue("portrait", gaps(3000, 4000))
        assertTrue("panorama", gaps(8000, 2000))
    }

    private fun add(vararg paths: String) = paths.forEach {
        File(card.root, it).apply { parentFile.mkdirs(); writeText("x") }
    }

    private fun bytes(vararg values: Int) = ByteArray(values.size) { values[it].toByte() }
}
