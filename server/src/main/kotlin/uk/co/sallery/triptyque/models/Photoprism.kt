package uk.co.sallery.triptyque.models

import kotlinx.serialization.Serializable

@Serializable
data class PhotoprismStatus(val connected: Boolean, val url: String? = null)

@Serializable
data class PhotoprismConnect(val url: String, val appPassword: String)

/** A Photoprism collection: an album, moment, month, folder or place. */
@Serializable
data class PhotoprismAlbum(
    val uid: String,
    /** "album", "moment", "month", "folder" or "state" (a place). */
    val type: String,
    val title: String,
    val description: String? = null,
    /** How many photos it holds; unknown (null) for moments, places, months and folders, whose contents Photoprism works out when opened. */
    val photoCount: Int? = null,
    /** Hash of the cover photo's thumbnail, for `/api/photoprism/previews/{hash}`. */
    val thumb: String? = null,
)

/** One kind of collection, e.g. "Moments", and its collections. */
@Serializable
data class PhotoprismCollectionType(val type: String, val label: String, val albums: List<PhotoprismAlbum>)

@Serializable
data class PhotoprismCollections(val types: List<PhotoprismCollectionType>)

@Serializable
data class PhotoprismPhoto(
    val uid: String,
    /** "image", "video", "live", "raw", … */
    val type: String,
    val title: String? = null,
    /** When it was taken, as Photoprism gives it (ISO 8601). */
    val takenAt: String? = null,
    val hash: String? = null,
    val width: Int = 0,
    val height: Int = 0,
)

@Serializable
data class PhotoprismAlbumPage(
    val album: PhotoprismAlbum,
    val photos: List<PhotoprismPhoto>,
    /** Where the next page starts, if there is more. */
    val nextOffset: Int? = null,
)
