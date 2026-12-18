package uk.co.sallery.triptyque.logic

import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import org.slf4j.LoggerFactory
import uk.co.sallery.triptyque.dao.JsonFile
import uk.co.sallery.triptyque.photoprism.PhotoprismException
import java.nio.file.Path
import java.time.Clock

/**
 * [Frames] that put a Photoprism photo on Meural the first time a schedule shows it: an id below zero stands for a
 * photo ([Curation.photoId]); [photo] says which, and [upload] gives its Meural item, uploading it if need be.
 */
class UploadingFrames(
    private val frames: Frames,
    private val photo: (Long) -> PhotoToUpload?,
    private val upload: suspend (PhotoToUpload) -> Long,
) : Frames by frames {
    override suspend fun show(deviceId: Long, itemId: Long) {
        if (itemId >= 0) return frames.show(deviceId, itemId)
        val wanted = photo(itemId) ?: throw ScheduleException("No collection holds photo $itemId any more")
        frames.show(deviceId, upload(wanted))
    }
}

/** A Photoprism photo put on Meural: [itemId] is the Meural item made from it. */
@Serializable
data class PhotoUpload(val photoUid: String, val hash: String, val itemId: Long, val uploadedAt: Long, val bytes: Int)

/** A photo to upload. */
@Serializable
data class PhotoToUpload(val uid: String, val hash: String, val title: String? = null, val width: Int = 0, val height: Int = 0)

@Serializable
data class PhotoUploadsFile(val uploads: Map<String, PhotoUpload> = emptyMap())

/** How long one upload took, step by step. */
@Serializable
data class UploadTiming(
    val photoUid: String,
    val itemId: Long,
    val bytes: Int,
    val fetchMillis: Long,
    val uploadMillis: Long,
    val size: String,
)

/**
 * Puts Photoprism photos on Meural so canvases can show them: fetches each at [SIZE] (big enough for a canvas,
 * far smaller than the original), uploads it as one of the account's items, and remembers which item it became
 * (`photoprism-uploads.json`), so each photo is uploaded once.
 */
class PhotoprismUploads(
    dataDir: Path,
    private val photoprism: Photoprism,
    private val devices: Devices,
    private val clock: Clock = Clock.systemUTC(),
) {
    private val log = LoggerFactory.getLogger(PhotoprismUploads::class.java)
    private val file = JsonFile(dataDir, "photoprism-uploads.json", PhotoUploadsFile.serializer())
    private val lock = Mutex()
    @Volatile private var uploads: Map<String, PhotoUpload> = file.read()?.uploads.orEmpty()

    /** The Meural item a photo became, if it has been uploaded. */
    fun itemFor(photoUid: String): Long? = uploads[photoUid]?.itemId

    fun all(): Collection<PhotoUpload> = uploads.values

    /** Uploads a photo unless it already has been, and returns its Meural item. */
    suspend fun upload(photo: PhotoToUpload): Long = uploads[photo.uid]?.itemId ?: timedUpload(photo).itemId

    /** Uploads a photo (again, even if it has been) and says how long each step took. */
    suspend fun timedUpload(photo: PhotoToUpload): UploadTiming {
        val (photoUid, hash, title) = photo
        val size = sizeFor(photo.width, photo.height)
        val started = clock.millis()
        val jpeg = photoprism.image(hash, size) ?: throw PhotoprismException("Photoprism has no $size image of $photoUid")
        val fetched = clock.millis()
        val item = devices.withMeural { uploadImage(it, jpeg, "$photoUid.jpg", title) }
        val done = clock.millis()
        val upload = PhotoUpload(photoUid, hash, item.id, clock.instant().epochSecond, jpeg.size)
        lock.withLock {
            uploads = uploads + (photoUid to upload)
            file.write(PhotoUploadsFile(uploads))
        }
        log.info("Uploaded Photoprism photo {} as Meural item {}: {} at {} bytes, fetched in {} ms, uploaded in {} ms",
            photoUid, item.id, size, jpeg.size, fetched - started, done - fetched)
        return UploadTiming(photoUid, item.id, jpeg.size, fetched - started, done - fetched, size)
    }

    /** Deletes a photo's Meural item and forgets it. */
    suspend fun remove(photoUid: String) {
        val upload = uploads[photoUid] ?: return
        devices.withMeural { deleteItem(it, upload.itemId) }
        lock.withLock {
            uploads = uploads - photoUid
            file.write(PhotoUploadsFile(uploads))
        }
    }

    companion object {
        /** Photoprism's fitted sizes, smallest first: each fits a photo inside the box, never enlarging it. */
        private val SIZES = listOf(
            "fit_1280" to (1280 to 1024),
            "fit_1920" to (1920 to 1200),
            "fit_2560" to (2560 to 1600),
            "fit_4096" to (4096 to 4096),
        )

        /**
         * The smallest of Photoprism's sizes that still fills a 1920 × 1080 canvas turned the photo's way up (a
         * square photo: either way), so the canvas never enlarges it. Unknown dimensions get the largest.
         */
        fun sizeFor(width: Int, height: Int): String {
            if (width <= 0 || height <= 0) return SIZES.last().first
            val (canvasW, canvasH) = when {
                width > height -> 1920 to 1080
                width < height -> 1080 to 1920
                else -> 1920 to 1920
            }
            val needed = minOf(1.0, maxOf(canvasW.toDouble() / width, canvasH.toDouble() / height))
            return SIZES.firstOrNull { (_, box) ->
                minOf(1.0, box.first.toDouble() / width, box.second.toDouble() / height) >= needed - 1e-9
            }?.first ?: SIZES.last().first
        }
    }
}
