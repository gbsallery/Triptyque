package uk.co.sallery.triptyque.dao

import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import kotlin.io.path.exists
import kotlin.io.path.readBytes

/** Small JPEG previews of library items, one file per item id under `thumbs/`. */
class ThumbnailStore(dataDir: Path) {
    private val dir = dataDir.resolve("thumbs")

    fun get(id: Long): ByteArray? = file(id).takeIf { it.exists() }?.readBytes()

    fun put(id: Long, jpeg: ByteArray) {
        Files.createDirectories(dir)
        val temp = Files.createTempFile(dir, "$id", ".tmp")
        Files.write(temp, jpeg)
        Files.move(temp, file(id), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
    }

    private fun file(id: Long) = dir.resolve("$id.jpg")
}
