package uk.co.sallery.triptyque.plugins

import io.ktor.server.application.Application
import io.ktor.server.response.respond
import io.ktor.server.routing.get
import io.ktor.server.routing.route
import io.ktor.server.routing.routing
import kotlinx.serialization.Serializable
import uk.co.sallery.triptyque.meural.MeuralConfig

@Serializable
data class Status(val name: String, val status: String, val meuralApi: String)

fun Application.configureRouting(meural: MeuralConfig) {
    routing {
        route("/api") {
            get("/status") {
                call.respond(Status(name = "Triptyque", status = "ok", meuralApi = meural.baseUrl))
            }
        }
    }
}
