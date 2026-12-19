package uk.co.sallery.triptyque.logic

import kotlinx.coroutines.test.runTest
import uk.co.sallery.triptyque.dao.CurationStore
import uk.co.sallery.triptyque.models.CuratedItem
import uk.co.sallery.triptyque.models.CurationSource
import uk.co.sallery.triptyque.models.LibraryItem
import uk.co.sallery.triptyque.models.SourceKind
import kotlin.io.path.createTempDirectory
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class CurationTest {
    private val dir = createTempDirectory("triptyque-curation")
    private var playlistFails = false
    private val library = listOf(
        LibraryItem(1, "Beach", null, null, "image", "landscape", listOf("Your uploads", "Holidays")),
        LibraryItem(2, "Tower", null, null, "image", "portrait", listOf("Holidays")),
        LibraryItem(3, "Cat", null, null, "image", "landscape", listOf("Your uploads")),
    )
    private val sources = CurationSources(
        libraryItems = { library },
        playlist = { id ->
            if (playlistFails) error("Meural timed out")
            listOf(CuratedItem("meural:${id * 10}", "Art $id", "Artist", "image", "portrait", "library/thumbs/${id * 10}", id * 10, ""))
        },
        meuralItem = { id -> CuratedItem("meural:$id", "Item $id", null, "image", null, "library/thumbs/$id", id, "") },
        photoprismAlbum = { uid -> listOf(CuratedItem("photoprism:$uid-1", "Snap", type = "image", orientation = "landscape", source = "")) },
    )
    private var rooms = emptyList<String>()
    private fun curation() = Curation(CurationStore(dir), sources, usedBy = { rooms })

    private val holidays = CurationSource(SourceKind.LIBRARY_COLLECTION, "Holidays", "Holidays")
    private val playlist = CurationSource(SourceKind.MEURAL_PLAYLIST, "7", "Hopper")
    private val photos = CurationSource(SourceKind.PHOTOPRISM_ALBUM, "albumxx01", "Barbados 2015")
    private val single = CurationSource(SourceKind.MEURAL_ITEM, "3", "Cat")

    @Test
    fun `a collection gathers its sources, and only Meural items can be played`() = runTest {
        val curation = curation()
        val mine = curation.create("Favourites")
        for (source in listOf(holidays, playlist, photos, single)) {
            curation.addSource(mine.id, source)
            curation.resolve(source)
        }

        val items = curation.items(mine.id).items

        assertEquals(listOf("meural:1", "meural:2", "meural:70", "photoprism:albumxx01-1", "meural:3"), items.map { it.key })
        assertEquals("Hopper", items.first { it.key == "meural:70" }.source)
        val summary = curation.collections().single()
        assertEquals(5, summary.itemCount)
        assertEquals(4, summary.playableCount, "the Photoprism photo isn't on Meural")
        assertEquals(listOf(1L, 2L, 70L, 3L), curation.playableItems().map { it.id })
    }

    @Test
    fun `left-out items aren't played from that collection, but still are from another`() = runTest {
        val curation = curation()
        val a = curation.create("A")
        val b = curation.create("B")
        curation.addSource(a.id, holidays)
        curation.addSource(b.id, holidays)

        curation.exclude(a.id, "meural:2", excluded = true)

        val tower = curation.playableItems().single { it.id == 2L }
        assertEquals(listOf(b.id), tower.collections)
        assertEquals(listOf("meural:2"), curation().collection(a.id).excluded, "kept on disk")

        curation.exclude(a.id, "meural:2", excluded = false)
        assertEquals(listOf(a.id, b.id), curation.playableItems().single { it.id == 2L }.collections)
    }

    @Test
    fun `a source that fails keeps what it last held, and says why`() = runTest {
        val curation = curation()
        val mine = curation.create("Art")
        curation.addSource(mine.id, playlist)
        curation.resolve(playlist)

        playlistFails = true
        curation.resolve(playlist)

        val summary = curation.collections().single()
        assertEquals(1, summary.itemCount)
        assertEquals(listOf("Hopper: Meural timed out"), summary.problems)
    }

    @Test
    fun `names must be given and unique, and a collection in a schedule can't be deleted`() = runTest {
        val curation = curation()
        val mine = curation.create("Art")
        assertFailsWith<CurationException> { curation.create(" art ") }
        assertFailsWith<CurationException> { curation.create("  ") }

        rooms = listOf("Dining Room")
        val refused = assertFailsWith<CurationException> { curation.delete(mine.id) }
        assertTrue(refused.message!!.contains("Dining Room"))

        rooms = emptyList()
        curation.delete(mine.id)
        assertEquals(emptyList(), curation.collections())
    }

    @Test
    fun `adding a source while waiting reads it, and nonsense sources are refused`() = runTest {
        val curation = curation()
        val mine = curation.create("Art")

        curation.addSource(mine.id, playlist, wait = true)

        assertEquals(listOf("meural:70"), curation.items(mine.id).items.map { it.key })
        assertFailsWith<CurationException> { curation.addSource(mine.id, CurationSource(SourceKind.MEURAL_PLAYLIST, "x", "X")) }
        assertFailsWith<CurationException> { curation.addSource(mine.id, CurationSource(SourceKind.PHOTOPRISM_ALBUM, "../a", "A")) }
    }

    @Test
    fun `a Library collection is carried over to one collection, made once`() = runTest {
        val curation = curation()

        val id = curation.forLibraryCollection("Holidays")

        assertEquals(id, curation.forLibraryCollection("Holidays"))
        assertEquals("Holidays", curation.collection(id).name)
        assertEquals(listOf(1L, 2L), curation.playableItems().map { it.id })
    }

    @Test
    fun `Photoprism photos play under ids of their own, which lead back to the photo`() = runTest {
        val withHashes = CurationSources(
            libraryItems = { library },
            playlist = { emptyList() },
            meuralItem = { error("unused") },
            photoprismAlbum = { uid ->
                listOf(CuratedItem("photoprism:${uid}p1", "Snap", type = "image", orientation = "landscape", source = "", photoHash = "feed0001", width = 4000, height = 3000))
            },
        )
        val curation = Curation(CurationStore(dir), withHashes)
        val mine = curation.create("Photos")
        curation.addSource(mine.id, photos, wait = true)

        val played = curation.playableItems().single()

        assertTrue(played.id < 0, "never a Meural id")
        assertEquals(played.id, Curation.photoId("photoprism:albumxx01p1"), "the same id every time")
        assertTrue(played.id > -(1L shl 53), "exact in the browser")
        assertEquals(PhotoToUpload("albumxx01p1", "feed0001", "Snap", 4000, 3000), curation.photo(played.id))
        assertEquals(1, curation.collections().single().playableCount)
        assertEquals(null, curation.photo(42))
    }

    @Test
    fun `Photoprism photos read before upload details were kept are read again`() = runTest {
        val old = CurationSources({ library }, { emptyList() }, { error("unused") }, photoprismAlbum = { uid ->
            listOf(CuratedItem("photoprism:${uid}p1", "Snap", thumb = "photoprism/previews/feed0001", source = ""))
        })
        val first = Curation(CurationStore(dir), old)
        val mine = first.create("Photos")
        first.addSource(mine.id, photos, wait = true)
        assertEquals(0, first.collections().single().playableCount)

        val now = CurationSources({ library }, { emptyList() }, { error("unused") }, photoprismAlbum = { uid ->
            listOf(CuratedItem("photoprism:${uid}p1", "Snap", thumb = "photoprism/previews/feed0001", source = "", photoHash = "feed0001"))
        })
        val restarted = Curation(CurationStore(dir), now)
        restarted.refresh(stale = true)

        assertEquals(1, restarted.collections().single().playableCount)
    }

    @Test
    fun `ticking a source gives it a collection of its own, once, and unticking takes it away unless scheduled`() = runTest {
        val curation = curation()
        curation.create("Hopper")
        val mixed = curation.create("Mixed")
        curation.addSource(mixed.id, playlist)
        curation.addSource(mixed.id, holidays)

        assertEquals(null, curation.curatedOnly(playlist), "a collection holding more than the playlist doesn't count")
        val own = curation.curate(playlist)
        assertEquals("Hopper (2)", own.name, "named after the playlist, without clashing")
        assertEquals(listOf(playlist), own.sources)
        assertEquals(own, curation.curate(playlist), "ticked twice, still one collection")
        assertEquals(own.id, curation.curatedOnly(playlist)?.id)

        rooms = listOf("Dining Room")
        assertFailsWith<CurationException> { curation.uncurate(playlist) }
        rooms = emptyList()
        curation.uncurate(playlist)
        assertEquals(null, curation.curatedOnly(playlist))
        assertEquals(listOf("Hopper", "Mixed"), curation.collections().map { it.collection.name }, "the others stay")
    }

    @Test
    fun `an SD card's videos play under ids of their own, only on its canvas`() = runTest {
        val withCard = CurationSources({ library }, { emptyList() }, { error("unused") }, { emptyList() }, sdCard = { deviceId ->
            listOf(CuratedItem("sdcard:$deviceId:2", "Silbury Hill", type = "video", source = "", sdCanvas = deviceId, sdKey = 2))
        })
        val curation = Curation(CurationStore(dir), withCard)
        val card = CurationSource(SourceKind.SD_CARD, "57042", "Middle's SD card")
        val own = curation.curate(card)
        curation.resolve(card)

        val video = curation.playableItems().single()
        assertEquals(listOf(own.id), video.collections)
        assertEquals(57042L, video.onlyOn)
        assertEquals(Curation.photoId("sdcard:57042:2"), video.id)
        assertEquals(SdVideoToPlay(57042, 2, "Silbury Hill"), curation.sdVideo(video.id))
        assertEquals(null, curation.photo(video.id), "not a photo to upload")
        assertFailsWith<CurationException> { curation.curate(CurationSource(SourceKind.SD_CARD, "middle", "Bad")) }
    }

    @Test
    fun `a single SD-card video joins an existing collection, and plays only on its canvas`() = runTest {
        val withCard = CurationSources({ library }, { emptyList() }, { error("unused") }, { emptyList() }, sdCard = { deviceId ->
            listOf(2, 3).map { CuratedItem("sdcard:$deviceId:$it", "Video $it", type = "video", source = "", sdCanvas = deviceId, sdKey = it) }
        })
        val curation = Curation(CurationStore(dir), withCard)
        val morocco = curation.create("Morocco")
        curation.addSource(morocco.id, holidays)
        val video = CurationSource(SourceKind.SD_VIDEO, "57042:3", "Video 3")
        curation.addSource(morocco.id, video, wait = true)

        val played = curation.playableItems().filter { it.type == "video" }
        assertEquals(listOf(Curation.photoId("sdcard:57042:3")), played.map { it.id }, "only the video chosen, not the whole card")
        assertEquals(57042L, played.single().onlyOn)
        assertEquals(listOf(morocco.id), played.single().collections)
        assertTrue(curation.playableItems().any { it.type != "video" }, "the collection's photos are still there")

        val gone = CurationSource(SourceKind.SD_VIDEO, "57042:9", "Video 9")
        curation.addSource(morocco.id, gone, wait = true)
        assertTrue(curation.collections().single { it.collection.id == morocco.id }.problems.any { "Video 9" in it })
        for (bad in listOf("57042", "x:3", "57042:-1", "0:3")) {
            assertFailsWith<CurationException> { curation.addSource(morocco.id, CurationSource(SourceKind.SD_VIDEO, bad, "Bad")) }
        }
    }

    @Test
    fun `clicks build triptychs of three, take items out again, and only playable sets of two or more play together`() = runTest {
        val curation = curation()
        val mine = curation.create("Shore")
        curation.addSource(mine.id, holidays) // meural:1 and meural:2
        curation.addSource(mine.id, playlist)
        curation.resolve(playlist) // meural:70
        for (key in listOf("meural:1", "meural:2", "meural:70", "meural:3")) curation.clickTriptych(mine.id, key)
        assertEquals(listOf(listOf("meural:1", "meural:2", "meural:70"), listOf("meural:3")), curation.collection(mine.id).triptychs)

        val played = curation.playableItems().associateBy { it.id }
        assertEquals(mapOf(mine.id to listOf(1L, 2L, 70L)), played.getValue(2).triptychs)

        curation.clickTriptych(mine.id, "meural:3")
        curation.clickTriptych(mine.id, "meural:2")
        assertEquals(listOf(listOf("meural:1", "meural:70")), curation.collection(mine.id).triptychs, "taken out, and the emptied one gone")
        curation.exclude(mine.id, "meural:70", excluded = true)
        assertEquals(emptyMap(), curation.playableItems().single { it.id == 1L }.triptychs, "one playable item isn't a triptych")
    }
}
