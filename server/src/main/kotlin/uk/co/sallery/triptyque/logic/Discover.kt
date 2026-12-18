package uk.co.sallery.triptyque.logic

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.longOrNull
import org.slf4j.LoggerFactory
import uk.co.sallery.triptyque.dao.CachedPlaylist
import uk.co.sallery.triptyque.dao.CatalogueFile
import uk.co.sallery.triptyque.dao.DiscoverStore
import uk.co.sallery.triptyque.dao.ThumbnailStore
import uk.co.sallery.triptyque.models.Catalogue
import uk.co.sallery.triptyque.models.DiscoverCategory
import uk.co.sallery.triptyque.models.DiscoverChannel
import uk.co.sallery.triptyque.models.DiscoverGroup
import uk.co.sallery.triptyque.models.DiscoverView
import uk.co.sallery.triptyque.models.LibraryProgress
import uk.co.sallery.triptyque.models.Playlist
import uk.co.sallery.triptyque.models.PlaylistDetail
import uk.co.sallery.triptyque.models.PlaylistItem
import java.time.Clock
import java.time.Duration
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

/**
 * Meural's art catalogue (what a membership can show): its Discover groups and categories, channels,
 * featured playlists, and each playlist's artworks.
 *
 * Meural's site is slow, so the catalogue is crawled in the background and kept on disk, refreshed when
 * over a week old; a playlist's items are fetched the first time it is opened and kept for a week too.
 */
class Discover(
    private val devices: Devices,
    private val store: DiscoverStore,
    private val covers: ThumbnailStore,
    private val thumbnails: ThumbnailStore,
    private val maker: ThumbnailMaker,
    private val scope: CoroutineScope,
    private val clock: Clock = Clock.systemUTC(),
    private val parallelism: Int = 3,
) {
    private val log = LoggerFactory.getLogger(Discover::class.java)
    private val lock = Mutex()

    @Volatile private var file: CatalogueFile? = store.loadCatalogue()
    @Volatile private var progress: LibraryProgress? = null
    @Volatile private var error: String? = null
    @Volatile private var job: Job? = null
    private val itemImages = ConcurrentHashMap<Long, String>()

    fun view(): DiscoverView {
        val current = file
        if (job?.isActive != true && error == null && (current == null || stale(current.catalogue.updatedAt))) refresh()
        val refreshing = job?.isActive == true
        return DiscoverView(
            status = when {
                refreshing -> "refreshing"
                error != null && current == null -> "failed"
                else -> "ready"
            },
            progress = if (refreshing) progress else null,
            error = error,
            catalogue = current?.catalogue,
        )
    }

    fun refresh(): Job = job?.takeIf { it.isActive } ?: scope.launch {
        try {
            error = null
            crawl()
        } catch (e: Exception) {
            log.warn("Discover refresh failed", e)
            error = e.message ?: e::class.simpleName
        } finally {
            progress = null
        }
    }.also { job = it }

    /** A playlist and its artworks, from disk if fetched within the week. */
    suspend fun playlist(id: Long): PlaylistDetail {
        store.loadPlaylist(id)?.takeUnless { stale(it.fetchedAt) }?.let { return remember(it) }
        val (summary, coverUrl) = devices.withMeural { token -> toPlaylist(json(token, "/galleries/$id")) }
        val raw = devices.withMeural { token -> jsonList(token, "/galleries/$id/items") }
        val cached = CachedPlaylist(
            fetchedAt = clock.instant().epochSecond,
            playlist = summary,
            items = raw.map(::toItem),
            imageUrls = raw.mapNotNull { item -> item.long("id")?.let { id -> item.text("image")?.let { id to it } } }.toMap(),
            coverUrl = coverUrl,
        )
        store.savePlaylist(cached)
        return remember(cached)
    }

    /** A small JPEG of a playlist's cover. */
    suspend fun cover(id: Long): ByteArray? {
        covers.get(id)?.let { return it }
        val url = file?.coverUrls?.get(id) ?: store.loadPlaylist(id)?.coverUrl ?: return null
        return maker.make(url)?.also { covers.put(id, it) }
    }

    /** A small JPEG of an artwork in a playlist that has been opened. */
    suspend fun thumbnail(itemId: Long): ByteArray? {
        thumbnails.get(itemId)?.let { return it }
        val url = itemImages[itemId] ?: runCatching { devices.item(itemId).image }.getOrNull() ?: return null
        return maker.make(url)?.also { thumbnails.put(itemId, it) }
    }

    private fun remember(cached: CachedPlaylist): PlaylistDetail {
        itemImages.putAll(cached.imageUrls)
        return PlaylistDetail(cached.playlist, cached.items)
    }

    private fun stale(epochSeconds: Long) = Duration.ofSeconds(clock.instant().epochSecond - epochSeconds) > MAX_AGE

    private suspend fun crawl() = lock.withLock {
        val playlists = linkedMapOf<Long, Playlist>()
        val coverUrls = linkedMapOf<Long, String>()
        fun keep(raw: List<JsonObject>): List<Long> = raw.mapNotNull { entry ->
            val (playlist, cover) = toPlaylist(entry)
            if (playlist.id <= 0) return@mapNotNull null
            playlists.putIfAbsent(playlist.id, playlist)
            cover?.let { coverUrls.putIfAbsent(playlist.id, it) }
            playlist.id
        }

        progress = LibraryProgress("Featured", 0, 1)
        // The feed is Meural's slowest list, so it is read in small pages and is optional.
        val featured = runCatching { devices.withMeural { jsonList(it, "/feed", limit = FEATURED, pageSize = 20) } }
            .onFailure { log.info("Skipping Meural's featured playlists: {}", it.message) }
            .getOrDefault(emptyList())
            .filter { it.text("postType") == "gallery" }
            .mapNotNull { it["post"] as? JsonObject }
            .let(::keep)

        val groupRows = devices.withMeural { jsonList(it, "/groups") }
        val channelRows = devices.withMeural { jsonList(it, "/channels") }
        val categoriesByGroup = groupRows.associate { group ->
            group.long("id")!! to devices.withMeural { jsonList(it, "/groups/${group.long("id")}/categories") }
        }
        val categoryRows = categoriesByGroup.values.flatten().distinctBy { it.long("id") }
        val total = categoryRows.size + channelRows.size + 1
        val done = AtomicInteger(1)
        val skipped = AtomicInteger(0)
        progress = LibraryProgress("Categories", done.get(), total)

        val permits = Semaphore(parallelism)
        suspend fun playlistsOf(path: String, label: String): List<JsonObject> = permits.withPermit {
            progress = LibraryProgress(label, done.get(), total)
            // One slow or failing list shouldn't sink the crawl: retry once, then leave it empty until next time.
            // Big categories time out when asked for many playlists at once, so ask for a few at a time.
            val rows = runCatching { devices.withMeural { jsonList(it, path, pageSize = LIST_PAGE) } }
                .recoverCatching { devices.withMeural { jsonList(it, path, pageSize = LIST_PAGE) } }
                .onFailure {
                    skipped.incrementAndGet()
                    log.info("Skipping {} ({}): {}", label, path, it.message)
                }
                .getOrDefault(emptyList())
            progress = LibraryProgress(label, done.incrementAndGet(), total)
            rows
        }

        val categoryPlaylists = coroutineScope {
            categoryRows.map { row ->
                async { row.long("id")!! to playlistsOf("/categories/${row.long("id")}/galleries", row.text("name") ?: "Categories") }
            }.awaitAll()
        }.associate { (id, rows) -> id to keep(rows) }
        val channelPlaylists = coroutineScope {
            channelRows.map { row ->
                async { row.long("id")!! to playlistsOf("/channels/${row.long("id")}/galleries", row.text("name") ?: "Channels") }
            }.awaitAll()
        }.associate { (id, rows) -> id to keep(rows) }

        val catalogue = Catalogue(
            updatedAt = clock.instant().epochSecond,
            featured = featured.distinct(),
            groups = groupRows.map { group ->
                val id = group.long("id")!!
                DiscoverGroup(
                    id = id,
                    name = group.text("name") ?: "Group $id",
                    categories = categoriesByGroup[id].orEmpty().mapNotNull { category ->
                        val categoryId = category.long("id") ?: return@mapNotNull null
                        DiscoverCategory(categoryId, category.text("name") ?: "Category $categoryId", categoryPlaylists[categoryId].orEmpty())
                    },
                )
            },
            channels = channelRows.mapNotNull { channel ->
                val id = channel.long("id") ?: return@mapNotNull null
                DiscoverChannel(id, channel.text("name") ?: "Channel $id", channel.text("description"), channelPlaylists[id].orEmpty())
            },
            playlists = playlists.values.toList(),
        )
        val complete = CatalogueFile(catalogue, coverUrls)
        store.saveCatalogue(complete)
        file = complete
        log.info(
            "Discover catalogue refreshed: {} playlists in {} categories ({} lists skipped)",
            playlists.size,
            categoryRows.size,
            skipped.get(),
        )
    }

    private fun toPlaylist(raw: JsonObject): Pair<Playlist, String?> = Playlist(
        id = raw.long("id") ?: 0,
        name = raw.text("name") ?: "Untitled playlist",
        description = raw.text("description"),
        itemCount = raw.long("itemCount")?.toInt(),
        orientation = raw.text("orientation"),
        categories = (raw["categoryNames"] as? JsonArray).orEmpty().mapNotNull { (it as? JsonPrimitive)?.contentOrNull },
        premium = raw.flag("isPremium"),
    ) to (raw.text("cover") ?: raw.text("hero"))

    private fun toItem(raw: JsonObject) = PlaylistItem(
        id = raw.long("id") ?: 0,
        title = raw.text("name"),
        artist = raw.text("artistName") ?: raw.text("author"),
        year = raw.text("year"),
        medium = raw.text("medium"),
        type = raw.text("type"),
        premium = raw.flag("isPremium"),
        orientation = raw.text("orientation"),
    )

    private fun JsonObject.text(key: String) =
        (this[key] as? JsonPrimitive)?.contentOrNull?.trim()?.takeUnless { it.isEmpty() || it == "None" || it == "null" }

    private fun JsonObject.long(key: String) = (this[key] as? JsonPrimitive)?.let { it.longOrNull ?: it.contentOrNull?.toLongOrNull() }

    private fun JsonObject.flag(key: String) =
        (this[key] as? JsonPrimitive)?.let { it.booleanOrNull ?: it.contentOrNull?.equals("true", ignoreCase = true) } ?: false

    companion object {
        val MAX_AGE: Duration = Duration.ofDays(7)
        const val FEATURED = 60
        const val LIST_PAGE = 24
    }
}
