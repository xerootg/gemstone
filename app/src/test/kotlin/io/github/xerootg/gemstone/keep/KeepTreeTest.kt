package io.github.xerootg.gemstone.keep

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

class KeepTreeTest {
    private fun parse(vararg nodes: String): List<JsonObject> = nodes.map { Json.parseToJsonElement(it).jsonObject }

    private val shopping = parse(
        node("list-1", KeepTree.LIST, sort = 100, title = "shopping"),
        node("milk", KeepTree.LIST_ITEM, parent = "list-1", sort = 30, text = "milk", checked = true),
        node("eggs", KeepTree.LIST_ITEM, parent = "list-1", sort = 20, text = "eggs", checked = false),
        node("bread", KeepTree.LIST_ITEM, parent = "list-1", sort = 40, text = "bread", checked = false),
        node("rye", KeepTree.LIST_ITEM, parent = "list-1", sort = 5, text = "rye", checked = false, superItem = "bread"),
        node("note-1", KeepTree.NOTE, sort = 300, title = "ideas"),
        node("note-1-text", KeepTree.LIST_ITEM, parent = "note-1", text = "a long-term plan"),
        node("pinned-1", KeepTree.LIST, sort = 1, title = "packing", pinned = true),
        node("archived-1", KeepTree.NOTE, sort = 900, title = "old", archived = true),
        node("trashed-1", KeepTree.NOTE, sort = 800, title = "gone", trashed = "2024-03-01T00:00:00.000Z"),
        """{"id":"blob-1","kind":"notes#node","type":"BLOB","parentId":"note-1"}""",
    )

    @Test
    fun `notes come pinned first then by sort value, without archived or trashed ones`() {
        val notes = KeepTree().apply(shopping).notes()
        assertEquals(listOf("packing", "ideas", "shopping"), notes.map { it.title })
        assertTrue(notes[0].pinned)
        assertEquals("a long-term plan", notes[1].text)
        assertFalse(notes[1].isList)
    }

    @Test
    fun `a checklist lists the lines to do in order, each followed by those under it, then the ticked ones`() {
        val list = KeepTree().apply(shopping).notes().single { it.id == "list-1" }
        assertEquals(listOf("bread", "rye", "eggs", "milk"), list.items.map { it.text })
        assertEquals(listOf(false, true, false, false), list.items.map { it.indented })
        assertEquals(listOf(false, false, false, true), list.items.map { it.checked })
    }

    @Test
    fun `a tick not yet saved shows over what the server said`() {
        val list = KeepTree().apply(shopping).notes(mapOf("eggs" to true)).single { it.id == "list-1" }
        // Ticked, it joins the ticked lines below, in their sort order.
        assertEquals(listOf("bread", "rye", "milk", "eggs"), list.items.map { it.text })
        assertEquals(listOf("milk", "eggs"), list.items.filter { it.checked }.map { it.text })
    }

    @Test
    fun `a changed node replaces the kept one whole, and a node without a parent is gone with everything under it`() {
        val tree = KeepTree().apply(shopping).apply(
            parse(
                """{"id":"eggs","parentId":"list-1","type":"LIST_ITEM","checked":true,"baseVersion":"2"}""",
                """{"id":"note-1"}""",
            ),
        )
        assertEquals(true, tree.checked("eggs"))
        assertNull("a field the change leaves out is not kept from before", tree.nodes.getValue("eggs")["text"])
        assertNull(tree.nodes["note-1"])
        assertNull(tree.nodes["note-1-text"])
        // Pictures and drawings are never kept.
        assertNull(tree.nodes["blob-1"])
    }

    @Test
    fun `a tick is the whole line with its version, its own and its list's server ids, and both times set to now`() {
        val now = Instant.parse("2025-06-01T12:34:56.789Z")
        val sent = KeepTree().apply(shopping).tick("rye", true, now)!!
        assertEquals(JsonPrimitive("rye"), sent["id"])
        assertEquals(JsonPrimitive("notes#node"), sent["kind"])
        assertEquals(JsonPrimitive("LIST_ITEM"), sent["type"])
        assertEquals(JsonPrimitive("list-1"), sent["parentId"])
        assertEquals(JsonPrimitive("srv-rye"), sent["serverId"])
        assertEquals(JsonPrimitive("srv-list-1"), sent["parentServerId"])
        assertEquals(JsonPrimitive("bread"), sent["superListItemId"])
        assertEquals(JsonPrimitive("1"), sent["baseVersion"])
        assertEquals(JsonPrimitive("5"), sent["sortValue"])
        assertEquals(JsonPrimitive("rye"), sent["text"])
        assertEquals(JsonPrimitive(true), sent["checked"])
        val times = sent["timestamps"]!!.jsonObject
        assertEquals(JsonPrimitive("2025-06-01T12:34:56.789000Z"), times["updated"])
        assertEquals(JsonPrimitive("2025-06-01T12:34:56.789000Z"), times["userEdited"])
        assertEquals(JsonPrimitive("2024-01-01T00:00:00.000Z"), times["created"])
        assertTrue("nodeSettings" in sent)
        assertTrue("annotationsGroup" in sent)

        // A line at the top of its list hangs under nothing.
        assertEquals(JsonNull, KeepTree().apply(shopping).tick("eggs", true, now)!!["superListItemId"])
        assertNull(KeepTree().apply(shopping).tick("no-such-line", true, now))
        assertNull("a note's words are not a line to tick", KeepTree().apply(shopping).tick("list-1", true, now))
    }

    @Test
    fun `a line un-indented and unticked elsewhere shows so, and its tick carries neither old field`() {
        // The next read sends both lines again without the fields cleared on another device.
        val tree = KeepTree().apply(shopping).apply(
            parse(
                node("rye", KeepTree.LIST_ITEM, parent = "list-1", sort = 5, text = "rye", version = "2"),
                node("milk", KeepTree.LIST_ITEM, parent = "list-1", sort = 30, text = "milk", version = "2"),
            ),
        )
        val list = tree.notes().single { it.id == "list-1" }
        assertEquals(listOf("bread", "milk", "eggs", "rye"), list.items.map { it.text })
        assertTrue(list.items.none { it.indented || it.checked })
        val sent = tree.tick("rye", true, Instant.parse("2025-06-01T12:00:00Z"))!!
        assertEquals(JsonNull, sent["superListItemId"])
        assertEquals(JsonPrimitive("2"), sent["baseVersion"])
        assertEquals(false, tree.checked("milk"))
    }

    @Test
    fun `a line in the other group from the line it hangs under stands at the left`() {
        val tree = KeepTree().apply(shopping)
        // Bread ticked, rye under it still to do: rye stays above, no longer seeming to hang under eggs.
        val list = tree.notes(mapOf("bread" to true)).single { it.id == "list-1" }
        assertEquals(listOf("rye", "eggs", "bread", "milk"), list.items.map { it.text })
        assertEquals(listOf(false, false, false, false), list.items.map { it.indented })
        // Both ticked, rye hangs under bread again, below.
        val both = tree.notes(mapOf("bread" to true, "rye" to true)).single { it.id == "list-1" }
        assertEquals(listOf("eggs", "bread", "rye", "milk"), both.items.map { it.text })
        assertEquals(listOf(false, false, true, false), both.items.map { it.indented })
    }

    @Test
    fun `nothing of a note shows when it is printed`() {
        val note = KeepTree().apply(shopping).notes().first()
        assertFalse(note.toString().contains("packing"))
        assertFalse(KeepTree().apply(shopping).toString().contains("milk"))
    }
}
