package uk.co.sallery.triptyque.logic

import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import uk.co.sallery.triptyque.dao.PhotoprismCredentials
import uk.co.sallery.triptyque.dao.PhotoprismStore
import uk.co.sallery.triptyque.models.PhotoprismAlbum
import uk.co.sallery.triptyque.models.PhotoprismAlbumPage
import uk.co.sallery.triptyque.models.PhotoprismCollectionType
import uk.co.sallery.triptyque.models.PhotoprismCollections
import uk.co.sallery.triptyque.models.PhotoprismPhoto
import uk.co.sallery.triptyque.models.PhotoprismStatus
import uk.co.sallery.triptyque.photoprism.PhotoprismClient
import uk.co.sallery.triptyque.photoprism.PhotoprismException
import java.net.URI
import java.time.Clock
import java.time.Duration
import java.time.Instant

class PhotoprismNotConnectedException : Exception("No Photoprism server is connected")

/** Browsing a Photoprism server's albums, moments, places, months and folders. */
class Photoprism(
    private val store: PhotoprismStore,
    private val client: PhotoprismClient,
    private val clock: Clock = Clock.systemUTC(),
) {
    private data class Cached(val collections: PhotoprismCollections, val at: Instant)

    private val lock = Mutex()
    @Volatile private var cached: Cached? = null
    @Volatile private var previewToken: String? = null
    private val coverHashes = java.util.concurrent.ConcurrentHashMap<String, String>()

    fun status(): PhotoprismStatus = store.load()?.let { PhotoprismStatus(true, it.url) } ?: PhotoprismStatus(false)

    /** Checks the app password against the server, then keeps both. */
    suspend fun connect(url: String, appPassword: String): PhotoprismStatus {
        val base = normalise(url)
        val password = appPassword.trim()
        if (password.isEmpty()) throw PhotoprismException("Enter an app password")
        try {
            client.albums(base, password, "album", "name", limit = 1)
        } catch (e: PhotoprismException) {
            throw if (e.unauthorised) PhotoprismException("Photoprism didn't accept that app password", unauthorised = true) else e
        } catch (e: Exception) {
            throw PhotoprismException("Couldn't reach Photoprism at $base: ${e.message ?: e::class.simpleName}")
        }
        store.save(PhotoprismCredentials(base, password))
        cached = null
        previewToken = null
        return status()
    }

    fun disconnect() {
        store.clear()
        cached = null
        previewToken = null
    }

    /** Every kind of collection, kept for a few minutes so browsing back and forth is quick. */
    suspend fun collections(): PhotoprismCollections = lock.withLock {
        cached?.takeIf { Duration.between(it.at, clock.instant()) < FRESH }?.let { return it.collections }
        val credentials = credentials()
        val types = coroutineScope {
            TYPES.map { (type, label, order) ->
                async {
                    PhotoprismCollectionType(
                        type,
                        label,
                        client.albums(credentials.url, credentials.appPassword, type, order).map(::toAlbum)
                            // Only albums have a real count: the other kinds are worked out when opened, and say 0.
                            .filter { type != "album" || (it.photoCount ?: 0) > 0 },
                    )
                }
            }.awaitAll()
        }
        PhotoprismCollections(types).also { cached = Cached(it, clock.instant()) }
    }

    /** One page of a collection's photos and videos, oldest first. */
    suspend fun album(uid: String, offset: Int): PhotoprismAlbumPage {
        if (!UID.matches(uid)) throw PhotoprismException("That isn't a Photoprism album id")
        val credentials = credentials()
        val album = toAlbum(client.album(credentials.url, credentials.appPassword, uid))
        val photos = client.photos(credentials.url, credentials.appPassword, uid, offset.coerceAtLeast(0), PAGE)
        return PhotoprismAlbumPage(album, photos.map(::toPhoto), nextOffset = if (photos.size == PAGE) offset + PAGE else null)
    }

    /**
     * A collection's cover: its own cover photo if Photoprism names one (albums), otherwise its first photo
     * (moments, places, months and folders have no cover of their own). The choice is remembered.
     */
    suspend fun cover(uid: String): ByteArray? {
        if (!UID.matches(uid)) return null
        val credentials = store.load() ?: return null
        val hash = coverHashes[uid] ?: run {
            val named = cached?.collections?.types?.flatMap { it.albums }?.firstOrNull { it.uid == uid }?.thumb
            (named ?: client.photos(credentials.url, credentials.appPassword, uid, 0, 1).firstOrNull()?.let { toPhoto(it).hash })
                ?.also { coverHashes[uid] = it }
        } ?: return null
        return thumbnail(hash)
    }

    /** Every photo and video in a collection, up to [limit], oldest first. */
    suspend fun allPhotos(uid: String, limit: Int = 2000): List<PhotoprismPhoto> {
        val photos = mutableListOf<PhotoprismPhoto>()
        var offset: Int? = 0
        while (offset != null && photos.size < limit) {
            val page = album(uid, offset)
            photos += page.photos
            offset = page.nextOffset
        }
        return photos.take(limit)
    }

    /** A thumbnail, fetched from Photoprism (which is local, so it isn't kept). */
    suspend fun thumbnail(hash: String): ByteArray? = image(hash, "fit_720")

    /** A photo as a JPEG at Photoprism's [size] (e.g. fit_1920), or null if it has none. */
    suspend fun image(hash: String, size: String): ByteArray? {
        if (!HASH.matches(hash)) return null
        val credentials = store.load() ?: return null
        val token = previewToken ?: runCatching {
            (client.config(credentials.url, credentials.appPassword)["previewToken"] as? JsonPrimitive)?.contentOrNull
        }.getOrNull().orEmpty().ifEmpty { "public" }.also { previewToken = it }
        return client.thumbnail(credentials.url, credentials.appPassword, hash, token, size)
    }

    private fun credentials() = store.load() ?: throw PhotoprismNotConnectedException()

    private fun normalise(url: String): String {
        val trimmed = url.trim().trimEnd('/').let { if ("://" in it) it else "http://$it" }
        val uri = runCatching { URI(trimmed) }.getOrNull()
        if (uri == null || uri.scheme !in setOf("http", "https") || uri.host.isNullOrBlank()) {
            throw PhotoprismException("Enter the Photoprism server's address, e.g. http://bender:2342")
        }
        return "${uri.scheme}://${uri.host}${if (uri.port > 0) ":${uri.port}" else ""}"
    }

    private fun toAlbum(raw: JsonObject) = PhotoprismAlbum(
        uid = raw.text("UID").orEmpty(),
        type = raw.text("Type") ?: "album",
        title = raw.text("Title") ?: "Untitled",
        description = raw.text("Description") ?: raw.text("Caption"),
        photoCount = raw.int("PhotoCount")?.takeIf { it > 0 || raw.text("Type") == "album" },
        thumb = raw.text("Thumb"),
    )

    private fun toPhoto(raw: JsonObject) = PhotoprismPhoto(
        uid = raw.text("UID").orEmpty(),
        type = raw.text("Type") ?: "image",
        title = raw.text("Title"),
        takenAt = raw.text("TakenAt"),
        // Some results carry the thumbnail's hash only on their files: prefer the primary one.
        hash = raw.text("Hash") ?: (raw["Files"] as? kotlinx.serialization.json.JsonArray).orEmpty()
            .filterIsInstance<JsonObject>()
            .sortedByDescending { (it["Primary"] as? JsonPrimitive)?.contentOrNull == "true" }
            .firstNotNullOfOrNull { it.text("Hash") },
        width = raw.int("Width") ?: 0,
        height = raw.int("Height") ?: 0,
    )

    private fun JsonObject.text(key: String) = (this[key] as? JsonPrimitive)?.contentOrNull?.trim()?.takeUnless { it.isEmpty() }

    private fun JsonObject.int(key: String) = (this[key] as? JsonPrimitive)?.intOrNull

    companion object {
        /** Each kind of collection: Photoprism's type, the label its web app uses, and its usual order. */
        val TYPES = listOf(
            Triple("album", "Albums", "name"),
            Triple("moment", "Moments", "newest"),
            Triple("state", "Places", "place"),
            Triple("month", "Calendar", "newest"),
            Triple("folder", "Folders", "name"),
        )
        const val PAGE = 120
        val FRESH: Duration = Duration.ofMinutes(5)
        private val UID = Regex("^[a-z0-9]{8,32}$")
        private val HASH = Regex("^[a-f0-9]{8,64}$")
    }
}
