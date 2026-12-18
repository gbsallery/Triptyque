package uk.co.sallery.triptyque.models

import kotlinx.serialization.Serializable

/** One piece of media the user's canvases could display. */
@Serializable
data class LibraryItem(
    val id: Long,
    val title: String?,
    val artist: String?,
    val year: String?,
    /** "image" or "video". */
    val type: String?,
    val orientation: String?,
    /** Names of the collections it appears in: "Your uploads", galleries and albums. */
    val collections: List<String>,
    /** The one canvas that can show it (an SD-card video plays only on the canvas holding the card), if any. */
    val onlyOn: Long? = null,
    /** For each collection (by id) where it's in a triptych: that triptych's items, in order. */
    val triptychs: Map<String, List<Long>> = emptyMap(),
)

/** Progress of a library refresh. [expected] grows as each collection reports its size. */
@Serializable
data class LibraryProgress(val phase: String, val fetched: Int, val expected: Int)

@Serializable
data class LibraryView(
    /** "ready", "refreshing" or "failed". */
    val status: String,
    /** Epoch seconds of the last complete refresh, if any. */
    val updatedAt: Long?,
    val progress: LibraryProgress? = null,
    val error: String? = null,
    val items: List<LibraryItem>,
)

/** One piece of metadata, e.g. "Category names": ["Landscape", "Baroque and Rococo"]. */
@Serializable
data class MetadataField(val key: String, val label: String, val values: List<String>)

@Serializable
data class LibraryItemDetail(val item: LibraryItem, val metadata: List<MetadataField>)

/** How many of the library's items have a field, how varied it is, and its commonest values with counts. */
@Serializable
data class FieldCoverage(val key: String, val label: String, val items: Int, val distinct: Int, val common: List<String>)

@Serializable
data class MetadataOverview(val items: Int, val fields: List<FieldCoverage>)
