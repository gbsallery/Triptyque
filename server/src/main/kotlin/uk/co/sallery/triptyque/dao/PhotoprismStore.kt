package uk.co.sallery.triptyque.dao

import kotlinx.serialization.Serializable
import java.nio.file.Path

/** The Photoprism server and the app password Triptyque signs in with. Never sent to the browser. */
@Serializable
data class PhotoprismCredentials(val url: String, val appPassword: String)

/** `photoprism.json` in the data directory, readable only by the current user. */
class PhotoprismStore(dataDir: Path) {
    private val file = JsonFile(dataDir, "photoprism.json", PhotoprismCredentials.serializer())

    fun load(): PhotoprismCredentials? = file.read()

    fun save(credentials: PhotoprismCredentials) = file.write(credentials)

    fun clear() = file.delete()
}
