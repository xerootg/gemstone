/*
 * How notes sync's nodes are read and how a ticked item is written back follow gkeepapi
 * (https://github.com/kiwiz/gkeepapi), Copyright 2017 Kai Zhong, under the MIT licence. See
 * third_party/gkeepapi/LICENSE.
 */
package io.github.xerootg.gemstone.keep

import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

/** One line of a checklist: its words, whether it is ticked, and whether it hangs under the line above. */
data class KeepItem(val id: String, val text: String, val checked: Boolean, val indented: Boolean = false)

/**
 * A note or a checklist as it shows: its title, whether it is pinned, and either its [text] (a
 * note) or its [items] (a checklist, the lines still to do first and the ticked ones after them).
 * Prints as nothing but its id, as its words are the owner's own.
 */
data class KeepNote(val id: String, val title: String, val isList: Boolean, val pinned: Boolean, val text: String, val items: List<KeepItem>) {
    override fun toString() = "KeepNote($id)"
}

/**
 * Every node the notes sync has sent, by id, as it sent them: notes, checklists and their lines.
 * Pictures, drawings and recordings are not kept, as nothing here shows them. Nodes are kept
 * whole so a ticked line can be written back with every field the server gave it. Prints as
 * nothing but its size.
 */
class KeepTree(val nodes: Map<String, JsonObject> = emptyMap()) {
    /**
     * This tree with a sync's [changes] applied. A node with a parent is new or changed, and
     * replaces the one kept whole: a field it leaves out is unset (a line no longer indented, or
     * no longer ticked), never the old value kept. One without a parent is gone, with everything
     * under it.
     */
    fun apply(changes: List<JsonObject>): KeepTree {
        val next = LinkedHashMap(nodes)
        for (raw in changes) {
            val id = raw.text("id") ?: continue
            if ("parentId" in raw) {
                if (raw.text("type") in SHOWN) next[id] = raw else next.remove(id)
            } else {
                removeWithChildren(next, id)
            }
        }
        return KeepTree(next)
    }

    /**
     * The notes and checklists to show, the way the notes app orders them: pinned first, then by
     * the sort value it keeps, highest first. Archived and trashed ones are left out. [ticks]
     * overrides whether a line is ticked, for a change not yet saved.
     */
    fun notes(ticks: Map<String, Boolean> = emptyMap()): List<KeepNote> {
        val children = nodes.values.filter { it.text("type") == LIST_ITEM && !it.gone("deleted") }.groupBy { it.text("parentId") }
        return nodes.values
            .filter { it.text("parentId") == ROOT && it.text("type") in TOP && !it.flag("isArchived") && !it.gone("trashed") && !it.gone("deleted") }
            .sortedWith(compareByDescending<JsonObject> { it.flag("isPinned") }.thenByDescending { it.sort() }.thenBy { it.text("id") })
            .map { note ->
                val id = note.text("id")!!
                val isList = note.text("type") == LIST
                val lines = ordered(children[id].orEmpty()).map { (raw, parent) ->
                    val itemId = raw.text("id")!!
                    Line(KeepItem(itemId, raw.text("text").orEmpty(), ticks[itemId] ?: raw.flag("checked")), parent)
                }
                KeepNote(
                    id = id,
                    title = note.text("title").orEmpty(),
                    isList = isList,
                    pinned = note.flag("isPinned"),
                    // A note keeps its words in a single line under it.
                    text = if (isList) "" else lines.firstOrNull()?.item?.text.orEmpty(),
                    items = if (isList) grouped(lines) else emptyList(),
                )
            }
    }

    /** Whether the line [itemId] is ticked here, or null when there is no such line. */
    fun checked(itemId: String): Boolean? = nodes[itemId]?.takeIf { it.text("type") == LIST_ITEM }?.flag("checked")

    /**
     * The node that ticks or unticks the line [itemId] at [now], as the notes app sends one: every
     * field the server gave the line, its last-known version, its own and its list's server ids,
     * and its updated and edited times set to now. Null when the line is not known.
     */
    fun tick(itemId: String, checked: Boolean, now: Instant): JsonObject? {
        val raw = nodes[itemId]?.takeIf { it.text("type") == LIST_ITEM } ?: return null
        val parent = raw.text("parentId")?.let(nodes::get)
        val stamp = JsonPrimitive(stamp(now))
        val times = (raw["timestamps"] as? JsonObject).orEmpty()
        val fields = LinkedHashMap<String, JsonElement>()
        fields["id"] = JsonPrimitive(itemId)
        fields["kind"] = JsonPrimitive("notes#node")
        fields["type"] = JsonPrimitive(LIST_ITEM)
        raw["parentId"]?.let { fields["parentId"] = it }
        raw["sortValue"]?.let { fields["sortValue"] = it }
        raw["baseVersion"]?.let { fields["baseVersion"] = it }
        fields["text"] = raw["text"] ?: JsonPrimitive("")
        raw["serverId"]?.let { fields["serverId"] = it }
        fields["timestamps"] = JsonObject(times + mapOf("kind" to JsonPrimitive("notes#timestamps"), "updated" to stamp, "userEdited" to stamp))
        raw["nodeSettings"]?.let { fields["nodeSettings"] = it }
        fields["annotationsGroup"] = raw["annotationsGroup"] ?: JsonObject(mapOf("kind" to JsonPrimitive("notes#annotationsGroup")))
        fields["parentServerId"] = parent?.get("serverId") ?: JsonNull
        fields["superListItemId"] = raw["superListItemId"]?.takeIf { it is JsonPrimitive && it.contentOrNull?.isNotEmpty() == true } ?: JsonNull
        fields["checked"] = JsonPrimitive(checked)
        return JsonObject(fields)
    }

    override fun toString() = "KeepTree(${nodes.size})"

    companion object {
        const val ROOT = "root"
        const val NOTE = "NOTE"
        const val LIST = "LIST"
        const val LIST_ITEM = "LIST_ITEM"
        private val TOP = setOf(NOTE, LIST)
        private val SHOWN = TOP + LIST_ITEM

        private val STAMP = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss.SSSSSS'Z'").withZone(ZoneOffset.UTC)

        /** A time as the notes sync writes one. */
        fun stamp(at: Instant): String = STAMP.format(at)

        // A line in sort order, with the line it hangs under when that line is in the same list.
        private class Line(val item: KeepItem, val parent: String?)

        // Each line where the notes app shows it: lines in sort order, highest first, each
        // followed by the lines indented under it in the same order.
        private fun ordered(lines: List<JsonObject>): List<Pair<JsonObject, String?>> {
            val ids = lines.mapNotNull { it.text("id") }.toSet()
            val (under, top) = lines.partition { it.text("superListItemId")?.takeIf { parent -> parent in ids } != null }
            val byParent = under.groupBy { it.text("superListItemId") }
            return top.sortedByDescending { it.sort() }.flatMap { line ->
                listOf(line to null) + byParent[line.text("id")].orEmpty().sortedByDescending { it.sort() }.map { it to line.text("id") }
            }
        }

        // The lines still to do, then the ticked ones, each group keeping that order. A line stays
        // indented only while the line it hangs under is in the same group; one whose parent is in
        // the other group stands at the left, so it never seems to hang under a line it does not.
        private fun grouped(lines: List<Line>): List<KeepItem> {
            val checked = lines.associate { it.item.id to it.item.checked }
            val placed = lines.map { line -> line.item.copy(indented = line.parent != null && checked[line.parent] == line.item.checked) }
            return placed.filter { !it.checked } + placed.filter { it.checked }
        }

        private fun removeWithChildren(nodes: MutableMap<String, JsonObject>, id: String) {
            nodes.remove(id) ?: return
            nodes.values.filter { it.text("parentId") == id }.mapNotNull { it.text("id") }.forEach { removeWithChildren(nodes, it) }
        }

        private fun JsonObject.text(key: String): String? = (this[key] as? JsonPrimitive)?.contentOrNull

        private fun JsonObject.flag(key: String): Boolean = (this[key] as? JsonPrimitive)?.booleanOrNull ?: false

        // The sort value comes as a number or as text holding one.
        private fun JsonObject.sort(): Long = text("sortValue")?.toLongOrNull() ?: 0L

        // A time in the node's timestamps that has been set: one at the start of 1970 means never.
        private fun JsonObject.gone(key: String): Boolean {
            val at = ((this["timestamps"] as? JsonObject)?.get(key) as? JsonPrimitive)?.contentOrNull ?: return false
            return try {
                Instant.parse(at).isAfter(Instant.EPOCH)
            } catch (e: Exception) {
                false
            }
        }
    }
}
