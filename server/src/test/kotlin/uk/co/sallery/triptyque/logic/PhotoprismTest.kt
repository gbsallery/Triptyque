package uk.co.sallery.triptyque.logic

import kotlinx.coroutines.test.runTest
import uk.co.sallery.triptyque.dao.PhotoprismStore
import uk.co.sallery.triptyque.photoprism.FakePhotoprism
import uk.co.sallery.triptyque.photoprism.PhotoprismClient
import uk.co.sallery.triptyque.photoprism.PhotoprismException
import java.nio.file.Files
import java.nio.file.attribute.PosixFilePermissions
import kotlin.io.path.createTempDirectory
import kotlin.io.path.readText
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PhotoprismTest {
    private val dir = createTempDirectory("triptyque-photoprism")
    private val server = FakePhotoprism()
    private fun photoprism() = Photoprism(PhotoprismStore(dir), PhotoprismClient(server.engine))

    @Test
    fun `connecting checks the app password and keeps it privately`() = runTest {
        val photoprism = photoprism()

        assertFailsWith<PhotoprismException> { photoprism.connect("photos.test", "wrong") }
        assertFalse(photoprism.status().connected)

        val status = photoprism.connect("photos.test/library/browse/", " app-pass ")

        assertEquals("http://photos.test", status.url)
        val file = dir.resolve("photoprism.json")
        assertTrue(file.readText().contains("app-pass"))
        assertEquals("rw-------", PosixFilePermissions.toString(Files.getPosixFilePermissions(file)))
        assertTrue(photoprism().status().connected, "kept on disk")
    }

    @Test
    fun `odd addresses are refused`() = runTest {
        assertFailsWith<PhotoprismException> { photoprism().connect("ftp://photos.test", "app-pass") }
        assertFailsWith<PhotoprismException> { photoprism().connect("http://", "app-pass") }
    }

    @Test
    fun `collections of every kind, without empty ones, kept for a few minutes`() = runTest {
        val photoprism = photoprism()
        photoprism.connect("http://photos.test", "app-pass")

        val collections = photoprism.collections()
        photoprism.collections()

        assertEquals(listOf("Albums", "Moments", "Places", "Calendar", "Folders"), collections.types.map { it.label })
        assertEquals(listOf("Holidays"), collections.types[0].albums.map { it.title })
        assertEquals("Yorkshire", collections.types[2].albums.single().title)
        assertEquals(listOf(1, 1, 1, 1), collections.types.drop(1).map { it.albums.size }, "moments, places, months and folders all show")
        assertNull(collections.types[1].albums.single().photoCount, "their size isn't known until opened")
        assertEquals(1 + 5, server.requests.count { it.startsWith("/api/v1/albums?") }, "one check on connecting, then each kind once")
    }

    @Test
    fun `an album's photos come in pages`() = runTest {
        val photoprism = photoprism()
        photoprism.connect("http://photos.test", "app-pass")

        val page = photoprism.album("aaaaaaaa01", 0)

        assertEquals("Holidays", page.album.title)
        assertEquals(listOf("image", "image", "video"), page.photos.map { it.type })
        assertEquals("feed0001", page.photos[0].hash)
        assertEquals("feed0002", page.photos[1].hash, "from the primary file when the photo itself doesn't say")
        assertNull(page.nextOffset)
        assertFailsWith<PhotoprismException> { photoprism.album("../config", 0) }
    }

    @Test
    fun `thumbnails use the server's preview token, and only plausible hashes are asked for`() = runTest {
        val photoprism = photoprism()
        photoprism.connect("http://photos.test", "app-pass")

        assertContentEquals(byteArrayOf(1, 2, 3), photoprism.thumbnail("feed0001"))
        assertNull(photoprism.thumbnail("../../etc"))
        assertNull(photoprism.thumbnail("feed0099"))
        assertEquals(1, server.requests.count { it.startsWith("/api/v1/config") })
    }

    @Test
    fun `a collection without a cover of its own uses its first photo`() = runTest {
        val photoprism = photoprism()
        photoprism.connect("http://photos.test", "app-pass")

        assertContentEquals(byteArrayOf(1, 2, 3), photoprism.cover("mmmmmmmm01"))
        photoprism.cover("mmmmmmmm01")

        assertEquals(1, server.requests.count { it.startsWith("/api/v1/photos?") && "s=mmmmmmmm01" in it }, "the first photo is looked up once")
        assertNull(photoprism.cover("../etc"))
    }

    @Test
    fun `browsing before connecting says so, and disconnecting forgets the password`() = runTest {
        val photoprism = photoprism()
        assertFailsWith<PhotoprismNotConnectedException> { photoprism.collections() }

        photoprism.connect("http://photos.test", "app-pass")
        photoprism.disconnect()

        assertFalse(Files.exists(dir.resolve("photoprism.json")))
    }
}
