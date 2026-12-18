package uk.co.sallery.triptyque.logic

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import uk.co.sallery.triptyque.models.FieldCoverage
import uk.co.sallery.triptyque.models.MetadataField
import uk.co.sallery.triptyque.models.MetadataOverview

/** Meural fields holding signed, expiring links to the image itself rather than facts about it. */
private val LINKS = setOf("image", "originalImage", "hero", "hero2x", "icon", "icon2x")

/** Drops the image links, which expire within hours and so aren't worth keeping. */
fun JsonObject.withoutLinks() = JsonObject(filterKeys { it !in LINKS })

/**
 * Every field of a Meural item that has a value, in Meural's order, with readable labels. List fields
 * become several values. "Collections" (where the item appears in this library) comes first.
 */
fun metadataOf(raw: JsonObject, collections: List<String>): List<MetadataField> {
    val fields = mutableListOf<MetadataField>()
    if (collections.isNotEmpty()) fields += MetadataField("collections", "Collections", collections)
    for ((key, value) in raw) {
        if (key in LINKS) continue
        val values = valuesOf(value)
        if (values.isNotEmpty()) fields += MetadataField(key, label(key), values)
    }
    return fields
}

/** For each field, how many items have it, how many distinct values it takes, and the commonest. */
fun overview(items: List<List<MetadataField>>, top: Int = 8): MetadataOverview {
    val byKey = linkedMapOf<String, Pair<String, MutableList<List<String>>>>()
    for (fields in items) {
        for (field in fields) byKey.getOrPut(field.key) { field.label to mutableListOf() }.second += field.values
    }
    val coverage = byKey.map { (key, entry) ->
        val (label, valueLists) = entry
        val counts = valueLists.flatten().groupingBy { it }.eachCount()
        FieldCoverage(
            key = key,
            label = label,
            items = valueLists.size,
            distinct = counts.size,
            common = counts.entries.sortedWith(compareByDescending<Map.Entry<String, Int>> { it.value }.thenBy { it.key })
                .take(top)
                .map { "${it.key} (${it.value})" },
        )
    }.sortedWith(compareByDescending<FieldCoverage> { it.items }.thenBy { it.label })
    return MetadataOverview(items.size, coverage)
}

private fun valuesOf(value: JsonElement): List<String> = when (value) {
    is JsonNull -> emptyList()
    is JsonArray -> value.flatMap { valuesOf(it) }
    is JsonObject -> if (value.isEmpty()) emptyList() else listOf(value.toString())
    is JsonPrimitive -> {
        val text = value.booleanOrNull?.let { if (it) "Yes" else "No" } ?: value.content.trim()
        if (text.isEmpty() || text == "None" || text == "null") emptyList() else listOf(text)
    }
}

/** "categoryNames" → "Category names", "hero2x" → "Hero 2x". */
fun label(key: String): String {
    val words = key.replace(Regex("([a-z])([A-Z0-9])"), "$1 $2").split(" ")
    return words.mapIndexed { i, word ->
        when {
            word.matches(Regex("[A-Z][0-9]+")) -> word // a coordinate such as X1
            i == 0 -> word.replaceFirstChar { it.uppercase() }
            else -> word.lowercase()
        }
    }.joinToString(" ")
}
