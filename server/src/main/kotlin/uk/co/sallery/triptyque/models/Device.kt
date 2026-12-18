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
)

fun MeuralDevice.toDevice() = Device(
    id = id,
    name = alias?.takeIf { it.isNotBlank() } ?: productKey ?: "Canvas $id",
    status = status,
    orientation = orientation,
    localIp = localIp,
    currentImage = currentImage,
)

@Serializable
data class SignInRequest(val username: String, val password: String)

@Serializable
data class Account(val connected: Boolean, val username: String? = null)

@Serializable
data class ApiError(val error: String)
