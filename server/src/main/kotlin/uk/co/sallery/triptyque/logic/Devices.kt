package uk.co.sallery.triptyque.logic

import uk.co.sallery.triptyque.dao.CredentialStore
import uk.co.sallery.triptyque.dao.MeuralCredentials
import uk.co.sallery.triptyque.meural.MeuralClient
import uk.co.sallery.triptyque.models.Account
import uk.co.sallery.triptyque.models.Device
import uk.co.sallery.triptyque.models.toDevice

/** Thrown when an operation needs a Meural account but none has been connected yet. */
class NotConnectedException : Exception("No Meural account is connected")

/** Connecting a Meural account and discovering its canvases. */
class Devices(private val meural: MeuralClient, private val store: CredentialStore) {

    fun account(): Account = store.load()?.let { Account(connected = true, username = it.username) }
        ?: Account(connected = false)

    /** Signs in to Meural, stores the resulting token locally, and returns the account's canvases. */
    suspend fun connect(username: String, password: String): List<Device> {
        val token = meural.authenticate(username.trim(), password)
        val devices = meural.devices(token)
        store.save(MeuralCredentials(username.trim(), token))
        return devices.map { it.toDevice() }
    }

    suspend fun list(): List<Device> {
        val credentials = store.load() ?: throw NotConnectedException()
        return meural.devices(credentials.token).map { it.toDevice() }
    }

    fun disconnect() = store.clear()
}
