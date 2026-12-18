package uk.co.sallery.triptyque.plugins

import io.ktor.http.HttpStatusCode
import io.ktor.server.application.Application
import io.ktor.server.http.content.default
import io.ktor.server.http.content.staticFiles
import io.ktor.server.response.respond
import io.ktor.server.routing.route
import io.ktor.server.routing.routing
import org.slf4j.LoggerFactory
import uk.co.sallery.triptyque.models.ApiError
import java.nio.file.Path
import kotlin.io.path.isDirectory

/**
 * Serves the built web pages from [webDir] (in the container; in development Vite serves them), sending
 * index.html for any path that isn't a file so the pages' own routes work. Unknown API paths stay 404s.
 */
fun Application.configureWeb(webDir: Path?) {
    routing {
        route("/api/{...}") {
            handle { call.respond(HttpStatusCode.NotFound, ApiError("No such API: ${call.request.local.uri}")) }
        }
    }
    if (webDir == null) return
    if (!webDir.isDirectory()) {
        LoggerFactory.getLogger("uk.co.sallery.triptyque.Web").warn("No web pages at {}: serving the API only", webDir)
        return
    }
    routing {
        staticFiles("/", webDir.toFile()) {
            default("index.html")
        }
    }
}
