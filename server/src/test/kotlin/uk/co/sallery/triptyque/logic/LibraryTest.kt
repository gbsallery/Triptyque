package uk.co.sallery.triptyque.logic

import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpStatusCode
import kotlinx.coroutines.test.runTest
import uk.co.sallery.triptyque.dao.CredentialStore
import uk.co.sallery.triptyque.dao.CachedLibraryItem
import uk.co.sallery.triptyque.dao.LibrarySnapshot
import uk.co.sallery.triptyque.dao.LibraryStore
import uk.co.sallery.triptyque.models.LibraryItem
import uk.co.sallery.triptyque.dao.ThumbnailStore
import uk.co.sallery.triptyque.meural.FakeCloud
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import javax.imageio.ImageIO
import kotlin.io.path.createTempDirectory
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class LibraryTest {
    private val dir = createTempDirectory("triptyque-library")
    private val cloud = FakeCloud()
    private val credentials = CredentialStore(dir)
    private val devices = Devices(cloud.meural(), cloud.netgear(), credentials, cloud.clock)

    /** Serves a 1200×800 PNG for any image URL, counting downloads. */
    private var downloads = 0
    private val images = MockEngine {
        downloads++
        val png = ByteArrayOutputStream().also { ImageIO.write(BufferedImage(1200, 800, BufferedImage.TYPE_INT_RGB), "png", it) }
        respond(png.toByteArray(), HttpStatusCode.OK)
    }

    private suspend fun signIn() {
        devices.connect(cloud.email, cloud.password)
    }

    private fun kotlinx.coroutines.CoroutineScope.library() =
        Library(devices, LibraryStore(dir), ThumbnailStore(dir), ThumbnailMaker(images), this, cloud.clock)

    @Test
    fun `gathers uploads, galleries and canvas galleries without duplicates`() = runTest {
        signIn()
        val library = library()

        library.refresh().join()

        val view = library.view()
        assertEquals("ready", view.status)
        assertEquals(listOf(1L, 2L, 3L, 4L, 5L), view.items.map { it.id })
        val harbour = view.items.first { it.id == 2L }
        assertEquals(listOf("Your uploads", "Holidays"), harbour.collections)
        val degas = view.items.first { it.id == 5L }
        assertEquals("Edgar Degas", degas.artist)
        assertEquals(listOf("Meural Sampler"), degas.collections)
        assertNull(view.items.first().artist, "\"None\" is treated as missing")
    }

    @Test
    fun `the listing is cached on disk and reused`() = runTest {
        signIn()
        library().refresh().join()
        val requestsAfterFirst = cloud.libraryPageRequests

        val again = library().view()

        assertEquals("ready", again.status)
        assertEquals(5, again.items.size)
        assertEquals(requestsAfterFirst, cloud.libraryPageRequests, "a fresh cache needs no Meural calls")
    }

    @Test
    fun `a first view starts a refresh`() = runTest {
        signIn()
        val library = library()

        val first = library.view()
        assertEquals("refreshing", first.status)

        library.refresh().join() // returns the refresh already running, rather than starting another
        assertEquals(5, library.view().items.size)
        assertEquals(2, cloud.libraryPageRequests, "only one refresh ran")
    }

    @Test
    fun `a failed refresh is reported`() = runTest {
        val library = library() // not signed in

        library.refresh().join()

        val view = library.view()
        assertEquals("failed", view.status)
        assertEquals("No Meural account is connected", view.error)
    }

    @Test
    fun `thumbnails are small JPEGs, made once and then served from disk`() = runTest {
        signIn()
        val library = library()
        library.refresh().join()

        val jpeg = assertNotNull(library.thumbnail(1))
        val image = ImageIO.read(jpeg.inputStream())
        assertEquals(320, image.width)
        assertEquals(213, image.height)
        assertTrue(jpeg[0] == 0xFF.toByte() && jpeg[1] == 0xD8.toByte(), "JPEG magic number")

        library.thumbnail(1)
        assertEquals(1, downloads)
    }

    @Test
    fun `an item's metadata comes from the cache, and the overview covers the library`() = runTest {
        signIn()
        val library = library()
        library.refresh().join()
        val lookupsBefore = cloud.itemLookups.size

        val degas = assertNotNull(library.detail(5))
        val fields = degas.metadata.associate { it.key to it.values }
        assertEquals(listOf("Meural Sampler"), fields["collections"])
        assertEquals(listOf("Painting", "Impressionism"), fields["categoryNames"])
        assertEquals(null, fields["image"], "image links aren't metadata")
        assertEquals(null, fields["medium"], "empty fields are left out")
        assertEquals(lookupsBefore, cloud.itemLookups.size, "no Meural call needed")
        assertNull(library.detail(999))

        val overview = library.metadata()
        assertEquals(5, overview.items)
        val categories = overview.fields.first { it.key == "categoryNames" }
        assertEquals(1, categories.items)
        assertEquals(5, overview.fields.first { it.key == "name" }.items)
    }

    @Test
    fun `an older cache without metadata asks Meural`() = runTest {
        signIn()
        LibraryStore(dir).save(
            LibrarySnapshot(
                cloud.clock.instant().epochSecond,
                listOf(CachedLibraryItem(LibraryItem(7, "Old", null, null, "image", null, listOf("Your uploads")), null)),
            ),
        )

        val detail = assertNotNull(library().detail(7))

        assertEquals(listOf(7L), cloud.itemLookups)
        assertTrue(detail.metadata.any { it.key == "author" })
    }
}
