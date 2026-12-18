package uk.co.sallery.triptyque

import io.ktor.client.request.delete
import io.ktor.client.request.get
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import io.ktor.server.testing.ApplicationTestBuilder
import io.ktor.server.testing.testApplication
import uk.co.sallery.triptyque.dao.CredentialStore
import uk.co.sallery.triptyque.dao.MeuralCredentials
import uk.co.sallery.triptyque.logic.Devices
import uk.co.sallery.triptyque.meural.FakeMeural
import kotlin.io.path.createTempDirectory
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull

class ApplicationTest {
    private val store = CredentialStore(createTempDirectory("triptyque-app-test"))
    private val fake = FakeMeural()

    private fun ApplicationTestBuilder.app() =
        application { triptyque(allowedHosts = emptyList(), devices = Devices(fake.client(), store)) }

    private suspend fun ApplicationTestBuilder.signIn(password: String) =
        client.post("/api/meural/account") {
            contentType(ContentType.Application.Json)
            setBody("""{"username":"me@example.com","password":"$password"}""")
        }

    @Test
    fun `status endpoint reports ok`() = testApplication {
        app()
        val response = client.get("/api/status")
        assertEquals(HttpStatusCode.OK, response.status)
        assertContains(response.bodyAsText(), "\"status\":\"ok\"")
    }

    @Test
    fun `devices before connecting is a conflict`() = testApplication {
        app()
        assertEquals(HttpStatusCode.Conflict, client.get("/api/devices").status)
        assertContains(client.get("/api/meural/account").bodyAsText(), "\"connected\":false")
    }

    @Test
    fun `signing in stores the token, not the password, and lists devices`() = testApplication {
        app()

        val response = signIn("secret")

        assertEquals(HttpStatusCode.OK, response.status)
        assertContains(response.bodyAsText(), "\"name\":\"Left\"")
        assertEquals(MeuralCredentials("me@example.com", "tok123"), store.load())
        assertContains(client.get("/api/meural/account").bodyAsText(), "\"username\":\"me@example.com\"")
        assertContains(client.get("/api/devices").bodyAsText(), "\"currentImage\":\"https://img.test/2.jpeg\"")
    }

    @Test
    fun `a wrong password is unauthorised and stores nothing`() = testApplication {
        app()
        val response = signIn("wrong")
        assertEquals(HttpStatusCode.Unauthorized, response.status)
        assertNull(store.load())
    }

    @Test
    fun `a stale stored token is reported as unauthorised`() = testApplication {
        app()
        store.save(MeuralCredentials("me@example.com", "stale"))
        assertEquals(HttpStatusCode.Unauthorized, client.get("/api/devices").status)
    }

    @Test
    fun `disconnecting forgets the credentials`() = testApplication {
        app()
        signIn("secret")
        assertEquals(HttpStatusCode.NoContent, client.delete("/api/meural/account").status)
        assertNull(store.load())
        assertFalse(client.get("/api/meural/account").bodyAsText().contains("me@example.com"))
    }
}
