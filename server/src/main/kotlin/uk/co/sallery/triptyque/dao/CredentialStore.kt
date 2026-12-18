package uk.co.sallery.triptyque.dao

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.nio.file.attribute.PosixFilePermissions
import kotlin.io.path.exists
import kotlin.io.path.readText

/**
 * Meural session kept on this machine. Holds tokens, never the password: when the refresh token stops
 * working the user signs in again. [trustId] identifies this installation to NETGEAR, so a trusted
 * installation is less likely to be asked for a verification code.
 */
@Serializable
data class MeuralCredentials(
    val username: String,
    val accessToken: String,
    val refreshToken: String,
    /** Epoch seconds. */
    val expiresAt: Long,
    val trustId: String,
)

/** Reads and writes [MeuralCredentials] as a JSON file readable only by the current user. */
class CredentialStore(dataDir: Path) {
    private val dir = dataDir
    private val file = dataDir.resolve("meural-credentials.json")
    private val json = Json { prettyPrint = true; ignoreUnknownKeys = true }

    /** The stored session, or null if there is none or it was written by an older, incompatible version. */
    fun load(): MeuralCredentials? =
        if (file.exists()) runCatching { json.decodeFromString<MeuralCredentials>(file.readText()) }.getOrNull() else null

    fun save(credentials: MeuralCredentials) {
        Files.createDirectories(dir)
        restrict(dir, "rwx------")
        val temp = Files.createTempFile(dir, "credentials", ".tmp")
        restrict(temp, "rw-------")
        Files.writeString(temp, json.encodeToString(MeuralCredentials.serializer(), credentials))
        Files.move(temp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
    }

    fun clear() {
        Files.deleteIfExists(file)
    }

    private fun restrict(path: Path, permissions: String) {
        if (path.fileSystem.supportedFileAttributeViews().contains("posix")) {
            Files.setPosixFilePermissions(path, PosixFilePermissions.fromString(permissions))
        }
    }
}
