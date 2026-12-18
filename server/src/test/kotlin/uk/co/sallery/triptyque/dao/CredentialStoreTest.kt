package uk.co.sallery.triptyque.dao

import java.nio.file.Files
import java.nio.file.attribute.PosixFilePermissions
import kotlin.io.path.createTempDirectory
import kotlin.io.path.writeText
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class CredentialStoreTest {
    private val dir = createTempDirectory("triptyque-test").resolve("data")
    private val store = CredentialStore(dir)
    private val credentials = MeuralCredentials("me@example.com", "access", "refresh", 123, "trust")

    @Test
    fun `saves, loads and clears credentials`() {
        assertNull(store.load())

        store.save(credentials)
        assertEquals(credentials, store.load())

        store.clear()
        assertNull(store.load())
    }

    @Test
    fun `credentials file is readable only by its owner`() {
        store.save(credentials)

        val permissions = Files.getPosixFilePermissions(dir.resolve("meural-credentials.json"))
        assertEquals("rw-------", PosixFilePermissions.toString(permissions))
    }

    @Test
    fun `a file from an older version counts as not connected`() {
        Files.createDirectories(dir)
        dir.resolve("meural-credentials.json").writeText("""{"username":"me@example.com","token":"legacy"}""")

        assertNull(store.load())
    }
}
