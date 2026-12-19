package uk.co.sallery.triptyque.logic

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.slf4j.LoggerFactory
import uk.co.sallery.triptyque.dao.CurationFile
import uk.co.sallery.triptyque.dao.CurationStore
import uk.co.sallery.triptyque.dao.ResolvedFile
import uk.co.sallery.triptyque.dao.ResolvedSource
import uk.co.sallery.triptyque.models.CollectionItems
import uk.co.sallery.triptyque.models.CollectionSummary
import uk.co.sallery.triptyque.models.CuratedItem
import uk.co.sallery.triptyque.models.CurationSource
import uk.co.sallery.triptyque.models.LibraryItem
import uk.co.sallery.triptyque.models.SourceKind
import uk.co.sallery.triptyque.models.TRIPTYCH_SIZE
import uk.co.sallery.triptyque.models.TriptyqueCollection
import java.time.Clock
import java.time.Duration
import java.util.UUID

class CurationException(message: String, val notFound: Boolean = false) : Exception(message)

/** How Curation reads each kind of source; the real ones are wired in Application, fakes in tests. */
class CurationSources(
    val libraryItems: () -> List<LibraryItem>,
    val playlist: suspend (id: Long) -> List<CuratedItem>,
    val meuralItem: suspend (id: Long) -> CuratedItem,
    val photoprismAlbum: suspend (uid: String) -> List<CuratedItem>,
    val sdCard: suspend (deviceId: Long) -> List<CuratedItem> = { emptyList() },
)

/**
 * Triptyque Collections: the user's own selections, made from Library collections, Meural playlists and items,
 * and Photoprism collections, less the items they leave out. Schedules play these.
 *
 * Sources are read in the background when added and every few hours after, and what they held is kept on disk,
 * so a schedule never waits on (or loses its items to) a slow source.
 */
class Curation(
    private val store: CurationStore,
    private val sources: CurationSources,
    private val clock: Clock = Clock.systemUTC(),
    private val usedBy: (collectionId: String) -> List<String> = { emptyList() },
) {
    private val log = LoggerFactory.getLogger(Curation::class.java)
    private val lock = Mutex()
    private var file: CurationFile = store.load()
    @Volatile private var resolved: ResolvedFile = store.loadResolved()
    private var scope: CoroutineScope? = null

    fun start(scope: CoroutineScope): Job = scope.also { this.scope = it }.launch {
        while (isActive) {
            try {
                refresh(stale = true)
            } catch (e: Exception) {
                log.warn("Curation refresh failed", e)
            }
            delay(Duration.ofMinutes(30).toMillis())
        }
    }

    fun collections(): List<CollectionSummary> = file.collections.map(::summary)

    fun collection(id: String): TriptyqueCollection =
        file.collections.firstOrNull { it.id == id } ?: throw CurationException("No collection $id", notFound = true)

    /** A collection's items, each marked by whether it's been left out ([TriptyqueCollection.excluded]). */
    fun items(id: String): CollectionItems {
        val collection = collection(id)
        return CollectionItems(collection, itemsOf(collection))
    }

    suspend fun create(name: String): TriptyqueCollection = update { collections ->
        val clean = validName(name, collections, except = null)
        val created = TriptyqueCollection(UUID.randomUUID().toString(), clean)
        (collections + created) to created
    }

    suspend fun rename(id: String, name: String): TriptyqueCollection = change(id) { collections, c ->
        c.copy(name = validName(name, collections, except = id))
    }

    suspend fun delete(id: String) {
        collection(id)
        val rooms = usedBy(id)
        if (rooms.isNotEmpty()) throw CurationException("It's in the schedule for ${rooms.joinToString(", ")}: take it out there first")
        update { collections -> collections.filter { it.id != id } to Unit }
    }

    /** The collection holding [source] and nothing else: what ticking a playlist, album or library collection makes. */
    fun curatedOnly(source: CurationSource): TriptyqueCollection? =
        file.collections.firstOrNull { holdsOnly(it, source) }

    /** Ticks [source]: gives it a collection of its own, named after it (or returns the one it has). */
    suspend fun curate(source: CurationSource): TriptyqueCollection {
        validSource(source)
        curatedOnly(source)?.let { return it }
        val created = update { collections ->
            collections.firstOrNull { holdsOnly(it, source) }?.let { return@update collections to it }
            val name = uniqueName(source.title.trim().take(80))
            val made = TriptyqueCollection(UUID.randomUUID().toString(), name, listOf(source))
            (collections + made) to made
        }
        if (source.kind != SourceKind.LIBRARY_COLLECTION) resolveInBackground(source)
        return created
    }

    /** Unticks [source]: removes its own collection (refused, as [delete] is, while a schedule plays it). */
    suspend fun uncurate(source: CurationSource) {
        curatedOnly(source)?.let { delete(it.id) }
    }

    /** Adds a source, reading it now when [wait] (the person adding it is waiting to see its items), else in the background. */
    suspend fun addSource(id: String, source: CurationSource, wait: Boolean = false): TriptyqueCollection {
        validSource(source)
        val updated = change(id) { _, c ->
            if (c.sources.any { it.kind == source.kind && it.ref == source.ref }) c else c.copy(sources = c.sources + source)
        }
        if (wait) {
            if (source.kind != SourceKind.LIBRARY_COLLECTION) resolve(source)
        } else {
            resolveInBackground(source)
        }
        return updated
    }

    private fun validSource(source: CurationSource) {
        val ok = when (source.kind) {
            SourceKind.MEURAL_PLAYLIST, SourceKind.MEURAL_ITEM, SourceKind.SD_CARD -> source.ref.toLongOrNull()?.let { it > 0 } == true
            SourceKind.PHOTOPRISM_ALBUM -> Regex("^[a-z0-9]{8,32}$").matches(source.ref)
            SourceKind.LIBRARY_COLLECTION -> source.ref.isNotBlank()
            SourceKind.SD_VIDEO -> sdVideoRef(source.ref) != null
        }
        if (!ok || source.title.isBlank()) throw CurationException("That isn't something a collection can hold")
    }

    suspend fun removeSource(id: String, kind: SourceKind, ref: String): TriptyqueCollection = change(id) { _, c ->
        c.copy(sources = c.sources.filterNot { it.kind == kind && it.ref == ref })
    }

    /**
     * A click while defining triptychs: an item in a triptych comes out of it (and an emptied triptych goes);
     * any other joins the latest triptych, or starts a new one once that holds [TRIPTYCH_SIZE].
     */
    suspend fun clickTriptych(id: String, key: String): TriptyqueCollection = change(id) { _, c ->
        val within = c.triptychs.indexOfFirst { key in it }
        val triptychs = when {
            within >= 0 -> c.triptychs.map { t -> t - key }.filter { it.isNotEmpty() }
            c.triptychs.lastOrNull()?.let { it.size < TRIPTYCH_SIZE } == true -> c.triptychs.dropLast(1) + listOf(c.triptychs.last() + key)
            else -> c.triptychs + listOf(listOf(key))
        }
        c.copy(triptychs = triptychs)
    }

    suspend fun exclude(id: String, key: String, excluded: Boolean): TriptyqueCollection = change(id) { _, c ->
        c.copy(excluded = if (excluded) (c.excluded + key).distinct() else c.excluded - key)
    }

    /**
     * What schedules can play: every item on Meural in any collection, not left out there, tagged with the ids of
     * the collections that hold it (so a schedule's collection ids pick them out).
     */
    fun playableItems(): List<LibraryItem> {
        val byId = linkedMapOf<Long, LibraryItem>()
        for (collection in file.collections) {
            val items = itemsOf(collection)
            val idOf = items.filter { it.key !in collection.excluded }.mapNotNull { item -> playableId(item)?.let { item.key to it } }.toMap()
            // A triptych plays as one only if at least two of its items can be; SD-card videos keep to their own canvas.
            val triptychOf = collection.triptychs
                .map { t -> t.mapNotNull { idOf[it] } }
                .filter { t -> t.size >= 2 && items.none { it.sdCanvas != null && idOf[it.key] in t } }
                .flatMap { t -> t.map { it to t } }
                .toMap()
            for (item in items) {
                val meuralId = playableId(item) ?: continue
                if (item.key in collection.excluded) continue
                val known = byId[meuralId]
                val triptych = triptychOf[meuralId]?.let { mapOf(collection.id to it) }.orEmpty()
                byId[meuralId] = known?.copy(collections = (known.collections + collection.id).distinct(), triptychs = known.triptychs + triptych)
                    ?: LibraryItem(
                        meuralId, item.title, item.artist, null, item.type, item.orientation, listOf(collection.id),
                        onlyOn = item.sdCanvas, triptychs = triptych,
                    )
            }
        }
        return byId.values.toList()
    }

    /**
     * The Photoprism photo a schedule's item id ([photoId]) stands for, so it can be uploaded to Meural before it is
     * shown; null for Meural items and ids no collection holds.
     */
    fun photo(id: Long): PhotoToUpload? {
        if (id >= 0) return null
        return resolved.sources.values.asSequence().flatMap { it.items }
            .firstOrNull { it.photoHash != null && photoId(it.key) == id }
            ?.let { PhotoToUpload(it.key.removePrefix(PHOTO), it.photoHash!!, it.title, it.width ?: 0, it.height ?: 0) }
    }

    /** The SD-card video a schedule's item id ([photoId] of its key) stands for; null for anything else. */
    fun sdVideo(id: Long): SdVideoToPlay? {
        if (id >= 0) return null
        return resolved.sources.values.asSequence().flatMap { it.items }
            .firstOrNull { it.sdCanvas != null && it.sdKey != null && photoId(it.key) == id }
            ?.let { SdVideoToPlay(it.sdCanvas!!, it.sdKey!!, it.title) }
    }

    /** The collection for a Library collection [name], made if needed: used to carry older schedules over. */
    suspend fun forLibraryCollection(name: String): String {
        file.collections.firstOrNull { c -> c.sources == listOf(librarySource(name)) }?.let { return it.id }
        val created = create(uniqueName(name))
        addSource(created.id, librarySource(name))
        return created.id
    }

    /** Re-reads every source ([stale] only: those over a few hours old). */
    suspend fun refresh(stale: Boolean = false) {
        val now = clock.instant().epochSecond
        val all = file.collections.flatMap { it.sources }.distinctBy { keyOf(it) }
        for (source in all) {
            if (source.kind == SourceKind.LIBRARY_COLLECTION) continue // always read live from the Library
            val known = resolved.sources[keyOf(source)]
            if (stale && known != null && now - known.fetchedAt < MAX_AGE.seconds && !outdated(source, known)) continue
            resolve(source)
        }
    }

    private fun resolveInBackground(source: CurationSource) {
        if (source.kind == SourceKind.LIBRARY_COLLECTION) return
        val background = scope
        if (background == null) return
        background.launch { resolve(source) }
    }

    /** Reads one source now (tests and [refresh]). */
    suspend fun resolve(source: CurationSource) {
        val now = clock.instant().epochSecond
        val result = try {
            val items = when (source.kind) {
                SourceKind.LIBRARY_COLLECTION -> emptyList()
                SourceKind.MEURAL_PLAYLIST -> sources.playlist(source.ref.toLong())
                SourceKind.MEURAL_ITEM -> listOf(sources.meuralItem(source.ref.toLong()))
                SourceKind.PHOTOPRISM_ALBUM -> sources.photoprismAlbum(source.ref)
                SourceKind.SD_CARD -> sources.sdCard(source.ref.toLong())
                SourceKind.SD_VIDEO -> {
                    val (canvas, key) = sdVideoRef(source.ref)!!
                    listOf(sources.sdCard(canvas).firstOrNull { it.sdKey == key } ?: error("It's no longer on the canvas's SD card"))
                }
            }.map { it.copy(source = source.title) }
            ResolvedSource(now, items)
        } catch (e: Exception) {
            log.warn("Couldn't read {} for curation", source.title, e)
            val previous = resolved.sources[keyOf(source)]
            ResolvedSource(previous?.fetchedAt ?: now, previous?.items.orEmpty(), problem = e.message ?: e::class.simpleName)
        }
        lock.withLock {
            resolved = ResolvedFile(resolved.sources + (keyOf(source) to result))
            store.saveResolved(resolved)
        }
    }

    /** "57042:3" → canvas 57042, video 3: an [SourceKind.SD_VIDEO] source's ref. */
    private fun sdVideoRef(ref: String): Pair<Long, Int>? {
        val (canvas, key) = ref.split(":").takeIf { it.size == 2 } ?: return null
        val canvasId = canvas.toLongOrNull()?.takeIf { it > 0 } ?: return null
        val videoKey = key.toIntOrNull()?.takeIf { it >= 0 } ?: return null
        return canvasId to videoKey
    }

    /** Photoprism photos read before Triptyque kept what it needs to upload them can't be played: read them again. */
    private fun outdated(source: CurationSource, known: ResolvedSource) =
        source.kind == SourceKind.PHOTOPRISM_ALBUM && known.items.any { it.photoHash == null && it.thumb != null }

    private fun itemsOf(collection: TriptyqueCollection): List<CuratedItem> =
        collection.sources.flatMap { source ->
            when (source.kind) {
                SourceKind.LIBRARY_COLLECTION -> sources.libraryItems().filter { source.ref in it.collections }.map { item ->
                    CuratedItem(
                        key = "meural:${item.id}",
                        title = item.title,
                        artist = item.artist,
                        type = item.type,
                        orientation = item.orientation,
                        thumb = "library/thumbs/${item.id}",
                        meuralId = item.id,
                        source = source.title,
                    )
                }
                else -> resolved.sources[keyOf(source)]?.items.orEmpty()
            }
        }.distinctBy { it.key }

    private fun summary(collection: TriptyqueCollection): CollectionSummary {
        val items = itemsOf(collection)
        return CollectionSummary(
            collection = collection,
            itemCount = items.size,
            playableCount = items.count { playableId(it) != null && it.key !in collection.excluded },
            problems = collection.sources.mapNotNull { s -> resolved.sources[keyOf(s)]?.problem?.let { "${s.title}: $it" } },
        )
    }

    private suspend fun <T> update(change: (List<TriptyqueCollection>) -> Pair<List<TriptyqueCollection>, T>): T = lock.withLock {
        val (collections, result) = change(file.collections)
        file = CurationFile(collections)
        store.save(file)
        result
    }

    private suspend fun change(id: String, edit: (List<TriptyqueCollection>, TriptyqueCollection) -> TriptyqueCollection) =
        update { collections ->
            val current = collections.firstOrNull { it.id == id } ?: throw CurationException("No collection $id", notFound = true)
            val updated = edit(collections, current)
            collections.map { if (it.id == id) updated else it } to updated
        }

    private fun validName(name: String, collections: List<TriptyqueCollection>, except: String?): String {
        val clean = name.trim()
        if (clean.isEmpty()) throw CurationException("Give the collection a name")
        if (clean.length > 80) throw CurationException("That name is too long")
        if (collections.any { it.id != except && it.name.equals(clean, ignoreCase = true) }) {
            throw CurationException("There's already a collection called $clean")
        }
        return clean
    }

    private fun uniqueName(name: String): String {
        val taken = file.collections.map { it.name.lowercase() }.toSet()
        return generateSequence(1) { it + 1 }.map { if (it == 1) name else "$name ($it)" }.first { it.lowercase() !in taken }
    }

    private fun holdsOnly(c: TriptyqueCollection, source: CurationSource) =
        c.sources.singleOrNull()?.let { it.kind == source.kind && it.ref == source.ref } == true

    private fun librarySource(name: String) = CurationSource(SourceKind.LIBRARY_COLLECTION, name, name)

    private fun keyOf(source: CurationSource) = "${source.kind.name}:${source.ref}"

    companion object {
        val MAX_AGE: Duration = Duration.ofHours(6)

        private const val PHOTO = "photoprism:"

        /** What a schedule shows for an item: its Meural id, or for a Photoprism photo the id that stands for it. */
        fun playableId(item: CuratedItem): Long? =
            item.meuralId ?: item.photoHash?.let { photoId(item.key) } ?: item.sdKey?.let { photoId(item.key) }

        /**
         * A Photoprism photo's or SD-card video's id in schedules: negative, so it never clashes with a Meural item's, stable across
         * restarts (it's made from the photo's key), and small enough for the browser to read exactly.
         */
        fun photoId(key: String): Long {
            var hash = -0x340d631b7bdddcdbL // FNV-1a 64-bit offset basis
            for (byte in key.toByteArray()) {
                hash = (hash xor (byte.toLong() and 0xff)) * 0x100000001b3L
            }
            return -((hash and 0xF_FFFF_FFFF_FFFFL) + 1)
        }
    }
}
