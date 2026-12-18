package uk.co.sallery.triptyque

import io.ktor.server.application.Application
import uk.co.sallery.triptyque.meural.MeuralConfig
import uk.co.sallery.triptyque.plugins.configureHttp
import uk.co.sallery.triptyque.plugins.configureRouting
import uk.co.sallery.triptyque.plugins.configureSerialization

fun main(args: Array<String>): Unit = io.ktor.server.netty.EngineMain.main(args)

@Suppress("unused") // Referenced in application.conf
fun Application.module() {
    val allowedHosts = environment.config.property("triptyque.allowedHosts").getList()
    val meural = MeuralConfig(baseUrl = environment.config.property("meural.baseUrl").getString())

    configureSerialization()
    configureHttp(allowedHosts)
    configureRouting(meural)
}
