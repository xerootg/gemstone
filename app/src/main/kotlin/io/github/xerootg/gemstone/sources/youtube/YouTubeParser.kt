package io.github.xerootg.gemstone.sources.youtube

import io.github.xerootg.gemstone.sources.ytmusic.arr
import io.github.xerootg.gemstone.sources.ytmusic.at
import io.github.xerootg.gemstone.sources.ytmusic.str
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject

/**
 * Reads YouTube web client JSON answers for the subscription feed, subscription list, channel
 * videos and search. Missing optional fields on one item are tolerated; an answer whose top-level
 * structure is unrecognised, or whose items cannot be read at all, fails with
 * [YouTubeException.Kind.Changed] so the UI tells the owner the provider needs an update.
 */
internal object YouTubeParser {
    /** Parses a page of the signed-in subscription feed (`FEsubscriptions` or its continuation). */
    fun subscriptions(answer: JsonObject): YouTubePage<YouTubeVideo> {
        val raw = continuationItems(answer) ?: browseTabItems(answer) ?: changed("subscriptions container")
        return readVideoItems(raw, fallbackChannelName = "", fallbackChannelId = null)
    }

    /** Parses a page of a channel's uploaded videos tab (or its continuation). */
    fun channelVideos(answer: JsonObject, channel: YouTubeChannel): YouTubePage<YouTubeVideo> {
        val raw = continuationItems(answer) ?: browseTabItems(answer) ?: changed("channel videos container")
        return readVideoItems(raw, fallbackChannelName = channel.title, fallbackChannelId = channel.channelId)
    }

    /** Parses a page of the signed-in subscription list (`FEchannels` or its continuation). */
    fun channels(answer: JsonObject): YouTubePage<YouTubeChannel> {
        val raw = continuationItems(answer) ?: browseTabItems(answer) ?: changed("channels container")
        val found = ArrayList<YouTubeChannel>()
        val seen = HashSet<String>()
        var continuation: String? = null
        var sawKnownContainer = false

        fun addChannel(channel: YouTubeChannel?) {
            if (channel != null && seen.add(channel.channelId)) found += channel
        }

        fun visit(items: JsonArray) {
            for (el in items) {
                continuationToken(el)?.let {
                    continuation = it
                    continue
                }
                el.at("channelRenderer")?.let {
                    sawKnownContainer = true
                    addChannel(channelRenderer(it))
                    continue
                }
                el.at("gridChannelRenderer")?.let {
                    sawKnownContainer = true
                    addChannel(channelRenderer(it))
                    continue
                }
                el.at("richItemRenderer", "content")?.let { content ->
                    content.at("channelRenderer")?.let {
                        sawKnownContainer = true
                        addChannel(channelRenderer(it))
                    }
                    content.at("gridChannelRenderer")?.let {
                        sawKnownContainer = true
                        addChannel(channelRenderer(it))
                    }
                    continue
                }
                el.at("itemSectionRenderer", "contents").arr()?.let {
                    sawKnownContainer = true
                    visit(it)
                    continue
                }
                el.at("shelfRenderer", "content")?.let { content ->
                    content.at("expandedShelfContentsRenderer", "items").arr()?.let {
                        sawKnownContainer = true
                        visit(it)
                    }
                    content.at("gridRenderer", "items").arr()?.let {
                        sawKnownContainer = true
                        visit(it)
                    }
                    continue
                }
                el.at("gridRenderer", "items").arr()?.let {
                    sawKnownContainer = true
                    visit(it)
                    continue
                }
                if (isEmptyMessage(el)) sawKnownContainer = true
            }
        }

        visit(raw)
        if (raw.isNotEmpty() && found.isEmpty() && continuation == null && !sawKnownContainer) {
            changed("no recognised channel entries")
        }
        return YouTubePage(found, continuation)
    }

    /** Parses a page of YouTube video search results (initial or continuation). */
    fun search(answer: JsonObject): YouTubePage<YouTubeVideo> {
        val raw = continuationItems(answer)
            ?: answer.at("contents", "twoColumnSearchResultsRenderer", "primaryContents", "sectionListRenderer", "contents").arr()
            ?: changed("search container")
        return readVideoItems(raw, fallbackChannelName = "", fallbackChannelId = null)
    }

    private fun readVideoItems(
        raw: JsonArray,
        fallbackChannelName: String,
        fallbackChannelId: String?,
    ): YouTubePage<YouTubeVideo> {
        val found = ArrayList<YouTubeVideo>()
        val seen = HashSet<String>()
        var continuation: String? = null
        var sawKnownOrIgnored = false

        fun addVideo(video: YouTubeVideo?) {
            if (video != null && seen.add(video.videoId)) found += video
        }

        fun visit(items: JsonArray) {
            for (el in items) {
                continuationToken(el)?.let {
                    continuation = it
                    continue
                }
                el.at("videoRenderer")?.let {
                    sawKnownOrIgnored = true
                    addVideo(videoRenderer(it, fallbackChannelName, fallbackChannelId))
                    continue
                }
                el.at("gridVideoRenderer")?.let {
                    sawKnownOrIgnored = true
                    addVideo(videoRenderer(it, fallbackChannelName, fallbackChannelId))
                    continue
                }
                el.at("lockupViewModel")?.let {
                    sawKnownOrIgnored = true
                    addVideo(lockupVideo(it, fallbackChannelName, fallbackChannelId))
                    continue
                }
                el.at("richItemRenderer", "content")?.let { content ->
                    sawKnownOrIgnored = true
                    content.at("videoRenderer")?.let { addVideo(videoRenderer(it, fallbackChannelName, fallbackChannelId)) }
                        ?: content.at("gridVideoRenderer")?.let { addVideo(videoRenderer(it, fallbackChannelName, fallbackChannelId)) }
                        ?: content.at("lockupViewModel")?.let { addVideo(lockupVideo(it, fallbackChannelName, fallbackChannelId)) }
                    continue
                }
                el.at("itemSectionRenderer", "contents").arr()?.let {
                    sawKnownOrIgnored = true
                    visit(it)
                    continue
                }
                el.at("richSectionRenderer", "content")?.let { content ->
                    sawKnownOrIgnored = true
                    // Skip Shorts shelves; read ordinary video shelves if present.
                    content.at("shelfRenderer", "content")?.let { shelf ->
                        shelf.at("gridRenderer", "items").arr()?.let(::visit)
                        shelf.at("expandedShelfContentsRenderer", "items").arr()?.let(::visit)
                    }
                    continue
                }
                el.at("shelfRenderer", "content")?.let { content ->
                    sawKnownOrIgnored = true
                    content.at("gridRenderer", "items").arr()?.let(::visit)
                    content.at("expandedShelfContentsRenderer", "items").arr()?.let(::visit)
                    content.at("verticalListRenderer", "items").arr()?.let(::visit)
                    continue
                }
                el.at("gridRenderer", "items").arr()?.let {
                    sawKnownOrIgnored = true
                    visit(it)
                    continue
                }
                if (isSkippableSearchOrFeedItem(el) || isEmptyMessage(el)) {
                    sawKnownOrIgnored = true
                }
            }
        }

        visit(raw)
        if (raw.isNotEmpty() && found.isEmpty() && continuation == null && !sawKnownOrIgnored) {
            changed("no recognised video entries")
        }
        return YouTubePage(found, continuation)
    }

    private fun browseTabItems(answer: JsonObject): JsonArray? {
        val tabs = answer.at("contents", "twoColumnBrowseResultsRenderer", "tabs").arr() ?: return null
        val selected = tabs.firstOrNull { it.at("tabRenderer", "selected")?.toString() == "true" }
            ?: tabs.firstOrNull { it.at("tabRenderer", "content") != null }
            ?: return null
        val content = selected.at("tabRenderer", "content") ?: return null
        return content.at("richGridRenderer", "contents").arr()
            ?: content.at("sectionListRenderer", "contents").arr()
    }

    private fun continuationItems(answer: JsonObject): JsonArray? {
        val containers = listOfNotNull(
            answer.at("onResponseReceivedActions").arr(),
            answer.at("onResponseReceivedCommands").arr(),
            answer.at("onResponseReceivedEndpoints").arr(),
        )
        for (actions in containers) {
            for (action in actions) {
                action.at("appendContinuationItemsAction", "continuationItems").arr()?.let { return it }
                action.at("reloadContinuationItemsCommand", "continuationItems").arr()?.let { return it }
            }
        }
        return null
    }

    private fun continuationToken(el: JsonElement): String? =
        el.at("continuationItemRenderer", "continuationEndpoint", "continuationCommand", "token").str()

    private fun videoRenderer(
        node: JsonElement,
        fallbackChannelName: String,
        fallbackChannelId: String?,
    ): YouTubeVideo? {
        val videoId = node.at("videoId").str()?.takeIf { it.isNotBlank() } ?: return null
        val title = textOf(node.at("title")).ifBlank { return null }
        val ownerNode = node.at("ownerText") ?: node.at("longBylineText") ?: node.at("shortBylineText")
        val channelName = textOf(ownerNode).ifBlank { fallbackChannelName }
        val channelId = firstBrowseId(ownerNode)
            ?: node.at("channelThumbnailSupportedRenderers", "channelThumbnailWithLinkRenderer", "navigationEndpoint", "browseEndpoint", "browseId").str()
            ?: fallbackChannelId
        val duration = textOf(node.at("lengthText")).ifBlank { liveBadge(node) }
        val published = textOf(node.at("publishedTimeText"))
        val views = textOf(node.at("shortViewCountText")).ifBlank { textOf(node.at("viewCountText")) }
        val thumb = bestThumbnail(node.at("thumbnail", "thumbnails").arr())
        return YouTubeVideo(
            videoId = videoId,
            title = title,
            channelName = channelName,
            channelId = channelId,
            durationText = duration,
            publishedText = published,
            viewsText = views,
            thumbnailUrl = thumb,
        )
    }

    private fun lockupVideo(
        node: JsonElement,
        fallbackChannelName: String,
        fallbackChannelId: String?,
    ): YouTubeVideo? {
        val contentType = node.at("contentType").str()
        if (contentType != null && contentType != "LOCKUP_CONTENT_TYPE_VIDEO") return null
        val videoId = node.at("contentId").str()?.takeIf { it.isNotBlank() }
            ?: node.at("rendererContext", "commandContext", "onTap", "innertubeCommand", "watchEndpoint", "videoId").str()?.takeIf { it.isNotBlank() }
            ?: return null
        val meta = node.at("metadata", "lockupMetadataViewModel")
        val title = meta.at("title", "content").str()?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        val rows = meta.at("metadata", "contentMetadataViewModel", "metadataRows").arr().orEmpty()
        val parts = rows.flatMap { row ->
            row.at("metadataParts").arr().orEmpty().mapNotNull { it.at("text", "content").str()?.trim()?.takeIf(String::isNotEmpty) }
        }
        val channelName = when {
            fallbackChannelName.isNotEmpty() && parts.size <= 2 -> fallbackChannelName
            parts.isNotEmpty() -> parts[0]
            else -> fallbackChannelName
        }
        val extra = if (channelName == parts.firstOrNull()) parts.drop(1) else parts
        val views = extra.firstOrNull { it.contains("view", ignoreCase = true) || it.contains("watching", ignoreCase = true) }.orEmpty()
        val published = extra.firstOrNull { it != views }.orEmpty()
        val channelId = meta.at("image", "decoratedAvatarViewModel", "rendererContext", "commandContext", "onTap", "innertubeCommand", "browseEndpoint", "browseId").str()
            ?: fallbackChannelId
        val thumbView = node.at("contentImage", "thumbnailViewModel")
        val thumb = bestThumbnail(thumbView.at("image", "sources").arr())
        val duration = thumbView.at("overlays").arr().orEmpty().firstNotNullOfOrNull { overlay ->
            overlay.at("thumbnailOverlayBadgeViewModel", "thumbnailBadges").arr().orEmpty().firstNotNullOfOrNull { badge ->
                badge.at("thumbnailBadgeViewModel", "text").str()?.trim()?.takeIf(String::isNotEmpty)
            }
        }.orEmpty()
        return YouTubeVideo(
            videoId = videoId,
            title = title,
            channelName = channelName,
            channelId = channelId,
            durationText = duration,
            publishedText = published,
            viewsText = views,
            thumbnailUrl = thumb,
        )
    }

    private fun channelRenderer(node: JsonElement): YouTubeChannel? {
        val channelId = node.at("channelId").str()?.takeIf { it.isNotBlank() }
            ?: node.at("navigationEndpoint", "browseEndpoint", "browseId").str()?.takeIf { it.isNotBlank() }
            ?: return null
        val title = textOf(node.at("title")).ifBlank { return null }
        val subscriberRaw = textOf(node.at("subscriberCountText"))
        val videoRaw = textOf(node.at("videoCountText"))
        // YouTube often places the @handle in subscriberCountText and the subscriber count in videoCountText.
        val handle = listOf(subscriberRaw, videoRaw).firstOrNull { it.startsWith("@") }.orEmpty()
        val detail = listOf(subscriberRaw, videoRaw).firstOrNull { it.isNotEmpty() && !it.startsWith("@") }.orEmpty()
        val thumb = bestThumbnail(node.at("thumbnail", "thumbnails").arr())
        return YouTubeChannel(
            channelId = channelId,
            title = title,
            handle = handle,
            detail = detail,
            thumbnailUrl = thumb,
        )
    }

    private fun liveBadge(node: JsonElement): String {
        val badges = node.at("badges").arr().orEmpty()
        val isLive = badges.any { badge ->
            val style = badge.at("metadataBadgeRenderer", "style").str()
            val label = badge.at("metadataBadgeRenderer", "label").str()
            style == "BADGE_STYLE_TYPE_LIVE_NOW" || label.equals("LIVE", ignoreCase = true)
        }
        return if (isLive) "LIVE" else ""
    }

    private fun firstBrowseId(text: JsonElement?): String? =
        text.at("runs").arr().orEmpty().firstNotNullOfOrNull { it.at("navigationEndpoint", "browseEndpoint", "browseId").str() }

    private fun textOf(element: JsonElement?): String {
        if (element == null) return ""
        element.at("simpleText").str()?.let { return it.trim() }
        element.at("runs").arr()?.let { runs ->
            return runs.mapNotNull { it.at("text").str() }.joinToString("").trim()
        }
        return ""
    }

    private fun bestThumbnail(list: JsonArray?): String? =
        list.orEmpty()
            .mapNotNull { normalizeUrl(it.at("url").str()) }
            .lastOrNull()

    private fun normalizeUrl(raw: String?): String? {
        if (raw.isNullOrBlank()) return null
        val fixed = if (raw.startsWith("//")) "https:$raw" else raw
        return fixed.takeIf { it.startsWith("https://") }
    }

    private fun isSkippableSearchOrFeedItem(el: JsonElement): Boolean =
        el.at("reelShelfRenderer") != null ||
            el.at("richShelfRenderer") != null ||
            el.at("adSlotRenderer") != null ||
            el.at("promotedSparklesWebRenderer") != null ||
            el.at("didYouMeanRenderer") != null ||
            el.at("showingResultsForRenderer") != null ||
            el.at("channelRenderer") != null ||
            el.at("playlistRenderer") != null ||
            el.at("radioRenderer") != null ||
            el.at("horizontalCardListRenderer") != null ||
            el.at("reelItemRenderer") != null ||
            el.at("shortsLockupViewModel") != null

    private fun isEmptyMessage(el: JsonElement): Boolean =
        el.at("backgroundPromoRenderer") != null ||
            el.at("messageRenderer") != null ||
            el.at("feedNudgeRenderer") != null

    private fun changed(what: String): Nothing = throw YouTubeException(YouTubeException.Kind.Changed, "unexpected answer: $what")
}
