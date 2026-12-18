package uk.co.sallery.triptyque.models

import kotlinx.serialization.Serializable
import uk.co.sallery.triptyque.meural.MeuralDevice

/** A Meural canvas as presented to the frontend. */
@Serializable
data class Device(
    val id: Long,
    val name: String,
    val status: String?,
    val orientation: String?,
    val localIp: String?,
    /** URL of a thumbnail of the image the canvas is currently showing, if Meural reports one. */
    val currentImage: String?,
    /** Wood of the physical frame, e.g. "walnut" or "birch", if Meural reports it. */
    val frameColor: String? = null,
    /** How the canvas fits images to its screen: "contain" letterboxes, crop modes fill the screen. */
    val fillMode: String? = null,
    /** The canvas's letterbox colour, as Meural names it, e.g. "black" or "grey". */
    val backgroundColor: String? = null,
)

fun MeuralDevice.toDevice() = Device(
    id = id,
    name = alias?.takeIf { it.isNotBlank() } ?: productKey ?: "Canvas $id",
    status = status,
    orientation = orientation,
    localIp = localIp,
    currentImage = currentImage,
    frameColor = frameModel?.color,
    fillMode = fillMode,
    backgroundColor = backgroundColor,
)

@Serializable
data class SignInRequest(val username: String, val password: String)

@Serializable
data class ChallengeAnswer(val challengeId: String, val code: String)

/**
 * The result of a sign-in step: either connected (with the discovered devices) or waiting for the user to
 * enter a verification code for [challengeId].
 */
@Serializable
data class ConnectResult(
    val status: String,
    val devices: List<Device> = emptyList(),
    val challengeId: String? = null,
    /** Human-readable description of what NETGEAR is asking for. */
    val prompt: String? = null,
) {
    companion object {
        fun connected(devices: List<Device>) = ConnectResult(status = "connected", devices = devices)

        fun challenge(id: String, name: String, destination: String?): ConnectResult {
            val where = destination?.let { " to $it" } ?: ""
            val prompt = when {
                name.startsWith("EMAIL") -> "Enter the verification code NETGEAR emailed$where."
                name.startsWith("SMS") -> "Enter the verification code NETGEAR texted$where."
                name == "SOFTWARE_TOKEN_MFA" -> "Enter the code from your authenticator app."
                name == "NEW_PASSWORD_REQUIRED" -> "NETGEAR requires a new password. Please set one in the Meural app, then try again."
                else -> "Enter the verification code NETGEAR sent$where."
            }
            return ConnectResult(status = "challenge", challengeId = id, prompt = prompt)
        }
    }
}

@Serializable
data class Account(val connected: Boolean, val username: String? = null)

@Serializable
data class ApiError(val error: String)
