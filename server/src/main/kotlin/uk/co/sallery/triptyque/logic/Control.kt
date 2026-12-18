package uk.co.sallery.triptyque.logic

import uk.co.sallery.triptyque.meural.LocalMeural
import uk.co.sallery.triptyque.meural.LocalMeuralException
import uk.co.sallery.triptyque.meural.Swipe
import uk.co.sallery.triptyque.meural.WifiNetwork
import uk.co.sallery.triptyque.models.CanvasNetwork

/** The requested device isn't on the connected account. */
class UnknownDeviceException(id: Long) : Exception("No canvas with id $id on this account")

/** A change the app won't make because it would cut the canvas off (e.g. forgetting the network it is on). */
class RefusedException(message: String) : Exception(message)

/** Sends commands straight to a canvas over the local network. */
class Control(private val devices: Devices, private val local: LocalMeural) {

    suspend fun swipe(deviceId: Long, direction: Swipe) = onCanvas(deviceId) { ip -> local.swipe(ip, direction) }

    /** The canvas's saved networks first (the one in use at the top), then the others in range, strongest first. */
    suspend fun networks(deviceId: Long): List<CanvasNetwork> = onCanvas(deviceId) { ip ->
        local.wifiNetworks(ip)
            .sortedWith(compareByDescending<WifiNetwork> { it.connected }.thenByDescending { it.saved }.thenByDescending { it.signalPercent ?: -1 })
            .map { CanvasNetwork(it.name, it.saved, it.connected, it.signalPercent, canForget = it.saved && !it.connected) }
    }

    /**
     * Makes the canvas forget a saved network it isn't using. Forgetting the network in use is refused: the
     * canvas would go offline and could only be reconnected from its own setup hotspot.
     */
    suspend fun forgetNetwork(deviceId: Long, name: String): List<CanvasNetwork> {
        val current = networks(deviceId).firstOrNull { it.name == name }
            ?: throw RefusedException("The canvas doesn't know a network called \"$name\"")
        if (current.connected) {
            throw RefusedException("\"$name\" is the network the canvas is using; forgetting it would take the canvas offline")
        }
        if (!current.saved) throw RefusedException("\"$name\" isn't saved on the canvas, so there is nothing to forget")
        onCanvas(deviceId) { ip -> local.forgetNetwork(ip, name) }
        return networks(deviceId)
    }

    private suspend fun <T> onCanvas(deviceId: Long, action: suspend (ip: String) -> T): T {
        val device = devices.list().firstOrNull { it.id == deviceId } ?: throw UnknownDeviceException(deviceId)
        val ip = device.localIp?.takeIf { it.isNotBlank() }
            ?: throw LocalMeuralException("Meural doesn't know ${device.name}'s local network address")
        try {
            return action(ip)
        } catch (e: LocalMeuralException) {
            throw LocalMeuralException("${device.name}: ${e.message}", e.failure)
        }
    }
}
