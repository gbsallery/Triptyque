package uk.co.sallery.triptyque

import uk.co.sallery.triptyque.models.CuratedItem
import uk.co.sallery.triptyque.logic.CurationSources
import uk.co.sallery.triptyque.logic.ConfirmingFrames
import uk.co.sallery.triptyque.logic.Curation
import uk.co.sallery.triptyque.logic.PhotoprismUploads
import uk.co.sallery.triptyque.logic.UploadingFrames
import uk.co.sallery.triptyque.logic.ScheduleException
import uk.co.sallery.triptyque.logic.SdCanvas
import uk.co.sallery.triptyque.logic.SdCardFrames
import uk.co.sallery.triptyque.logic.SdCardPlayer
import uk.co.sallery.triptyque.meural.Swipe
import uk.co.sallery.triptyque.dao.CurationStore
import kotlinx.coroutines.launch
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
import uk.co.sallery.triptyque.logic.Sleep
import uk.co.sallery.triptyque.logic.SleepingCanvas
import uk.co.sallery.triptyque.meural.LocalMeural
import uk.co.sallery.triptyque.meural.LocalMeuralException
import uk.co.sallery.triptyque.meural.MeuralClient
import uk.co.sallery.triptyque.meural.MeuralConfig
import uk.co.sallery.triptyque.meural.NetgearAuth
import uk.co.sallery.triptyque.plugins.configureHttp
import uk.co.sallery.triptyque.plugins.configureRouting
import uk.co.sallery.triptyque.plugins.configureWeb
import uk.co.sallery.triptyque.plugins.configureSerialization
import java.nio.file.Path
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
    val discover = Discover(
        devices,
        DiscoverStore(dataDir),
        covers = ThumbnailStore(dataDir, "covers"),
        thumbnails = ThumbnailStore(dataDir),
        maker = ThumbnailMaker(),
        scope = this,
    )
    val photoprism = Photoprism(PhotoprismStore(dataDir), PhotoprismClient())
    val uploads = PhotoprismUploads(dataDir, photoprism, devices)
    lateinit var scheduler: Scheduler
    val ips = java.util.concurrent.ConcurrentHashMap<Long, String>()
    val ipOf: suspend (Long) -> String? = { deviceId ->
        ips[deviceId] ?: devices.list().firstOrNull { it.id == deviceId }?.localIp?.takeIf { it.isNotBlank() }
            ?.also { ips[deviceId] = it }
    }
    val sdCanvas = object : SdCanvas {
        private suspend fun ip(deviceId: Long) = ipOf(deviceId) ?: throw ScheduleException("Canvas $deviceId isn't on the network")
        override suspend fun card(deviceId: Long) = local.sdCard(ip(deviceId))
        override suspend fun status(deviceId: Long) = local.galleryStatus(ip(deviceId))
        override suspend fun start(deviceId: Long, galleryId: String) = local.playSdCard(ip(deviceId), galleryId)
        override suspend fun next(deviceId: Long) = local.swipe(ip(deviceId), Swipe.RIGHT)
    }
    val curation = Curation(
        CurationStore(dataDir),
        curationSources(library, discover, devices, photoprism, sdCanvas),
        usedBy = { scheduler.roomsUsing(it) },
    )
    val currentItem: suspend (Long) -> Long? = { deviceId -> ipOf(deviceId)?.let { local.galleryStatus(it).currentItem } }
    val frames = SdCardFrames(
        UploadingFrames(ConfirmingFrames(MeuralFrames(devices), currentItem), curation::photo, uploads::upload),
        curation::sdVideo,
        SdCardPlayer(sdCanvas),
    )
    // Canvas names, for ordering a room's canvases as the Home page does when the room has no order of its own.
    val names = java.util.concurrent.ConcurrentHashMap<Long, String>()
    val hangOrder: suspend (uk.co.sallery.triptyque.models.Room) -> List<Long> = { room ->
        if (room.ordered) {
            room.deviceIds
        } else {
            if (room.deviceIds.any { !names.containsKey(it) }) runCatching { devices.list().forEach { names[it.id] = it.name } }
            room.deviceIds.sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { names[it] ?: "" })
        }
    }
    scheduler = Scheduler(rooms, frames, curation::playableItems, ScheduleStore(dataDir), hangOrder = hangOrder)
    launch {
        // Schedules made before Triptyque Collections named Library collections: carry each over to a collection.
        scheduler.migrate(isCollection = { id -> curation.collections().any { it.collection.id == id } }) { name ->
            curation.forLibraryCollection(name)
        }
        curation.start(this@module)
        scheduler.start(this@module)
    }
    val sleep = Sleep(
        rooms,
        object : SleepingCanvas {
            private suspend fun ip(deviceId: Long) = ipOf(deviceId) ?: throw LocalMeuralException("Canvas $deviceId isn't on the network")
            override suspend fun asleep(deviceId: Long) = local.asleep(ip(deviceId))
            override suspend fun setAsleep(deviceId: Long, asleep: Boolean) = local.setAsleep(ip(deviceId), asleep)
        },
    ).also { it.start(this) }
    RotationWatcher(devices, local, onTurn = { id, orientation -> scheduler.rotated(id, orientation) }).also { it.start(this) }
    triptyque(
        allowedHosts = config.property("triptyque.allowedHosts").getList(),
        devices = devices,
        rooms = rooms,
        control = Control(devices, local),
        nowShowing = NowShowingService(devices, local),
        library = library,
        reachability = reachability,
        discover = discover,
        scheduler = scheduler,
        photoprism = photoprism,
        curation = curation,
        uploads = uploads,
        sleep = sleep,
        webDir = config.propertyOrNull("triptyque.webDir")?.getString()?.takeIf { it.isNotBlank() }?.let { Path(it) },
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
    curation: Curation,
    uploads: PhotoprismUploads,
    sleep: Sleep,
    webDir: Path? = null,
) {
    configureSerialization()
    configureHttp(allowedHosts)
    configureRouting(devices, rooms, control, nowShowing, library, reachability, discover, scheduler, photoprism, curation, uploads, sleep)
    configureWeb(webDir)
}

/** How Curation reads each kind of source, from the app's services. */
private fun curationSources(library: Library, discover: Discover, devices: Devices, photoprism: Photoprism, sd: SdCanvas) = CurationSources(
    libraryItems = library::items,
    playlist = { id ->
        discover.playlist(id).items.map {
            CuratedItem("meural:${it.id}", it.title, it.artist, it.type, it.orientation, "library/thumbs/${it.id}", it.id, source = "")
        }
    },
    meuralItem = { id ->
        val item = devices.item(id)
        CuratedItem("meural:$id", item.name, item.artistName ?: item.author, item.type, item.orientation, "library/thumbs/$id", id, source = "")
    },
    photoprismAlbum = { uid ->
        photoprism.allPhotos(uid).map { photo ->
            CuratedItem(
                key = "photoprism:${photo.uid}",
                title = photo.title,
                type = if (photo.type == "video" || photo.type == "live") "video" else "image",
                orientation = when {
                    photo.width == 0 || photo.height == 0 -> null
                    photo.width > photo.height -> "landscape"
                    photo.width < photo.height -> "portrait"
                    else -> "square"
                },
                thumb = photo.hash?.let { "photoprism/previews/$it" },
                source = "",
                photoHash = photo.hash,
                width = photo.width,
                height = photo.height,
            )
        }
    },
    sdCard = { deviceId ->
        sd.card(deviceId)?.videos.orEmpty().map { video ->
            CuratedItem(
                key = "sdcard:$deviceId:${video.key}",
                title = video.title.substringBeforeLast('.').ifBlank { video.title },
                type = "video",
                source = "",
                sdCanvas = deviceId,
                sdKey = video.key,
            )
        }
    },
)
