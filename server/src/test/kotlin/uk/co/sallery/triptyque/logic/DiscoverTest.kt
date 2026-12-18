package uk.co.sallery.triptyque.logic

import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpStatusCode
import kotlinx.coroutines.test.runTest
import uk.co.sallery.triptyque.dao.CredentialStore
import uk.co.sallery.triptyque.dao.DiscoverStore
import uk.co.sallery.triptyque.dao.ThumbnailStore
import uk.co.sallery.triptyque.meural.FakeCloud
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import javax.imageio.ImageIO
import kotlin.io.path.createTempDirectory
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull

class DiscoverTest {
    private val dir = createTempDirectory("triptyque-discover")
    private val cloud = FakeCloud()
    private val devices = Devices(cloud.meural(), cloud.netgear(), CredentialStore(dir), cloud.clock)
    private val downloads = mutableListOf<String>()
    private val images = MockEngine { request ->
        downloads += request.url.toString()
        val png = ByteArrayOutputStream().also { ImageIO.write(BufferedImage(800, 600, BufferedImage.TYPE_INT_RGB), "png", it) }
        respond(png.toByteArray(), HttpStatusCode.OK)
    }

    private fun kotlinx.coroutines.CoroutineScope.discover() = Discover(
        devices,
        DiscoverStore(dir),
        ThumbnailStore(dir, "covers"),
        ThumbnailStore(dir),
        ThumbnailMaker(images),
        this,
        cloud.clock,
    )

    @Test
    fun `the catalogue gathers featured, groups, categories and channels, with each playlist once`() = runTest {
        devices.connect(cloud.email, cloud.password)
        val discover = discover()

        discover.refresh().join()

        val view = discover.view()
        assertEquals("ready", view.status)
        val catalogue = assertNotNull(view.catalogue)
        assertEquals(listOf(301L), catalogue.featured, "only playlist posts are featured")
        assertEquals(listOf("Museums", "Color"), catalogue.groups.map { it.name })
        assertEquals(listOf(301L, 302L, 303L), catalogue.groups[0].categories.single().playlistIds, "all pages")
        assertEquals(listOf("Cool Blues", "Louvre, Paris, France"), catalogue.groups[1].categories.map { it.name })
        assertEquals(listOf(305L), catalogue.channels.single().playlistIds)
        assertEquals(listOf(301L, 302L, 303L, 304L, 305L), catalogue.playlists.map { it.id }.sorted())
        assertEquals("About Hopper: Sea and Shore", catalogue.playlists.first { it.id == 301L }.description)
    }

    @Test
    fun `the catalogue is kept on disk and reused`() = runTest {
        devices.connect(cloud.email, cloud.password)
        discover().refresh().join()

        val again = discover().view()

        assertEquals("ready", again.status)
        assertEquals(5, again.catalogue!!.playlists.size)
    }

    @Test
    fun `a playlist's items are fetched once and then served from disk`() = runTest {
        devices.connect(cloud.email, cloud.password)

        val first = discover().playlist(301)
        val second = discover().playlist(301)

        assertEquals("Hopper: Sea and Shore", first.playlist.name)
        assertEquals(listOf("Nighthawks", "Ground Swell"), first.items.map { it.title })
        assertEquals("Edward Hopper", first.items.first().artist)
        assertEquals(first, second)
        assertEquals(1, cloud.playlistItemRequests)
    }

    @Test
    fun `covers and artwork thumbnails are made once and cached`() = runTest {
        devices.connect(cloud.email, cloud.password)
        val discover = discover()
        discover.refresh().join()
        discover.playlist(301)

        assertNotNull(discover.cover(302))
        assertNotNull(discover.cover(302))
        assertNotNull(discover.thumbnail(31))
        assertNotNull(discover.thumbnail(31))

        assertEquals(listOf("https://img.test/covers/302.jpeg", "https://img.test/items/31.jpeg"), downloads)
    }

    @Test
    fun `a failing list is skipped rather than sinking the crawl`() = runTest {
        cloud.failingPaths += "/v1/categories/500/galleries"
        cloud.failingPaths += "/v1/feed"
        devices.connect(cloud.email, cloud.password)
        val discover = discover()

        discover.refresh().join()

        val catalogue = assertNotNull(discover.view().catalogue)
        assertEquals(emptyList(), catalogue.featured)
        assertEquals(emptyList(), catalogue.groups[1].categories.first { it.id == 500L }.playlistIds)
        assertEquals(listOf(301L, 302L, 303L), catalogue.groups[0].categories.single().playlistIds)
    }
}
