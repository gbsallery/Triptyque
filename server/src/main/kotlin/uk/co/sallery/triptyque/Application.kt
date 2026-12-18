package uk.co.sallery.triptyque

import io.ktor.server.application.Application
import uk.co.sallery.triptyque.dao.CredentialStore
import uk.co.sallery.triptyque.dao.DiscoverStore
import uk.co.sallery.triptyque.dao.LibraryStore
import uk.co.sallery.triptyque.dao.ThumbnailStore
import uk.co.sallery.triptyque.dao.PhotoprismStore
import uk.co.sallery.triptyque.dao.RoomStore
import uk.co.sallery.triptyque.dao.ScheduleStore
import uk.co.sallery.triptyque.logic.Control
import uk.co.sallery.triptyque.logic.Devices
import uk.co.sallery.triptyque.logic.Discover
import uk.co.sallery.triptyque.logic.Library
import uk.co.sallery.triptyque.logic.MeuralFrames
import uk.co.sallery.triptyque.logic.Photoprism
import uk.co.sallery.triptyque.photoprism.PhotoprismClient
import uk.co.sallery.triptyque.logic.RotationWatcher
import uk.co.sallery.triptyque.logic.Scheduler
import uk.co.sallery.triptyque.logic.ThumbnailMaker
import uk.co.sallery.triptyque.logic.NowShowingService
import uk.co.sallery.triptyque.logic.ReachabilityMonitor
import uk.co.sallery.triptyque.logic.Rooms
import uk.co.sallery.triptyque.meural.LocalMeural
import uk.co.sallery.triptyque.meural.MeuralClient
import uk.co.sallery.triptyque.meural.MeuralConfig
import uk.co.sallery.triptyque.meural.NetgearAuth
import uk.co.sallery.triptyque.plugins.configureHttp
import uk.co.sallery.triptyque.plugins.configureRouting
import uk.co.sallery.triptyque.plugins.configureSerialization
import kotlin.io.path.Path

fun main(args: Array<String>): Unit = io.ktor.server.netty.EngineMain.main(args)

@Suppress("unused") // Referenced in application.conf
fun Application.module() {
    val config = environment.config
    val meuralConfig = MeuralConfig(
        baseUrl = config.property("meural.baseUrl").getString(),
        cognitoUrl = config.property("meural.cognitoUrl").getString(),
        accountsUrl = config.property("meural.accountsUrl").getString(),
    )
    val dataDir = Path(config.property("triptyque.dataDir").getString())

    val devices = Devices(MeuralClient(meuralConfig), NetgearAuth(meuralConfig), CredentialStore(dataDir))
    val local = LocalMeural()
    val reachability = ReachabilityMonitor(devices, local).also { it.start(this) }
    val rooms = Rooms(RoomStore(dataDir))
    val library = Library(devices, LibraryStore(dataDir), ThumbnailStore(dataDir), ThumbnailMaker(), scope = this)
    val scheduler = Scheduler(rooms, MeuralFrames(devices), library::items, ScheduleStore(dataDir)).also { it.start(this) }
    RotationWatcher(devices, local, onTurn = { id, orientation -> scheduler.rotated(id, orientation) }).also { it.start(this) }
    triptyque(
        allowedHosts = config.property("triptyque.allowedHosts").getList(),
        devices = devices,
        rooms = rooms,
        control = Control(devices, local),
        nowShowing = NowShowingService(devices, local),
        library = library,
        reachability = reachability,
        discover = Discover(
            devices,
            DiscoverStore(dataDir),
            covers = ThumbnailStore(dataDir, "covers"),
            thumbnails = ThumbnailStore(dataDir),
            maker = ThumbnailMaker(),
            scope = this,
        ),
        scheduler = scheduler,
        photoprism = Photoprism(PhotoprismStore(dataDir), PhotoprismClient()),
    )
}

/** Wires the application from its collaborators, so tests can supply their own. */
fun Application.triptyque(
    allowedHosts: List<String>,
    devices: Devices,
    rooms: Rooms,
    control: Control,
    nowShowing: NowShowingService,
    library: Library,
    reachability: ReachabilityMonitor,
    discover: Discover,
    scheduler: Scheduler,
    photoprism: Photoprism,
) {
    configureSerialization()
    configureHttp(allowedHosts)
    configureRouting(devices, rooms, control, nowShowing, library, reachability, discover, scheduler, photoprism)
}
