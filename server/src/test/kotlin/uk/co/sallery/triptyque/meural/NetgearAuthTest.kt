package uk.co.sallery.triptyque.meural

import kotlinx.coroutines.test.runTest
import uk.co.sallery.triptyque.meural.FakeCloud.Flow
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs

class NetgearAuthTest {
    private val trust = "trust-1"

    @Test
    fun `password answers the custom challenge and tokens are exchanged`() = runTest {
        val cloud = FakeCloud()

        val outcome = cloud.netgear().signIn(cloud.email, cloud.password, trust)

        val tokens = assertIs<SignInOutcome.SignedIn>(outcome).tokens
        assertEquals(MeuralTokens("access-1", "refresh-1", 1_000_000 + 3600), tokens)
    }

    @Test
    fun `an emailed code is returned as a challenge and can be answered`() = runTest {
        val cloud = FakeCloud(flow = Flow.EMAIL_CODE)
        val auth = cloud.netgear()

        val challenge = assertIs<SignInOutcome.ChallengeRequired>(auth.signIn(cloud.email, cloud.password, trust)).challenge
        assertEquals("EMAIL_OTP", challenge.name)
        assertEquals("m***@e***.com", challenge.destination)

        assertIs<SignInOutcome.SignedIn>(auth.answer(challenge, cloud.code))
    }

    @Test
    fun `a wrong code is an auth failure`() = runTest {
        val cloud = FakeCloud(flow = Flow.EMAIL_CODE)
        val auth = cloud.netgear()
        val challenge = (auth.signIn(cloud.email, cloud.password, trust) as SignInOutcome.ChallengeRequired).challenge

        val error = assertFailsWith<MeuralAuthException> { auth.answer(challenge, "000000") }
        assertEquals("That verification code is wrong or has expired", error.message)
    }

    @Test
    fun `unmigrated accounts fall back to password auth`() = runTest {
        val cloud = FakeCloud(flow = Flow.MIGRATION)

        assertIs<SignInOutcome.SignedIn>(cloud.netgear().signIn(cloud.email, cloud.password, trust))
        assertEquals(
            listOf("InitiateAuth", "InitiateAuth"),
            cloud.log.filter { it.startsWith("cognito") }.map { it.substringAfter(' ') },
        )
    }

    @Test
    fun `a wrong password is an auth failure`() = runTest {
        val cloud = FakeCloud()
        assertFailsWith<MeuralAuthException> { cloud.netgear().signIn(cloud.email, "wrong", trust) }
    }

    @Test
    fun `a WAF block is reported as blocked`() = runTest {
        val cloud = FakeCloud(flow = Flow.WAF)
        assertFailsWith<MeuralBlockedException> { cloud.netgear().signIn(cloud.email, cloud.password, trust) }
    }

    @Test
    fun `refresh issues new tokens`() = runTest {
        val cloud = FakeCloud()
        val auth = cloud.netgear()
        auth.signIn(cloud.email, cloud.password, trust)

        assertEquals("access-2", auth.refresh("refresh-1").accessToken)
        assertFailsWith<MeuralAuthException> { auth.refresh("refresh-1") }
    }
}
