package uk.co.sallery.triptyque.logic

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.JsonObject
import org.slf4j.LoggerFactory
import uk.co.sallery.triptyque.dao.CachedLibraryItem
import uk.co.sallery.triptyque.dao.LibrarySnapshot
import uk.co.sallery.triptyque.dao.LibraryStore
import uk.co.sallery.triptyque.dao.ThumbnailStore
import uk.co.sallery.triptyque.meural.MeuralItem
import uk.co.sallery.triptyque.meural.toMeuralItem
import uk.co.sallery.triptyque.models.LibraryItemDetail
import uk.co.sallery.triptyque.models.MetadataOverview
import uk.co.sallery.triptyque.models.LibraryItem
import uk.co.sallery.triptyque.models.LibraryProgress
import uk.co.sallery.triptyque.models.LibraryView
import java.time.Clock
import java.time.Duration

/**
 * Everything the account's canvases could display: the user's uploads, the items in their galleries,
 * and the galleries and albums synced to their canvases.
 *
 * Meural answers slowly (seconds per page), so the library is cached on disk and refreshed in the
 * background. While a refresh runs, callers see the previous listing (or, the first time, the items
 * fetched so far) along with progress.
 */
class Library(
    private val devices: Devices,
    private val store: LibraryStore,
    private val thumbnails: ThumbnailStore,
    private val maker: ThumbnailMaker,
    private val scope: CoroutineScope,
    private val clock: Clock = Clock.systemUTC(),
) {
    private val log = LoggerFactory.getLogger(Library::class.java)
    private val lock = Mutex()

    @Volatile private var snapshot: LibrarySnapshot? = store.load()
    @Volatile private var progress: LibraryProgress? = null
    @Volatile private var partial: Map<Long, CachedLibraryItem> = emptyMap()
    @Volatile private var error: String? = null
    @Volatile private var job: Job? = null

    /** The library as it stands. Starts a refresh if there is no listing yet or it is over a day old. */
    fun view(): LibraryView {
        val current = snapshot
        if (job?.isActive != true && error == null && (current == null || isStale(current))) refresh()
        val refreshing = job?.isActive == true
        val items = (current?.items ?: partial.values.toList()).map { it.item }
        return LibraryView(
            status = when {
                refreshing -> "refreshing"
                error != null && current == null -> "failed"
                else -> "ready"
            },
            updatedAt = current?.updatedAt,
            progress = if (refreshing) progress else null,
            error = error,
            items = items,
        )
    }

    /** Starts a background refresh, unless one is already running. */
    fun refresh(): Job = job?.takeIf { it.isActive } ?: scope.launch {
        try {
            error = null
            fetchAll()
        } catch (e: Exception) {
            log.warn("Library refresh failed", e)
            error = e.message ?: e::class.simpleName
        } finally {
            progress = null
        }
    }.also { job = it }

    /** The items listed so far, without starting a refresh. */
    fun items(): List<LibraryItem> = (snapshot?.items ?: partial.values.toList()).map { it.item }

    /** A small JPEG preview of an item, made on first request and then served from disk. */
    suspend fun thumbnail(id: Long): ByteArray? {
        thumbnails.get(id)?.let { return it }
        val cachedUrl = (snapshot?.items ?: partial.values).firstOrNull { it.item.id == id }?.imageUrl
        val made = cachedUrl?.let { maker.make(it) }
            ?: runCatching { devices.item(id).image }.getOrNull()?.let { maker.make(it) } // the signed URL may have expired
            ?: return null
        thumbnails.put(id, made)
        return made
    }

    /** Everything known about one item: from the cache, or from Meural if the cache predates keeping it. */
    suspend fun detail(id: Long): LibraryItemDetail? {
        val cached = (snapshot?.items ?: partial.values).firstOrNull { it.item.id == id } ?: return null
        val raw = cached.raw ?: devices.withMeural { itemJson(it, id) }.withoutLinks()
        return LibraryItemDetail(cached.item, metadataOf(raw, cached.item.collections))
    }

    /** Which metadata fields the library's items have, and how often (see [overview]). */
    fun metadata(): MetadataOverview {
        val items = snapshot?.items ?: partial.values.toList()
        return overview(items.map { metadataOf(it.raw ?: JsonObject(emptyMap()), it.item.collections) })
    }

    private fun isStale(s: LibrarySnapshot) =
        Duration.ofSeconds(clock.instant().epochSecond - s.updatedAt) > MAX_AGE

    private suspend fun fetchAll() = lock.withLock {
        val found = LinkedHashMap<Long, CachedLibraryItem>()
        partial = found
        var fetched = 0
        var expected = 0

        suspend fun collect(name: String, path: String) {
            var page = 1
            var counted = false
            while (true) {
                progress = LibraryProgress(name, fetched, maxOf(expected, fetched))
                val body = devices.withMeural { token -> itemPage(token, path, page) }
                if (!counted) {
                    expected += body.count ?: body.data.size
                    counted = true
                }
                for (raw in body.data) {
                    val item = raw.toMeuralItem()
                    val existing = found[item.id]
                    found[item.id] = if (existing == null) {
                        CachedLibraryItem(item.toLibraryItem(listOf(name)), item.image, raw.withoutLinks())
                    } else {
                        existing.copy(item = existing.item.copy(collections = (existing.item.collections + name).distinct()))
                    }
                }
                fetched += body.data.size
                partial = LinkedHashMap(found)
                progress = LibraryProgress(name, fetched, maxOf(expected, fetched))
                if (body.isLast != false || body.data.isEmpty()) return
                page++
            }
        }

        collect(UPLOADS, "/user/items")
        val own = devices.withMeural { userGalleries(it) }
        for (gallery in own) collect(gallery.name ?: "Gallery ${gallery.id}", "/galleries/${gallery.id}/items")

        val onCanvases = devices.meuralDevices()
        val ownIds = own.map { it.id }.toSet()
        for (id in onCanvases.flatMap { it.galleryIds }.distinct().filterNot { it in ownIds }) {
            val name = runCatching { devices.withMeural { gallery(it, id).name } }.getOrNull() ?: "Gallery $id"
            collect(name, "/galleries/$id/items")
        }
        for (id in onCanvases.flatMap { it.albumIds }.distinct()) {
            val name = runCatching { devices.withMeural { gallery(it, id, album = true).name } }.getOrNull() ?: "Album $id"
            runCatching { collect(name, "/albums/$id/items") }
                .onFailure { log.info("Couldn't list album {}: {}", id, it.message) }
        }

        val complete = LibrarySnapshot(clock.instant().epochSecond, found.values.toList())
        store.save(complete)
        snapshot = complete
        partial = emptyMap()
        log.info("Library refreshed: {} items", complete.items.size)
    }

    private fun MeuralItem.toLibraryItem(collections: List<String>) = LibraryItem(
        id = id,
        title = name.clean(),
        artist = artistName.clean() ?: author.clean(),
        year = year.clean(),
        type = type.clean(),
        orientation = orientation.clean(),
        collections = collections,
    )

    private fun String?.clean() = this?.trim()?.takeUnless { it.isEmpty() || it == "None" }

    companion object {
        const val UPLOADS = "Your uploads"
        val MAX_AGE: Duration = Duration.ofDays(1)
    }
}
