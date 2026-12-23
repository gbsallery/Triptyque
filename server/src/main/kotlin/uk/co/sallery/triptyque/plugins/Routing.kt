package uk.co.sallery.triptyque.plugins

import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.Application
import io.ktor.server.application.install
import io.ktor.server.plugins.statuspages.StatusPages
import io.ktor.server.request.receive
import io.ktor.server.response.header
import io.ktor.server.response.respond
import io.ktor.server.response.respondBytes
import io.ktor.server.routing.delete
import io.ktor.server.routing.patch
import io.ktor.server.routing.put
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import io.ktor.server.routing.route
import io.ktor.server.routing.routing
import kotlinx.serialization.Serializable
import org.slf4j.LoggerFactory
import uk.co.sallery.triptyque.logic.Control
import uk.co.sallery.triptyque.logic.Devices
import uk.co.sallery.triptyque.logic.Curation
import uk.co.sallery.triptyque.logic.CurationException
import uk.co.sallery.triptyque.logic.Discover
import uk.co.sallery.triptyque.logic.PhotoToUpload
import uk.co.sallery.triptyque.logic.PhotoprismUploads
import uk.co.sallery.triptyque.models.CurationSource
import uk.co.sallery.triptyque.models.Exclusion
import uk.co.sallery.triptyque.models.MeuralStorage
import uk.co.sallery.triptyque.models.NewCollection
import uk.co.sallery.triptyque.logic.Photoprism
import uk.co.sallery.triptyque.logic.PhotoprismNotConnectedException
import uk.co.sallery.triptyque.logic.ScheduleException
import uk.co.sallery.triptyque.models.PhotoprismConnect
import uk.co.sallery.triptyque.photoprism.PhotoprismException
import uk.co.sallery.triptyque.logic.Scheduler
import uk.co.sallery.triptyque.models.ScheduleUpdate
import uk.co.sallery.triptyque.logic.Library
import uk.co.sallery.triptyque.logic.ReachabilityMonitor
import uk.co.sallery.triptyque.logic.RefusedException
import uk.co.sallery.triptyque.logic.NotConnectedException
import uk.co.sallery.triptyque.logic.NowShowingService
import uk.co.sallery.triptyque.logic.RoomException
import uk.co.sallery.triptyque.logic.Rooms
import uk.co.sallery.triptyque.logic.Sleep
import uk.co.sallery.triptyque.logic.UnknownDeviceException
import uk.co.sallery.triptyque.meural.MeuralAuthException
import uk.co.sallery.triptyque.meural.MeuralBlockedException
import uk.co.sallery.triptyque.meural.LocalMeuralException
import uk.co.sallery.triptyque.meural.MeuralException
import uk.co.sallery.triptyque.meural.Swipe
import uk.co.sallery.triptyque.models.ApiError
import uk.co.sallery.triptyque.models.ChallengeAnswer
import uk.co.sallery.triptyque.models.RoomAssignment
import uk.co.sallery.triptyque.models.ForgetNetwork
import uk.co.sallery.triptyque.models.RoomOrder
import uk.co.sallery.triptyque.models.RoomRequest
import uk.co.sallery.triptyque.models.RoomSleep
import uk.co.sallery.triptyque.models.SignInRequest

@Serializable
data class Status(val name: String, val status: String)

private val log = LoggerFactory.getLogger("uk.co.sallery.triptyque.Routing")

fun Application.configureRouting(
    devices: Devices,
    rooms: Rooms,
    control: Control,
    nowShowing: NowShowingService,
    library: Library,
    reachability: ReachabilityMonitor,
    discover: Discover,
    scheduler: Scheduler,
    photoprism: Photoprism,
    curation: Curation,
    uploads: PhotoprismUploads,
    sleep: Sleep,
) {
    install(StatusPages) {
        exception<NotConnectedException> { call, e -> call.respond(HttpStatusCode.Conflict, ApiError(e.message!!)) }
        exception<MeuralAuthException> { call, e -> call.respond(HttpStatusCode.Unauthorized, ApiError(e.message!!)) }
        exception<RoomException> { call, e ->
            call.respond(if (e.notFound) HttpStatusCode.NotFound else HttpStatusCode.BadRequest, ApiError(e.message!!))
        }
        exception<PhotoprismNotConnectedException> { call, e -> call.respond(HttpStatusCode.Conflict, ApiError(e.message!!)) }
        exception<PhotoprismException> { call, e ->
            call.respond(if (e.unauthorised) HttpStatusCode.Unauthorized else HttpStatusCode.BadRequest, ApiError(e.message!!))
        }
        exception<CurationException> { call, e ->
            call.respond(if (e.notFound) HttpStatusCode.NotFound else HttpStatusCode.BadRequest, ApiError(e.message!!))
        }
        exception<ScheduleException> { call, e -> call.respond(HttpStatusCode.BadRequest, ApiError(e.message!!)) }
        exception<RefusedException> { call, e -> call.respond(HttpStatusCode.Conflict, ApiError(e.message!!)) }
        exception<UnknownDeviceException> { call, e -> call.respond(HttpStatusCode.NotFound, ApiError(e.message!!)) }
        exception<LocalMeuralException> { call, e ->
            log.warn("Local canvas command failed: {}", e.message)
            call.respond(HttpStatusCode.GatewayTimeout, ApiError(e.message!!))
        }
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

            // How full the account's upload storage is (Photoprism photos are uploaded into it).
            get("/meural/storage") {
                val user = devices.withMeural { json(it, "/user") }
                fun number(key: String) = (user[key] as? kotlinx.serialization.json.JsonPrimitive)?.content?.toDoubleOrNull()?.toLong() ?: 0
                call.respond(MeuralStorage(usedMb = number("usedStorage"), totalMb = number("totalStorage")))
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
            put("/devices/{deviceId}/room") {
                val deviceId = call.parameters["deviceId"]?.toLongOrNull()
                if (deviceId == null) {
                    call.respond(HttpStatusCode.BadRequest, ApiError("Device ids are numbers"))
                    return@put
                }
                call.respond(rooms.assign(deviceId, call.receive<RoomAssignment>().roomId))
            }

            get("/devices/{deviceId}/now-showing") {
                val deviceId = call.parameters["deviceId"]?.toLongOrNull()
                if (deviceId == null) {
                    call.respond(HttpStatusCode.BadRequest, ApiError("Device ids are numbers"))
                    return@get
                }
                call.respond(nowShowing.nowShowing(deviceId))
            }

            post("/devices/{deviceId}/swipe/{direction}") {
                val deviceId = call.parameters["deviceId"]?.toLongOrNull()
                val direction = Swipe.entries.firstOrNull { it.name.equals(call.parameters["direction"], ignoreCase = true) }
                if (deviceId == null || direction == null) {
                    call.respond(HttpStatusCode.BadRequest, ApiError("Swipe left, right, up or down on a numeric device id"))
                    return@post
                }
                control.swipe(deviceId, direction)
                call.respond(HttpStatusCode.NoContent)
            }

            get("/devices/{deviceId}/networks") {
                val deviceId = call.parameters["deviceId"]?.toLongOrNull()
                if (deviceId == null) {
                    call.respond(HttpStatusCode.BadRequest, ApiError("Device ids are numbers"))
                    return@get
                }
                call.respond(control.networks(deviceId))
            }

            post("/devices/{deviceId}/networks/forget") {
                val deviceId = call.parameters["deviceId"]?.toLongOrNull()
                if (deviceId == null) {
                    call.respond(HttpStatusCode.BadRequest, ApiError("Device ids are numbers"))
                    return@post
                }
                call.respond(control.forgetNetwork(deviceId, call.receive<ForgetNetwork>().name))
            }

            get("/diagnostics") { call.respond(reachability.view()) }

            route("/photoprism") {
                get { call.respond(photoprism.status()) }
                put {
                    val body = call.receive<PhotoprismConnect>()
                    call.respond(photoprism.connect(body.url, body.appPassword))
                }
                delete {
                    photoprism.disconnect()
                    call.respond(photoprism.status())
                }
                get("/collections") { call.respond(photoprism.collections()) }
                get("/albums/{uid}") {
                    val offset = call.request.queryParameters["offset"]?.toIntOrNull() ?: 0
                    call.respond(photoprism.album(call.parameters["uid"]!!, offset))
                }
                // Uncropped thumbnails. (Square crops were served as /thumbs and /covers, which browsers may still
                // hold for a week: new paths make sure they fetch these.)
                route("/uploads") {
                    get { call.respond(uploads.all().toList()) }
                    // Uploads a photo to Meural (again, if it already has been) and says how long it took.
                    post {
                        val photo = call.receive<PhotoToUpload>()
                        call.respond(uploads.timedUpload(photo))
                    }
                    delete("/{uid}") {
                        uploads.remove(call.parameters["uid"]!!)
                        call.respond(HttpStatusCode.NoContent)
                    }
                }
                get("/previews/{hash}") { call.respondJpeg(photoprism.thumbnail(call.parameters["hash"]!!)) }
                get("/cover-previews/{uid}") { call.respondJpeg(photoprism.cover(call.parameters["uid"]!!)) }
            }

            get("/sd-cards") { call.respond(control.sdCards()) }
            post("/devices/{deviceId}/sd-card/play") {
                val id = call.parameters["deviceId"]?.toLongOrNull()
                if (id == null) {
                    call.respond(HttpStatusCode.BadRequest, ApiError("Canvas ids are numbers"))
                    return@post
                }
                control.playSdCard(id)
                call.respond(HttpStatusCode.NoContent)
            }

            route("/curation") {
                get { call.respond(curation.collections()) }
                post {
                    call.respond(HttpStatusCode.Created, curation.create(call.receive<NewCollection>().name))
                }
                // Ticking a playlist, Photoprism album or library collection gives it a collection of its own.
                post("/curated") { call.respond(curation.curate(call.receive<CurationSource>())) }
                post("/curated/remove") {
                    curation.uncurate(call.receive<CurationSource>())
                    call.respond(HttpStatusCode.NoContent)
                }
                route("/{id}") {
                    get { call.respond(curation.items(call.parameters["id"]!!)) }
                    patch { call.respond(curation.rename(call.parameters["id"]!!, call.receive<NewCollection>().name)) }
                    delete {
                        curation.delete(call.parameters["id"]!!)
                        call.respond(HttpStatusCode.NoContent)
                    }
                    post("/sources") {
                        call.respond(curation.addSource(call.parameters["id"]!!, call.receive<CurationSource>(), wait = true))
                    }
                    post("/sources/remove") {
                        val source = call.receive<CurationSource>()
                        call.respond(curation.removeSource(call.parameters["id"]!!, source.kind, source.ref))
                    }
                    post("/triptychs") {
                        call.respond(curation.clickTriptych(call.parameters["id"]!!, call.receive<uk.co.sallery.triptyque.models.TriptychClick>().key))
                    }
                    post("/exclusions") {
                        val exclusion = call.receive<Exclusion>()
                        call.respond(curation.exclude(call.parameters["id"]!!, exclusion.key, exclusion.excluded))
                    }
                }
            }

            route("/schedules") {
                get { call.respond(scheduler.list()) }
                get("/plays") { call.respond(scheduler.plays()) }
                route("/{roomId}") {
                    get { call.respond(scheduler.view(call.parameters["roomId"]!!)) }
                    put { call.respond(scheduler.update(call.parameters["roomId"]!!, call.receive<ScheduleUpdate>())) }
                    post("/advance") {
                        // ?collection=<id> jumps to that collection of the schedule's.
                        call.respond(scheduler.advance(call.parameters["roomId"]!!, call.request.queryParameters["collection"]))
                    }
                }
            }

            route("/discover") {
                get { call.respond(discover.view()) }
                post("/refresh") {
                    discover.refresh()
                    call.respond(HttpStatusCode.Accepted, discover.view())
                }
                get("/playlists/{id}") {
                    val id = call.parameters["id"]?.toLongOrNull()
                    if (id == null) {
                        call.respond(HttpStatusCode.BadRequest, ApiError("Playlist ids are numbers"))
                        return@get
                    }
                    call.respond(discover.playlist(id))
                }
                get("/covers/{id}") { call.respondJpeg(call.parameters["id"]?.toLongOrNull()?.let { discover.cover(it) }) }
                get("/thumbs/{id}") { call.respondJpeg(call.parameters["id"]?.toLongOrNull()?.let { discover.thumbnail(it) }) }
            }

            route("/library") {
                get { call.respond(library.view()) }
                post("/refresh") {
                    library.refresh()
                    call.respond(HttpStatusCode.Accepted, library.view())
                }
                get("/metadata") { call.respond(library.metadata()) }
                get("/items/{id}") {
                    val detail = call.parameters["id"]?.toLongOrNull()?.let { library.detail(it) }
                    if (detail == null) {
                        call.respond(HttpStatusCode.NotFound, ApiError("No such item in the library"))
                    } else {
                        call.respond(detail)
                    }
                }
                get("/thumbs/{id}") {
                    val id = call.parameters["id"]?.toLongOrNull()
                    // Below zero: a Photoprism photo in a schedule, maybe not yet on Meural.
                    val jpeg = id?.let { if (it < 0) curation.photo(it)?.let { p -> photoprism.thumbnail(p.hash) } else library.thumbnail(it) }
                    if (jpeg == null) {
                        call.respond(HttpStatusCode.NotFound, ApiError("No preview for that item"))
                        return@get
                    }
                    call.response.header(HttpHeaders.CacheControl, "private, max-age=604800")
                    call.respondBytes(jpeg, ContentType.Image.JPEG)
                }
            }

            route("/rooms") {
                get { call.respond(rooms.list()) }
                post { call.respond(HttpStatusCode.Created, rooms.create(call.receive<RoomRequest>().name)) }
                patch("/{id}") { call.respond(rooms.rename(call.parameters["id"]!!, call.receive<RoomRequest>().name)) }
                put("/{id}/order") {
                    call.respond(rooms.reorder(call.parameters["id"]!!, call.receive<RoomOrder>().deviceIds))
                }
                // Neo sends this as people come and go. The canvases follow once this has answered.
                put("/{id}/sleep") {
                    call.respond(sleep.set(call.parameters["id"]!!, call.receive<RoomSleep>().asleep))
                }
                delete("/{id}") {
                    rooms.delete(call.parameters["id"]!!)
                    call.respond(HttpStatusCode.NoContent)
                }
            }
        }
    }
}

/** Sends a cached thumbnail, or 404 when there is none. */
private suspend fun io.ktor.server.application.ApplicationCall.respondJpeg(jpeg: ByteArray?) {
    if (jpeg == null) {
        respond(HttpStatusCode.NotFound, ApiError("No preview"))
        return
    }
    response.header(HttpHeaders.CacheControl, "private, max-age=604800")
    respondBytes(jpeg, ContentType.Image.JPEG)
}
