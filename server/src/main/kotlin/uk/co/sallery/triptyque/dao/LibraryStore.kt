package uk.co.sallery.triptyque.dao

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject
import uk.co.sallery.triptyque.models.LibraryItem
import java.nio.file.Path

/**
 * A cached library entry, with the (expiring) image URL the server uses to make thumbnails and
 * everything Meural said about it ([raw], absent in caches written before it was kept).
 */
@Serializable
data class CachedLibraryItem(val item: LibraryItem, val imageUrl: String?, val raw: JsonObject? = null)

@Serializable
data class LibrarySnapshot(val updatedAt: Long, val items: List<CachedLibraryItem>)

/** The last complete library listing, in `library.json`. */
class LibraryStore(dataDir: Path) {
    private val file = JsonFile(dataDir, "library.json", LibrarySnapshot.serializer())

    fun load(): LibrarySnapshot? = file.read()

    fun save(snapshot: LibrarySnapshot) = file.write(snapshot)
}
