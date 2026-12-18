package uk.co.sallery.triptyque.plugins

import io.ktor.http.HttpStatusCode
import io.ktor.server.application.Application
import io.ktor.server.application.install
import io.ktor.server.plugins.statuspages.StatusPages
import io.ktor.server.request.receive
import io.ktor.server.response.respond
import io.ktor.server.routing.delete
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import io.ktor.server.routing.route
import io.ktor.server.routing.routing
import kotlinx.serialization.Serializable
import org.slf4j.LoggerFactory
import uk.co.sallery.triptyque.logic.Devices
import uk.co.sallery.triptyque.logic.NotConnectedException
import uk.co.sallery.triptyque.meural.MeuralAuthException
import uk.co.sallery.triptyque.meural.MeuralBlockedException
import uk.co.sallery.triptyque.meural.MeuralException
import uk.co.sallery.triptyque.models.ApiError
import uk.co.sallery.triptyque.models.ChallengeAnswer
import uk.co.sallery.triptyque.models.SignInRequest

@Serializable
data class Status(val name: String, val status: String)

private val log = LoggerFactory.getLogger("uk.co.sallery.triptyque.Routing")

fun Application.configureRouting(devices: Devices) {
    install(StatusPages) {
        exception<NotConnectedException> { call, e -> call.respond(HttpStatusCode.Conflict, ApiError(e.message!!)) }
        exception<MeuralAuthException> { call, e -> call.respond(HttpStatusCode.Unauthorized, ApiError(e.message!!)) }
        exception<MeuralBlockedException> { call, e ->
            call.respond(HttpStatusCode.ServiceUnavailable, ApiError(e.message!!))
        }
        exception<MeuralException> { call, e ->
            log.warn("Meural call failed", e)
            call.respond(HttpStatusCode.BadGateway, ApiError(e.message!!))
        }
    }

    routing {
        route("/api") {
            get("/status") {
                call.respond(Status(name = "Triptyque", status = "ok"))
            }

            route("/meural/account") {
                get { call.respond(devices.account()) }
                post {
                    val request = call.receive<SignInRequest>()
                    if (request.username.isBlank() || request.password.isEmpty()) {
                        call.respond(HttpStatusCode.BadRequest, ApiError("Email and password are both required"))
                        return@post
                    }
                    call.respond(devices.connect(request.username, request.password))
                }
                post("/challenge") {
                    val request = call.receive<ChallengeAnswer>()
                    if (request.code.isBlank()) {
                        call.respond(HttpStatusCode.BadRequest, ApiError("Enter the verification code"))
                        return@post
                    }
                    call.respond(devices.answer(request.challengeId, request.code))
                }
                delete {
                    devices.disconnect()
                    call.respond(HttpStatusCode.NoContent)
                }
            }

            get("/devices") { call.respond(devices.list()) }
        }
    }
}
