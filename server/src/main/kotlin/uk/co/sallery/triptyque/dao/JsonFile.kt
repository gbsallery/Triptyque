package uk.co.sallery.triptyque.dao

import kotlinx.serialization.KSerializer
import kotlinx.serialization.json.Json
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.nio.file.attribute.PosixFilePermissions
import kotlin.io.path.exists
import kotlin.io.path.readText

/**
 * A JSON document in Triptyque's local data directory, readable only by the current user.
 * Writes go to a temporary file first and are then moved into place, so a crash never leaves half a file.
 */
class JsonFile<T>(dataDir: Path, name: String, private val serializer: KSerializer<T>) {
    private val dir = dataDir
    private val file = dataDir.resolve(name)
    private val json = Json { prettyPrint = true; ignoreUnknownKeys = true }

    /** The stored value, or null if there is none or it cannot be read (e.g. written by an incompatible version). */
    fun read(): T? = if (file.exists()) runCatching { json.decodeFromString(serializer, file.readText()) }.getOrNull() else null

    fun write(value: T) {
        Files.createDirectories(dir)
        restrict(dir, "rwx------")
        val temp = Files.createTempFile(dir, file.fileName.toString(), ".tmp")
        restrict(temp, "rw-------")
        Files.writeString(temp, json.encodeToString(serializer, value))
        Files.move(temp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
    }

    fun delete() {
        Files.deleteIfExists(file)
    }

    private fun restrict(path: Path, permissions: String) {
        if (path.fileSystem.supportedFileAttributeViews().contains("posix")) {
            Files.setPosixFilePermissions(path, PosixFilePermissions.fromString(permissions))
        }
    }
}
