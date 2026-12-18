package uk.co.sallery.triptyque.logic

import uk.co.sallery.triptyque.meural.LocalMeural
import uk.co.sallery.triptyque.meural.LocalMeuralException
import uk.co.sallery.triptyque.meural.Swipe

/** The requested device isn't on the connected account. */
class UnknownDeviceException(id: Long) : Exception("No canvas with id $id on this account")

/** Sends commands straight to a canvas over the local network. */
class Control(private val devices: Devices, private val local: LocalMeural) {

    suspend fun swipe(deviceId: Long, direction: Swipe) {
        val device = devices.list().firstOrNull { it.id == deviceId } ?: throw UnknownDeviceException(deviceId)
        val ip = device.localIp?.takeIf { it.isNotBlank() }
            ?: throw LocalMeuralException("Meural doesn't know ${device.name}'s local network address")
        try {
            local.swipe(ip, direction)
        } catch (e: LocalMeuralException) {
            throw LocalMeuralException("${device.name}: ${e.message}")
        }
    }
}
