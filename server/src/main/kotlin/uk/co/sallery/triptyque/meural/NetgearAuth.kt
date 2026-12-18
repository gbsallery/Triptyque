package uk.co.sallery.triptyque.meural

import io.ktor.client.HttpClient
import io.ktor.client.engine.HttpClientEngine
import io.ktor.client.engine.cio.CIO
import io.ktor.client.request.header
import io.ktor.client.request.parameter
import io.ktor.client.request.request
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.content.TextContent
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.isSuccess
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import org.slf4j.LoggerFactory
import java.time.Clock
import java.util.Base64

/** Meural API tokens issued through NETGEAR Accounts. [expiresAt] is in epoch seconds. */
data class MeuralTokens(val accessToken: String, val refreshToken: String, val expiresAt: Long)

/** A Cognito challenge (typically a one-time code) that the user must answer. */
data class PendingChallenge(
    val username: String,
    val session: String,
    val name: String,
    val parameters: Map<String, String>,
    val attempt: Int,
    val trustId: String,
) {
    /** Where the code was sent, as Cognito (redacted) reports it, if it says. */
    val destination: String?
        get() = listOf("CODE_DELIVERY_DESTINATION", "deliveryDestination", "email", "phone_number")
            .firstNotNullOfOrNull { parameters[it]?.takeIf(String::isNotBlank) }
}

sealed interface SignInOutcome {
    data class SignedIn(val tokens: MeuralTokens) : SignInOutcome
    data class ChallengeRequired(val challenge: PendingChallenge) : SignInOutcome
}

/**
 * Signs in to a NETGEAR account (AWS Cognito) and exchanges the result for Meural tokens.
 *
 * 1. Cognito `InitiateAuth` with `CUSTOM_AUTH`; accounts not yet migrated fall back to `USER_PASSWORD_AUTH`.
 * 2. The first `CUSTOM_CHALLENGE` is answered with the password; any further challenge (email/SMS code,
 *    authenticator) is returned to the caller to ask the user.
 * 3. The Cognito access token is exchanged at NETGEAR Accounts for Meural access and refresh tokens.
 */
class NetgearAuth(
    private val config: MeuralConfig,
    engine: HttpClientEngine = CIO.create(),
    private val clock: Clock = Clock.systemUTC(),
) {
    private val http = HttpClient(engine) { expectSuccess = false }
    private val json = Json { ignoreUnknownKeys = true }
    private val log = LoggerFactory.getLogger(NetgearAuth::class.java)

    suspend fun signIn(username: String, password: String, trustId: String): SignInOutcome {
        val response = try {
            initiateAuth("CUSTOM_AUTH", mapOf("USERNAME" to username), trustId)
        } catch (e: HttpFailure) {
            if (!e.isUserMigration()) throw e.toAuthError("sign in")
            log.info("NETGEAR account needs the password-auth migration fallback")
            try {
                initiateAuth("USER_PASSWORD_AUTH", mapOf("USERNAME" to username, "PASSWORD" to password), trustId)
            } catch (fallback: HttpFailure) {
                throw fallback.toAuthError("sign in")
            }
        }
        return finish(response, username, attempt = 0, password = password, trustId = trustId)
    }

    suspend fun answer(challenge: PendingChallenge, answer: String): SignInOutcome {
        val response = try {
            respondToChallenge(challenge, answer)
        } catch (e: HttpFailure) {
            throw e.toAuthError("verify the code", rejected = "That verification code is wrong or has expired")
        }
        return finish(response, challenge.username, challenge.attempt, password = null, trustId = challenge.trustId)
    }

    suspend fun refresh(refreshToken: String): MeuralTokens {
        val body = try {
            request(
                HttpMethod.Get, "${config.accountsUrl}/api/getAccessToken",
                headers = mapOf(
                    HttpHeaders.Authorization to "Bearer $refreshToken",
                    "appkey" to config.oauthClientId,
                    HttpHeaders.Accept to "application/json",
                ),
            )
        } catch (e: HttpFailure) {
            throw e.toAuthError("refresh the Meural session", rejected = "Your Meural sign-in has expired; please sign in again")
        }
        return parseTokens(body, existingRefreshToken = refreshToken)
    }

    private suspend fun finish(
        initial: JsonObject,
        username: String,
        attempt: Int,
        password: String?,
        trustId: String,
    ): SignInOutcome {
        var response = initial
        var count = attempt
        while ("AuthenticationResult" !in response) {
            count++
            val name = response.string("ChallengeName")
            val session = response.string("Session")
            if (name == null || session == null) {
                throw MeuralAuthException("NETGEAR returned neither tokens nor a challenge we understand")
            }
            val parameters = (response["ChallengeParameters"] as? JsonObject)
                ?.mapValues { (_, v) -> (v as? JsonPrimitive)?.contentOrNull ?: v.toString() }
                .orEmpty()
            val challenge = PendingChallenge(username, session, name, parameters, count, trustId)
            log.info("NETGEAR sign-in challenge {} (step {})", name, count)

            if (password != null && passwordAnswers(challenge)) {
                response = try {
                    respondToChallenge(challenge, password)
                } catch (e: HttpFailure) {
                    throw e.toAuthError("sign in")
                }
                continue
            }
            return SignInOutcome.ChallengeRequired(challenge)
        }
        val cognitoToken = response["AuthenticationResult"]?.jsonObject?.string("AccessToken")
            ?: throw MeuralAuthException("NETGEAR did not return an access token")
        return SignInOutcome.SignedIn(exchange(cognitoToken))
    }

    private suspend fun exchange(cognitoToken: String): MeuralTokens = try {
        val authorize = request(
            HttpMethod.Get, "${config.accountsUrl}/api/oauth/authorize",
            query = mapOf("client_id" to config.oauthClientId),
            headers = mapOf(HttpHeaders.Authorization to "Bearer $cognitoToken", HttpHeaders.Accept to "application/json"),
        ).unwrap()
        val code = authorize.string("code") ?: authorize.string("authorizationCode")
            ?: throw MeuralAuthException("NETGEAR did not return an authorisation code")
        val token = request(
            HttpMethod.Get, "${config.accountsUrl}/api/oauth/token",
            query = mapOf("code" to code),
            headers = mapOf(HttpHeaders.Accept to "application/json"),
        )
        parseTokens(token)
    } catch (e: HttpFailure) {
        throw e.toAuthError("exchange the NETGEAR token for Meural access")
    }

    private suspend fun initiateAuth(flow: String, parameters: Map<String, String>, trustId: String) =
        cognito("InitiateAuth", buildJsonObject {
            put("AuthFlow", flow)
            put("ClientId", config.cognitoClientId)
            putJsonObject("AuthParameters") { parameters.forEach { (k, v) -> put(k, v) } }
            putClientMetadata(trustId)
        })

    private suspend fun respondToChallenge(challenge: PendingChallenge, answer: String) =
        cognito("RespondToAuthChallenge", buildJsonObject {
            put("ChallengeName", challenge.name)
            put("ClientId", config.cognitoClientId)
            put("Session", challenge.session)
            putJsonObject("ChallengeResponses") {
                put("USERNAME", challenge.username)
                put(RESPONSE_KEYS[challenge.name] ?: "ANSWER", answer)
            }
            putClientMetadata(challenge.trustId)
        })

    private fun kotlinx.serialization.json.JsonObjectBuilder.putClientMetadata(trustId: String) =
        putJsonObject("ClientMetadata") {
            put("trustID", trustId)
            put("sourceEvent", "login")
            put("language", "en-US")
            put("appType", "meural")
        }

    private suspend fun cognito(target: String, payload: JsonObject) = request(
        HttpMethod.Post, config.cognitoUrl,
        headers = mapOf("X-Amz-Target" to "AWSCognitoIdentityProviderService.$target"),
        body = TextContent(payload.toString(), AMZ_JSON),
    )

    private suspend fun request(
        method: HttpMethod,
        url: String,
        query: Map<String, String> = emptyMap(),
        headers: Map<String, String> = emptyMap(),
        body: TextContent? = null,
    ): JsonObject {
        val response = try {
            http.request(url) {
                this.method = method
                query.forEach { (k, v) -> parameter(k, v) }
                headers.forEach { (k, v) -> header(k, v) }
                body?.let { setBody(it) }
            }
        } catch (e: Exception) {
            throw MeuralException("Could not reach NETGEAR: ${e.message}")
        }
        val text = response.bodyAsText()
        if (!response.status.isSuccess()) throw HttpFailure(response.status.value, text)
        return runCatching { json.parseToJsonElement(text) }.getOrNull() as? JsonObject
            ?: throw MeuralException("NETGEAR returned an unexpected response")
    }

    private fun parseTokens(response: JsonObject, existingRefreshToken: String? = null): MeuralTokens {
        val body = response.unwrap()
        val access = body.string("access_token") ?: body.string("accessToken") ?: body.string("token")
        val refresh = body.string("refresh_token") ?: body.string("refreshToken") ?: existingRefreshToken
        if (access == null || refresh == null) throw MeuralAuthException("NETGEAR returned an incomplete Meural session")
        val expiresIn = (body["expires_in"] ?: body["expiresIn"])?.jsonPrimitive?.longOrNull ?: 3600
        val expiresAt = jwtExpiry(access) ?: (clock.instant().epochSecond + expiresIn)
        return MeuralTokens(access, refresh, expiresAt)
    }

    private fun HttpFailure.toAuthError(
        action: String,
        rejected: String = "NETGEAR did not accept that email and password",
    ): Exception {
        log.warn("NETGEAR failed to {}: HTTP {} {}", action, status, body.take(300))
        val lower = body.lowercase()
        return when {
            "forbiddenexception" in lower || "waf" in lower ||
                (status == 403 && listOf("request blocked", "cloudfront", "<html").any { it in lower }) ->
                MeuralBlockedException("NETGEAR blocked the request from this network. Try again later, or from another network.")
            status == 429 || status >= 500 -> MeuralException("NETGEAR sign-in is temporarily unavailable (HTTP $status)")
            else -> MeuralAuthException(rejected)
        }
    }

    private class HttpFailure(val status: Int, val body: String) : Exception("HTTP $status") {
        fun isUserMigration() = body.lowercase().let { "user_not_found" in it || "usernotfoundexception" in it }
    }

    private companion object {
        val AMZ_JSON = ContentType("application", "x-amz-json-1.1")

        val RESPONSE_KEYS = mapOf(
            "EMAIL_MFA" to "EMAIL_MFA_CODE",
            "EMAIL_OTP" to "EMAIL_OTP_CODE",
            "SMS_MFA" to "SMS_MFA_CODE",
            "SMS_OTP" to "SMS_OTP_CODE",
            "SOFTWARE_TOKEN_MFA" to "SOFTWARE_TOKEN_MFA_CODE",
            "NEW_PASSWORD_REQUIRED" to "NEW_PASSWORD",
        )

        /**
         * NETGEAR's CUSTOM_AUTH checks the password in its first CUSTOM_CHALLENGE. Anything whose parameters
         * mention a code or delivery method is a one-time-code prompt for the user instead.
         */
        fun passwordAnswers(challenge: PendingChallenge): Boolean {
            if (challenge.name != "CUSTOM_CHALLENGE" || challenge.attempt != 1) return false
            val description = challenge.parameters.toString().lowercase()
            return listOf("otp", "verification", "email", "phone", "code").none { it in description }
        }

        fun JsonObject.string(key: String): String? = (this[key] as? JsonPrimitive)?.contentOrNull

        fun JsonObject.unwrap(): JsonObject = (this["data"] as? JsonObject) ?: this

        fun jwtExpiry(token: String): Long? {
            val parts = token.split('.')
            if (parts.size != 3) return null
            return runCatching {
                val payload = String(Base64.getUrlDecoder().decode(parts[1].padEnd((parts[1].length + 3) / 4 * 4, '=')))
                (Json.parseToJsonElement(payload).jsonObject["exp"] as? JsonPrimitive)?.longOrNull
            }.getOrNull()
        }
    }
}
