package uk.co.sallery.triptyque.dao

import kotlinx.serialization.Serializable
import uk.co.sallery.triptyque.models.Catalogue
import uk.co.sallery.triptyque.models.Playlist
import uk.co.sallery.triptyque.models.PlaylistItem
import java.nio.file.Path

/** A playlist's items as last fetched, with each item's image URL for making thumbnails. */
@Serializable
data class CachedPlaylist(
    val fetchedAt: Long,
    val playlist: Playlist,
    val items: List<PlaylistItem>,
    val imageUrls: Map<Long, String> = emptyMap(),
    val coverUrl: String? = null,
)

/** Meural's catalogue (`discover/catalogue.json`) and the playlists opened so far (`discover/playlist-{id}.json`). */
class DiscoverStore(dataDir: Path) {
    private val dir = dataDir.resolve("discover")
    private val catalogue = JsonFile(dir, "catalogue.json", CatalogueFile.serializer())

    fun loadCatalogue(): CatalogueFile? = catalogue.read()

    fun saveCatalogue(file: CatalogueFile) = catalogue.write(file)

    fun loadPlaylist(id: Long): CachedPlaylist? = playlistFile(id).read()

    fun savePlaylist(playlist: CachedPlaylist) = playlistFile(playlist.playlist.id).write(playlist)

    private fun playlistFile(id: Long) = JsonFile(dir, "playlist-$id.json", CachedPlaylist.serializer())
}

/** The catalogue plus each playlist's cover URL, which the server keeps to make cover thumbnails. */
@Serializable
data class CatalogueFile(val catalogue: Catalogue, val coverUrls: Map<Long, String> = emptyMap())
