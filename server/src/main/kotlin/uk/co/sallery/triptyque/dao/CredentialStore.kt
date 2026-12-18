package uk.co.sallery.triptyque.dao

import kotlinx.serialization.Serializable
import java.nio.file.Path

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

/** Stores [MeuralCredentials] in `meural-credentials.json`, readable only by the current user. */
class CredentialStore(dataDir: Path) {
    private val file = JsonFile(dataDir, "meural-credentials.json", MeuralCredentials.serializer())

    /** The stored session, or null if there is none or it was written by an older, incompatible version. */
    fun load(): MeuralCredentials? = file.read()

    fun save(credentials: MeuralCredentials) = file.write(credentials)

    fun clear() = file.delete()
}
