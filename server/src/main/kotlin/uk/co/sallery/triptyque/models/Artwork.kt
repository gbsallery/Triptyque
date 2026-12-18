package uk.co.sallery.triptyque.models

import kotlinx.serialization.Serializable
import uk.co.sallery.triptyque.meural.MeuralItem

/** What a canvas is showing, with the background text Meural holds for it. */
@Serializable
data class NowShowing(
    /** "frame" when the canvas answered on the local network; "cloud" when Meural's last report was used. */
    val source: String,
    val galleryName: String? = null,
    val artwork: Artwork? = null,
)

@Serializable
data class Artwork(
    val id: Long,
    val title: String?,
    val artist: String?,
    val year: String?,
    val medium: String?,
    val dimensions: String?,
    val copyright: String?,
    /** Background text, in Markdown. */
    val description: String?,
    /** "image" or "video"; a video's [image] is an animated GIF. */
    val type: String?,
    /** Signed URL of the image itself (expires after a few hours). */
    val image: String?,
)

private fun String?.clean() = this?.trim()?.takeUnless { it.isEmpty() || it == "None" }

fun MeuralItem.toArtwork() = Artwork(
    id = id,
    title = name.clean(),
    artist = artistName.clean() ?: author.clean(),
    year = year.clean(),
    medium = medium.clean(),
    dimensions = dimensions.clean(),
    copyright = copyright.clean(),
    description = description.clean(),
    type = type.clean(),
    image = image.clean(),
)
