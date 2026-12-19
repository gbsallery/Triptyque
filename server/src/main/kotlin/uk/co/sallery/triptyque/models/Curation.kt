package uk.co.sallery.triptyque.models

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** Where a Triptyque Collection's items come from. */
@Serializable
enum class SourceKind {
    /** A collection in the Library (uploads, a gallery or an album); [CurationSource.ref] is its name. */
    @SerialName("library-collection") LIBRARY_COLLECTION,

    /** A playlist of Meural membership art; ref is its id. */
    @SerialName("meural-playlist") MEURAL_PLAYLIST,

    /** One Meural item (an upload or a membership artwork); ref is its id. */
    @SerialName("meural-item") MEURAL_ITEM,

    /** A Photoprism album, moment, place, month or folder; ref is its uid. */
    @SerialName("photoprism-album") PHOTOPRISM_ALBUM,

    /** The videos on a canvas's SD card; ref is the canvas's id. They play only on that canvas. */
    @SerialName("sd-card") SD_CARD,

    /** One video on a canvas's SD card; ref is "<canvas id>:<video key>". It plays only on that canvas. */
    @SerialName("sd-video") SD_VIDEO,
}

@Serializable
data class CurationSource(val kind: SourceKind, val ref: String, val title: String)

/** A collection made in Triptyque from other collections and items, minus the items left out. Schedules play these. */
@Serializable
data class TriptyqueCollection(
    val id: String,
    val name: String,
    val sources: List<CurationSource> = emptyList(),
    /** Keys ([CuratedItem.key]) of items not to show. */
    val excluded: List<String> = emptyList(),
    /** Sets of up to [TRIPTYCH_SIZE] item keys shown together, one per canvas, in the order the canvases hang. */
    val triptychs: List<List<String>> = emptyList(),
)

const val TRIPTYCH_SIZE = 3

/** A click on an item while defining triptychs. */
@Serializable
data class TriptychClick(val key: String)

/** One item a Triptyque Collection holds. */
@Serializable
data class CuratedItem(
    /** "meural:<id>", "photoprism:<uid>" or "sdcard:<canvas id>:<key>". */
    val key: String,
    val title: String?,
    val artist: String? = null,
    /** "image" or "video". */
    val type: String? = null,
    /** "portrait", "landscape" or "square", if known. */
    val orientation: String? = null,
    /** Where its thumbnail is served, under /api. */
    val thumb: String? = null,
    /** The Meural item to show, if it can be shown (Photoprism photos can't until they are uploaded to Meural). */
    val meuralId: Long? = null,
    /** Which of the collection's sources it came from. */
    val source: String,
    /** A Photoprism photo's hash and size, for uploading it to Meural when it's first shown. */
    val photoHash: String? = null,
    val width: Int? = null,
    val height: Int? = null,
    /** An SD-card video's canvas and its place ([uk.co.sallery.triptyque.meural.SdVideo.key]) on that canvas's card. */
    val sdCanvas: Long? = null,
    val sdKey: Int? = null,
)

@Serializable
data class CollectionSummary(
    val collection: TriptyqueCollection,
    val itemCount: Int,
    /** Items a schedule can play: not left out, and on Meural or a Photoprism photo (uploaded when first shown). */
    val playableCount: Int,
    /** Sources that couldn't be read last time, with why. */
    val problems: List<String> = emptyList(),
)

@Serializable
data class CollectionItems(val collection: TriptyqueCollection, val items: List<CuratedItem>)

@Serializable
data class NewCollection(val name: String)

/** How much of the Meural account's upload storage is used, in megabytes. */
@Serializable
data class MeuralStorage(val usedMb: Long, val totalMb: Long)

@Serializable
data class Exclusion(val key: String, val excluded: Boolean)
