package io.github.xerootg.zunelauncher.sources.feeds

import io.github.xerootg.zunelauncher.media.MediaSource
import io.github.xerootg.zunelauncher.sources.plainText
import io.github.xerootg.zunelauncher.sources.withEntities
import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserException
import java.io.ByteArrayInputStream
import java.io.IOException

/** What was read is not a feed this app can read; the message names the kind of problem only. */
internal class NotAFeed(message: String) : Exception(message)

/**
 * Reads RSS and Atom podcast feeds with a streaming pull parser, so a feed is read once from
 * start to end and never held as a tree. Safe against hostile documents: a document type
 * declaration is refused outright, so no entity it could declare is ever expanded and nothing
 * outside the document is fetched; the parser itself never loads external entities. How much is
 * read at all is bounded by whoever fetched the bytes; what reading it may hold is bounded here:
 * how deep elements may nest ([MAX_DEPTH]), how much text is gathered in all ([MAX_TEXT]), how
 * much of an episode's notes is cleaned ([MAX_NOTES]), and how many episodes are held at once,
 * so no feed, however built, can fill the memory or keep the reader busy for long. One that
 * would fill it is refused, as is one that runs the memory out anyway; that fails the one feed.
 *
 * Tolerant of what real feeds do: elements are known by their local names whatever prefix their
 * namespace was given, the parser runs relaxed (unknown HTML entities and stray markup do not
 * end the read), leading spaces and a byte order mark are skipped, items without a sound file
 * are passed over, and the same file listed twice is kept once. Only the newest
 * [MediaSource.WITHIN_LIMIT] episodes are kept.
 *
 * [newParser] makes the pull parser: the phone's own on Android, any other in tests.
 */
internal class FeedParser(private val newParser: () -> XmlPullParser) {
    /** The feed in [bytes]; throws [NotAFeed] when it is not one. */
    fun parse(bytes: ByteArray): Feed {
        val parser = newParser()
        parser.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, true)
        try {
            parser.setFeature(RELAXED, true)
        } catch (e: XmlPullParserException) {
            // A parser that cannot relax is still a parser; strict feeds read as well.
        }
        return try {
            parser.setInput(ByteArrayInputStream(bytes, startOf(bytes), bytes.size - startOf(bytes)), null)
            Reader(parser).read()
        } catch (e: XmlPullParserException) {
            throw NotAFeed("feed is not well formed")
        } catch (e: IOException) {
            throw NotAFeed("feed could not be read")
        } catch (e: RuntimeException) {
            // Pull parsers throw plain runtime errors on some broken markup (a character reference
            // with no number in it, say); that is a broken feed, not a reason for the app to stop.
            throw NotAFeed("feed is not well formed")
        } catch (e: OutOfMemoryError) {
            // The bounds above should make this impossible; should a feed still get past them,
            // all it built is garbage the moment this is thrown, so the feed fails and the app goes on.
            throw NotAFeed("feed is too large to read")
        }
    }

    /** One element being read: its local name, the attributes that matter, and its text so far. */
    private class Node(val name: String, val attributes: Map<String, String>) {
        val text = StringBuilder()
    }

    /** What is gathered for one episode while its item is read. */
    private class Item {
        var title = ""
        var guid: String? = null
        var url: String? = null
        var fallbackUrl: String? = null
        var published = 0L
        var updated = 0L
        var duration = 0L
        var notes = HashMap<String, String>()
        var image: String? = null
    }

    private class Reader(private val parser: XmlPullParser) {
        private val path = ArrayList<Node>()

        // How many of the elements open now are notes, so an end tag need not search the path.
        private var insideNotes = 0
        private var root: String? = null
        private var title = ""
        private var author = ""
        private var image: String? = null
        private var item: Item? = null
        private val episodes = ArrayList<FeedEpisode>()

        // How much more text may be gathered, counting every copy carried up into notes.
        private var room = MAX_TEXT

        fun read(): Feed {
            var event = parser.nextToken()
            while (event != XmlPullParser.END_DOCUMENT) {
                when (event) {
                    // Refused before anything it declares could be used.
                    XmlPullParser.DOCDECL -> throw NotAFeed("feed has a document type declaration")
                    XmlPullParser.START_TAG -> start()
                    XmlPullParser.TEXT, XmlPullParser.CDSECT -> path.lastOrNull()?.let { gather(it.text, parser.text) }
                    // An entity the parser could not read stays as written, for the notes to read later.
                    XmlPullParser.ENTITY_REF -> path.lastOrNull()?.let { gather(it.text, parser.text ?: "&${parser.name};") }
                    XmlPullParser.END_TAG -> end()
                }
                event = parser.nextToken()
            }
            if (root == null) throw NotAFeed("feed is empty")
            return Feed(title.ifEmpty { UNTITLED }, author, image, newest())
        }

        // The newest episodes kept, each file once.
        private fun newest() = episodes.distinctBy { it.url }.sortedByDescending { it.publishedMs }.take(MediaSource.WITHIN_LIMIT)

        private fun gather(into: StringBuilder, text: CharSequence?) {
            if (text == null) return
            room -= text.length
            if (room < 0) throw NotAFeed("feed holds too much text")
            into.append(text)
        }

        private fun start() {
            val name = parser.name.lowercase()
            if (root == null) {
                if (name !in ROOTS) throw NotAFeed("not an rss or atom feed")
                root = name
            }
            // Real feeds nest a handful deep; far beyond that is a document built to exhaust memory.
            if (path.size >= MAX_DEPTH) throw NotAFeed("feed is nested too deeply")
            val count = parser.attributeCount
            val attributes = if (count == 0) {
                emptyMap()
            } else {
                HashMap<String, String>(count).apply { for (i in 0 until count) put(parser.getAttributeName(i).lowercase(), parser.getAttributeValue(i)) }
            }
            path += Node(name, attributes)
            if (name in NOTES) insideNotes++
            if (name in ITEMS && item == null) item = Item()
        }

        private fun end() {
            val node = path.removeLastOrNull() ?: return
            if (node.name in NOTES) insideNotes--
            val parent = path.lastOrNull()?.name
            val text = node.text.toString().trim()
            // Notes written as markup (Atom's xhtml content) are text in child elements; inside
            // notes it carries up, nowhere else, or every enclosing element would hold the whole
            // feed's text. A block (a paragraph) stands on lines of its own so two paragraphs'
            // words do not run together, a line break only ends its line, and inline markup
            // (emphasis, a link) joins as written.
            if (insideNotes > 0) {
                val into = path.last().text
                when {
                    node.name == "br" -> gather(into, "\n")
                    node.name in BLOCKS -> gather(into, "\n$text\n")
                    else -> gather(into, node.text)
                }
            }
            val current = item
            if (current != null) {
                if (node.name in ITEMS && parent?.let { it in ITEMS } != true) {
                    finish(current)
                    item = null
                } else {
                    episodePart(current, node, parent, text)
                }
            } else {
                showPart(node, parent, text)
            }
        }

        private fun episodePart(item: Item, node: Node, parent: String?, text: String) {
            when (node.name) {
                "title" -> if (parent in ITEMS) item.title = oneLine(text)
                "guid", "id" -> if (parent in ITEMS && text.isNotEmpty()) item.guid = text
                "enclosure" -> node.attributes["url"]?.takeIf { playable(node.attributes["type"]) }?.let { if (item.url == null) item.url = it.trim() }
                // Atom names the sound file as a link of its own kind.
                "link" -> if (node.attributes["rel"] == "enclosure" && playable(node.attributes["type"])) {
                    node.attributes["href"]?.let { if (item.url == null) item.url = it.trim() }
                }
                // Media RSS, which some feeds use instead of an enclosure.
                "content" -> {
                    val url = node.attributes["url"]
                    if (url != null && (playable(node.attributes["type"]) || node.attributes["medium"] in setOf("audio", "video"))) {
                        if (item.fallbackUrl == null) item.fallbackUrl = url.trim()
                    } else if (url == null && text.isNotEmpty()) {
                        item.notes["content"] = text
                    }
                }
                "pubdate", "published", "date", "issued" -> if (item.published == 0L) item.published = FeedDates.dateMs(text)
                "updated", "modified" -> item.updated = FeedDates.dateMs(text)
                "duration" -> item.duration = FeedDates.durationMs(text)
                "encoded", "description", "summary" -> if (text.isNotEmpty()) item.notes[node.name] = text
                "image" -> node.attributes["href"]?.let { item.image = it.trim() }
            }
        }

        private fun showPart(node: Node, parent: String?, text: String) {
            when (node.name) {
                "title" -> if (parent in SHOWS && title.isEmpty()) title = oneLine(text)
                "author" -> if (parent in SHOWS && text.isNotEmpty() && author.isEmpty()) author = oneLine(text)
                "name" -> if (parent == "author" && author.isEmpty()) author = oneLine(text)
                "image" -> node.attributes["href"]?.let { image = it.trim() }
                // The plain RSS picture, used only when the podcast one is not given.
                "url" -> if (parent == "image" && image == null && text.isNotEmpty()) image = text
                "logo", "icon" -> if (parent == "feed" && image == null && text.isNotEmpty()) image = text
            }
        }

        private fun finish(item: Item) {
            val url = (item.url ?: item.fallbackUrl)?.takeIf { it.startsWith("http://") || it.startsWith("https://") } ?: return
            val notes = NOTES.firstNotNullOfOrNull { item.notes[it] }.orEmpty()
            // Held to a few times what is kept, so a feed of countless tiny items cannot fill the memory.
            if (episodes.size >= HELD_EPISODES) {
                val kept = newest()
                episodes.clear()
                episodes += kept
            }
            episodes += FeedEpisode(
                url = url,
                title = item.title.ifEmpty { UNTITLED },
                guid = item.guid,
                publishedMs = item.published.takeIf { it > 0 } ?: item.updated,
                durationMs = item.duration,
                description = plainText(firstOfNotes(notes)),
                image = item.image,
            )
        }

        // The opening of long notes, far more than a screen shows, so cleaning them stays quick
        // however long a feed makes them; a tag cut in two at the end goes with the cut.
        private fun firstOfNotes(notes: String): String {
            if (notes.length <= MAX_NOTES) return notes
            val head = notes.substring(0, MAX_NOTES)
            val open = head.lastIndexOf('<')
            return if (open > head.lastIndexOf('>')) head.substring(0, open) else head
        }

        // Names arrive with stray entities, line breaks and runs of spaces; they show on one line.
        private fun oneLine(text: String) = withEntities(text).replace(SPACES, " ").trim()

        // A file named with no type is taken as sound, as players do; only pictures and pages are not.
        private fun playable(type: String?): Boolean = type == null || type.isBlank() || type.startsWith("audio/") || type.startsWith("video/") ||
            type == "application/octet-stream" || type == "application/ogg"
    }

    companion object {
        private const val RELAXED = "http://xmlpull.org/v1/doc/features.html#relaxed"
        const val UNTITLED = "untitled"
        private val ROOTS = setOf("rss", "feed", "rdf")
        private val ITEMS = setOf("item", "entry")
        private val SHOWS = setOf("channel", "feed")

        // The markup elements inside notes that start a new line.
        private val BLOCKS = setOf("p", "div", "br", "li", "ul", "ol", "blockquote", "pre", "h1", "h2", "h3", "h4", "h5", "h6", "table", "tr", "hr")

        /** How deep elements may nest before a document is refused. */
        const val MAX_DEPTH = 64

        /** How much text, in characters, may be gathered from one feed: no more than the most bytes a feed may have. */
        const val MAX_TEXT = FeedFetcher.MOST_BYTES.toInt()

        /** How many characters of an episode's notes are cleaned and kept. */
        const val MAX_NOTES = 64 * 1024

        // How many episodes are held while reading before the oldest are let go.
        private const val HELD_EPISODES = 4 * MediaSource.WITHIN_LIMIT

        private val SPACES = Regex("\\s+")

        // Which notes to show when a feed gives several: the full ones first.
        private val NOTES = listOf("encoded", "description", "content", "summary")

        /** Where the document starts: after a byte order mark and any spaces before it. */
        fun startOf(bytes: ByteArray): Int {
            var at = 0
            if (bytes.size >= 3 && bytes[0] == 0xEF.toByte() && bytes[1] == 0xBB.toByte() && bytes[2] == 0xBF.toByte()) at = 3
            while (at < bytes.size && bytes[at].toInt().toChar().isWhitespace()) at++
            return at
        }
    }
}
