package uk.co.sallery.triptyque.logic

import io.ktor.client.HttpClient
import io.ktor.client.engine.HttpClientEngine
import io.ktor.client.engine.cio.CIO
import io.ktor.client.request.get
import io.ktor.client.statement.readRawBytes
import io.ktor.http.isSuccess
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.awt.RenderingHints
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import javax.imageio.IIOImage
import javax.imageio.ImageIO
import javax.imageio.ImageWriteParam

/** Downloads an image and shrinks it to a small JPEG. A few at a time, so a page of thumbnails doesn't flood Meural. */
class ThumbnailMaker(engine: HttpClientEngine = CIO.create(), private val size: Int = 320) {
    init {
        // Belt and braces for runs that bypass Gradle (e.g. from the IDE): AWT must never open a window.
        System.setProperty("java.awt.headless", "true")
    }

    private val http = HttpClient(engine) { expectSuccess = false }
    private val permits = Semaphore(6)

    /** The thumbnail, or null if the image couldn't be fetched or decoded. */
    suspend fun make(url: String): ByteArray? = permits.withPermit {
        val response = runCatching { http.get(url) }.getOrNull() ?: return null
        if (!response.status.isSuccess()) return null
        val bytes = response.readRawBytes()
        withContext(Dispatchers.Default) { shrink(bytes) }
    }

    private fun shrink(bytes: ByteArray): ByteArray? {
        val source = runCatching { ImageIO.read(bytes.inputStream()) }.getOrNull() ?: return null
        val scale = minOf(1.0, size.toDouble() / maxOf(source.width, source.height))
        val width = maxOf(1, (source.width * scale).toInt())
        val height = maxOf(1, (source.height * scale).toInt())
        val target = BufferedImage(width, height, BufferedImage.TYPE_INT_RGB)
        target.createGraphics().apply {
            setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC)
            setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY)
            drawImage(source, 0, 0, width, height, java.awt.Color.WHITE, null)
            dispose()
        }
        val out = ByteArrayOutputStream()
        val writer = ImageIO.getImageWritersByFormatName("jpeg").next()
        val params = writer.defaultWriteParam.apply {
            compressionMode = ImageWriteParam.MODE_EXPLICIT
            compressionQuality = 0.82f
        }
        ImageIO.createImageOutputStream(out).use { stream ->
            writer.output = stream
            writer.write(null, IIOImage(target, null, null), params)
        }
        writer.dispose()
        return out.toByteArray()
    }
}
