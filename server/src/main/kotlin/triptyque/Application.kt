package triptyque

import io.ktor.server.application.Application
import triptyque.meural.MeuralConfig
import triptyque.plugins.configureHttp
import triptyque.plugins.configureRouting
import triptyque.plugins.configureSerialization

fun main(args: Array<String>): Unit = io.ktor.server.netty.EngineMain.main(args)

@Suppress("unused") // Referenced in application.conf
fun Application.module() {
    val allowedHosts = environment.config.property("triptyque.allowedHosts").getList()
    val meural = MeuralConfig(baseUrl = environment.config.property("meural.baseUrl").getString())

    configureSerialization()
    configureHttp(allowedHosts)
    configureRouting(meural)
}
