package uk.co.sallery.triptyque.dao

import java.nio.file.Files
import java.nio.file.attribute.PosixFilePermissions
import kotlin.io.path.createTempDirectory
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class CredentialStoreTest {
    private val dir = createTempDirectory("triptyque-test").resolve("data")
    private val store = CredentialStore(dir)

    @Test
    fun `saves, loads and clears credentials`() {
        assertNull(store.load())

        store.save(MeuralCredentials("me@example.com", "tok"))
        assertEquals(MeuralCredentials("me@example.com", "tok"), store.load())

        store.clear()
        assertNull(store.load())
    }

    @Test
    fun `credentials file is readable only by its owner`() {
        store.save(MeuralCredentials("me@example.com", "tok"))

        val permissions = Files.getPosixFilePermissions(dir.resolve("meural-credentials.json"))
        assertEquals("rw-------", PosixFilePermissions.toString(permissions))
    }
}
