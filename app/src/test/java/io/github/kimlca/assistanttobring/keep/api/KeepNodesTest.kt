package io.github.kimlca.assistanttobring.keep.api

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Test

class KeepNodesTest {

    private fun node(json: String): JsonObject = Json.parseToJsonElement(json).jsonObject

    @Test
    fun `epoch timestamps mean not trashed`() {
        val lists = listOf(
            node("""{"id":"1","type":"LIST","title":"Live","timestamps":{"trashed":"1970-01-01T00:00:00.000Z","deleted":"1970-01-01T00:00:00.000000Z"}}"""),
            node("""{"id":"2","type":"LIST","title":"No timestamps"}"""),
            node("""{"id":"3","type":"LIST","title":"Trashed","timestamps":{"trashed":"2026-01-02T03:04:05.678Z"}}"""),
            node("""{"id":"4","type":"LIST","title":"Deleted","timestamps":{"deleted":"2026-01-02T03:04:05.678901Z"}}"""),
            node("""{"id":"5","type":"NOTE","title":"A note"}"""),
            node("""{"id":"6","type":"LIST","title":"Weird","timestamps":{"trashed":"yesterday"}}"""),
            node("""{"id":"7","type":"LIST","title":"Archived","isArchived":true}"""),
        )
        assertEquals(listOf("Live", "No timestamps", "Archived"), KeepNodes.liveLists(lists).map(KeepNodes::title))
    }
}
