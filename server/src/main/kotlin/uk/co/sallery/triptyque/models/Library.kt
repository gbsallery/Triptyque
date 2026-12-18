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
