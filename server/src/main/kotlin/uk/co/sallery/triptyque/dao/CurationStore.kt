package uk.co.sallery.triptyque.dao

import kotlinx.serialization.Serializable
import uk.co.sallery.triptyque.models.CuratedItem
import uk.co.sallery.triptyque.models.TriptyqueCollection
import java.nio.file.Path

@Serializable
data class CurationFile(val collections: List<TriptyqueCollection> = emptyList())

/** Each source's items as last read, so schedules keep working when a source is slow or away. */
@Serializable
data class ResolvedSource(val fetchedAt: Long, val items: List<CuratedItem>, val problem: String? = null)

@Serializable
data class ResolvedFile(val sources: Map<String, ResolvedSource> = emptyMap())

/** Triptyque Collections (`curation.json`) and what their sources held when last read (`curation-items.json`). */
class CurationStore(dataDir: Path) {
    private val collections = JsonFile(dataDir, "curation.json", CurationFile.serializer())
    private val resolved = JsonFile(dataDir, "curation-items.json", ResolvedFile.serializer())

    fun load(): CurationFile = collections.read() ?: CurationFile()

    fun save(file: CurationFile) = collections.write(file)

    fun loadResolved(): ResolvedFile = resolved.read() ?: ResolvedFile()

    fun saveResolved(file: ResolvedFile) = resolved.write(file)
}
