package uk.co.sallery.triptyque.models

import kotlinx.serialization.Serializable

/** A Meural playlist (a "gallery" in Meural's API), as listed in the catalogue. */
@Serializable
data class Playlist(
    val id: Long,
    val name: String,
    val description: String? = null,
    val itemCount: Int? = null,
    /** "landscape", "portrait" or "mixed". */
    val orientation: String? = null,
    val categories: List<String> = emptyList(),
    val premium: Boolean = false,
)

@Serializable
data class DiscoverCategory(val id: Long, val name: String, val playlistIds: List<Long>)

/** A heading on Meural's Discover page (e.g. "Museums") and its categories. */
@Serializable
data class DiscoverGroup(val id: Long, val name: String, val categories: List<DiscoverCategory>)

@Serializable
data class DiscoverChannel(val id: Long, val name: String, val description: String? = null, val playlistIds: List<Long>)

@Serializable
data class Catalogue(
    /** Epoch seconds of the last complete crawl. */
    val updatedAt: Long,
    /** Playlists Meural is featuring, newest first. */
    val featured: List<Long>,
    val groups: List<DiscoverGroup>,
    val channels: List<DiscoverChannel>,
    val playlists: List<Playlist>,
)

@Serializable
data class DiscoverView(
    /** "ready", "refreshing" or "failed". */
    val status: String,
    val progress: LibraryProgress? = null,
    val error: String? = null,
    val catalogue: Catalogue?,
)

/** One artwork in a playlist. */
@Serializable
data class PlaylistItem(
    val id: Long,
    val title: String?,
    val artist: String?,
    val year: String?,
    val medium: String?,
    val type: String?,
    val premium: Boolean = false,
    /** "portrait" or "landscape", if Meural says (playlists fetched before this was kept don't). */
    val orientation: String? = null,
)

@Serializable
data class PlaylistDetail(val playlist: Playlist, val items: List<PlaylistItem>)
