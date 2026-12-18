package uk.co.sallery.triptyque.logic

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import uk.co.sallery.triptyque.models.MetadataField
import kotlin.test.Test
import kotlin.test.assertEquals

class MetadataTest {
    private fun json(text: String) = Json.parseToJsonElement(text).jsonObject

    @Test
    fun `every field with a value is listed, readable, without image links`() {
        val raw = json(
            """{"name":"Gondoliers","artistName":"Canaletto","medium":null,"description":"   ","year":"None",""" +
                """"categoryNames":["Landscape","Baroque and Rococo"],"categoryIds":[],"isPublic":true,"isPremium":false,""" +
                """"originalWidth":2000,"srcAttrs":{},"image":"https://x","hero2x":"https://y"}""",
        )

        val fields = metadataOf(raw, listOf("Your uploads"))

        assertEquals(
            listOf(
                MetadataField("collections", "Collections", listOf("Your uploads")),
                MetadataField("name", "Name", listOf("Gondoliers")),
                MetadataField("artistName", "Artist name", listOf("Canaletto")),
                MetadataField("categoryNames", "Category names", listOf("Landscape", "Baroque and Rococo")),
                MetadataField("isPublic", "Is public", listOf("Yes")),
                MetadataField("isPremium", "Is premium", listOf("No")),
                MetadataField("originalWidth", "Original width", listOf("2000")),
            ),
            fields,
        )
    }

    @Test
    fun `image links are dropped before caching`() {
        val kept = json("""{"id":1,"image":"https://x","originalImage":"https://y","name":"A"}""").withoutLinks()
        assertEquals(setOf("id", "name"), kept.keys)
    }

    @Test
    fun `the overview counts items per field, distinct values and the commonest`() {
        val items = listOf(
            listOf(MetadataField("categoryNames", "Category names", listOf("Landscape", "Painting"))),
            listOf(MetadataField("categoryNames", "Category names", listOf("Painting")), MetadataField("medium", "Medium", listOf("Oil"))),
            emptyList(),
        )

        val overview = overview(items)

        assertEquals(3, overview.items)
        val categories = overview.fields.first()
        assertEquals("categoryNames", categories.key)
        assertEquals(2, categories.items)
        assertEquals(2, categories.distinct)
        assertEquals(listOf("Painting (2)", "Landscape (1)"), categories.common)
        assertEquals(listOf("categoryNames", "medium"), overview.fields.map { it.key })
    }

    @Test
    fun `labels read naturally`() {
        assertEquals(
            listOf("Category names", "Is on user device", "Cropped X1", "Name"),
            listOf("categoryNames", "isOnUserDevice", "croppedX1", "name").map(::label),
        )
    }
}
