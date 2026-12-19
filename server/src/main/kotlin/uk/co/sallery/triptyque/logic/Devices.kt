package uk.co.sallery.triptyque.logic

import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import uk.co.sallery.triptyque.dao.CredentialStore
import uk.co.sallery.triptyque.dao.MeuralCredentials
import uk.co.sallery.triptyque.meural.MeuralAuthException
import uk.co.sallery.triptyque.meural.MeuralClient
import uk.co.sallery.triptyque.meural.MeuralDevice
import uk.co.sallery.triptyque.meural.MeuralItem
import uk.co.sallery.triptyque.meural.NetgearAuth
import uk.co.sallery.triptyque.meural.PendingChallenge
import uk.co.sallery.triptyque.meural.SignInOutcome
import uk.co.sallery.triptyque.models.Account
import uk.co.sallery.triptyque.models.ConnectResult
import uk.co.sallery.triptyque.models.Device
import uk.co.sallery.triptyque.models.toDevice
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/** Thrown when an operation needs a Meural account but none has been connected yet. */
class NotConnectedException : Exception("No Meural account is connected")

/** Connecting a Meural account (via NETGEAR sign-in) and discovering its canvases. */
class Devices(
    private val meural: MeuralClient,
    private val netgear: NetgearAuth,
    private val store: CredentialStore,
    private val clock: Clock = Clock.systemUTC(),
) {
    private data class Pending(val challenge: PendingChallenge, val startedAt: Instant)

    private val pending = ConcurrentHashMap<String, Pending>()

    /** Each canvas's orientation as its own sensor last read it: Meural's record lags when a canvas is turned. */
    private val sensed = ConcurrentHashMap<Long, String>()

    /** Records what a canvas's sensor reads ("portrait" or "landscape"); [list] reports it from then on. */
    fun sensed(deviceId: Long, orientation: String) {
        sensed[deviceId] = orientation
    }
    private val refreshLock = Mutex()

    fun account(): Account = store.load()?.let { Account(connected = true, username = it.username) }
        ?: Account(connected = false)

    /** Starts a NETGEAR sign-in. Either connects straight away or asks for a verification code. */
    suspend fun connect(username: String, password: String): ConnectResult {
        val trustId = store.load()?.trustId ?: UUID.randomUUID().toString()
        val email = username.trim()
        return complete(email, trustId, netgear.signIn(email, password, trustId))
    }

    /** Answers the verification-code challenge returned by [connect]. */
    suspend fun answer(challengeId: String, code: String): ConnectResult {
        val waiting = pending.remove(challengeId)
            ?.takeIf { Duration.between(it.startedAt, clock.instant()) < CHALLENGE_LIFETIME }
            ?: throw MeuralAuthException("That sign-in has expired; please start again")
        val challenge = waiting.challenge
        return complete(challenge.username, challenge.trustId, netgear.answer(challenge, code.trim()))
    }

    suspend fun list(): List<Device> = meuralDevices().map { d ->
        d.toDevice().let { device -> sensed[device.id]?.let { device.copy(orientation = it) } ?: device }
    }

    /** The account's canvases as Meural reports them, including fields the UI doesn't see. */
    suspend fun meuralDevices(): List<MeuralDevice> = withToken { meural.devices(it) }

    /** Details of one artwork in the Meural library. */
    suspend fun item(id: Long): MeuralItem = withToken { meural.item(it, id) }

    /**
     * Runs [call] with a current access token, refreshing it first if it is about to expire, and once more
     * if Meural rejects it anyway.
     */
    /** Runs [call] against the Meural API with a current access token (see [withToken]). */
    suspend fun <T> withMeural(call: suspend MeuralClient.(token: String) -> T): T = withToken { meural.call(it) }

    private suspend fun <T> withToken(call: suspend (String) -> T): T {
        var credentials = store.load() ?: throw NotConnectedException()
        if (credentials.expiresAt <= clock.instant().epochSecond + EXPIRY_MARGIN_SECONDS) {
            credentials = refresh(credentials)
        }
        return try {
            call(credentials.accessToken)
        } catch (_: MeuralAuthException) {
            call(refresh(credentials).accessToken)
        }
    }

    fun disconnect() = store.clear()

    private suspend fun complete(username: String, trustId: String, outcome: SignInOutcome): ConnectResult = when (outcome) {
        is SignInOutcome.SignedIn -> {
            val tokens = outcome.tokens
            val devices = meural.devices(tokens.accessToken)
            store.save(MeuralCredentials(username, tokens.accessToken, tokens.refreshToken, tokens.expiresAt, trustId))
            ConnectResult.connected(devices.map { it.toDevice() })
        }
        is SignInOutcome.ChallengeRequired -> {
            val id = UUID.randomUUID().toString()
            pending[id] = Pending(outcome.challenge, clock.instant())
            ConnectResult.challenge(id, outcome.challenge.name, outcome.challenge.destination)
        }
    }

    private suspend fun refresh(stale: MeuralCredentials): MeuralCredentials = refreshLock.withLock {
        val current = store.load() ?: throw NotConnectedException()
        if (current.accessToken != stale.accessToken) return current // another request already refreshed
        val tokens = netgear.refresh(current.refreshToken)
        current.copy(accessToken = tokens.accessToken, refreshToken = tokens.refreshToken, expiresAt = tokens.expiresAt)
            .also(store::save)
    }

    private companion object {
        val CHALLENGE_LIFETIME: Duration = Duration.ofMinutes(10)
        const val EXPIRY_MARGIN_SECONDS = 60
    }
}
