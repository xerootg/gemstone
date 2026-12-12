package io.github.xerootg.gemstone.sources.youtube

import io.github.xerootg.gemstone.sources.ytmusic.arr
import io.github.xerootg.gemstone.sources.ytmusic.at
import io.github.xerootg.gemstone.sources.ytmusic.str
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject

/**
 * Reads YouTube web client JSON answers for the subscription feed, recommendations, playlists,
 * playlist videos, subscription list, channel videos and search. Missing optional fields on one
 * item are tolerated; an answer whose top-level structure is unrecognised, or whose items cannot
 * be read at all, fails with [YouTubeException.Kind.Changed] so the UI tells the owner the
 * provider needs an update.
 */
internal object YouTubeParser {
    /** Parses a page of the signed-in subscription feed (`FEsubscriptions` or its continuation). */
    fun subscriptions(answer: JsonObject): YouTubePage<YouTubeVideo> {
        val raw = continuationItems(answer) ?: browseTabItems(answer) ?: changed("subscriptions container")
        return readVideoItems(raw, fallbackChannelName = "", fallbackChannelId = null)
    }

    /** Parses a page of the signed-in home / recommended feed (`FEwhat_to_watch` or its continuation). */
    fun recommended(answer: JsonObject): YouTubePage<YouTubeVideo> {
        val raw = continuationItems(answer) ?: browseTabItems(answer) ?: changed("recommended container")
        return readVideoItems(raw, fallbackChannelName = "", fallbackChannelId = null)
    }

    /** Parses a page of a channel's uploaded videos tab (or its continuation). */
    fun channelVideos(answer: JsonObject, channel: YouTubeChannel): YouTubePage<YouTubeVideo> {
        val raw = continuationItems(answer) ?: browseTabItems(answer) ?: changed("channel videos container")
        return readVideoItems(raw, fallbackChannelName = channel.title, fallbackChannelId = channel.channelId)
    }

    /** Parses a page of the owner's playlists (`FEplaylist_aggregation` or its continuation). */
    fun playlists(answer: JsonObject): YouTubePage<YouTubePlaylist> {
        val raw = continuationItems(answer) ?: browseTabItems(answer) ?: changed("playlists container")
        val found = ArrayList<YouTubePlaylist>()
        val seen = HashSet<String>()
        var continuation: String? = null
        var sawLeaf = false
        var sawBrokenLeaf = false
        var sawSkippedOrEmpty = false

        fun addPlaylist(playlist: YouTubePlaylist?) {
            sawLeaf = true
            if (playlist == null) {
                sawBrokenLeaf = true
            } else if (seen.add(playlist.playlistId)) {
                found += playlist
            }
        }

        fun visit(items: JsonArray) {
            for (el in items) {
                continuationToken(el)?.let {
                    continuation = it
                    continue
                }
                el.at("playlistRenderer")?.let {
                    addPlaylist(playlistRenderer(it))
                    continue
                }
                el.at("gridPlaylistRenderer")?.let {
                    addPlaylist(playlistRenderer(it))
                    continue
                }
                el.at("lockupViewModel")?.let {
                    if (isNonPlaylistLockup(it)) sawSkippedOrEmpty = true else addPlaylist(lockupPlaylist(it))
                    continue
                }
                el.at("richItemRenderer", "content")?.let { content ->
                    when {
                        content.at("playlistRenderer") != null -> addPlaylist(playlistRenderer(content.at("playlistRenderer")!!))
                        content.at("gridPlaylistRenderer") != null -> addPlaylist(playlistRenderer(content.at("gridPlaylistRenderer")!!))
                        content.at("lockupViewModel") != null -> {
                            val lockup = content.at("lockupViewModel")!!
                            if (isNonPlaylistLockup(lockup)) sawSkippedOrEmpty = true else addPlaylist(lockupPlaylist(lockup))
                        }
                        isEmptyMessage(content) || isSkippableSearchOrFeedItem(content) -> sawSkippedOrEmpty = true
                        else -> sawLeaf = true
                    }
                    continue
                }
                el.at("itemSectionRenderer", "contents").arr()?.let {
                    visit(it)
                    continue
                }
                el.at("richSectionRenderer", "content")?.let { content ->
                    val shelf = content.at("shelfRenderer", "content")
                    if (shelf != null) {
                        val nested = shelf.at("gridRenderer", "items").arr()
                            ?: shelf.at("expandedShelfContentsRenderer", "items").arr()
                        if (nested != null) visit(nested) else sawLeaf = true
                    } else if (isEmptyMessage(content) || isSkippableSearchOrFeedItem(content)) {
                        sawSkippedOrEmpty = true
                    } else {
                        sawLeaf = true
                    }
                    continue
                }
                el.at("shelfRenderer", "content")?.let { content ->
                    val nested = content.at("gridRenderer", "items").arr()
                        ?: content.at("expandedShelfContentsRenderer", "items").arr()
                    if (nested != null) visit(nested) else sawLeaf = true
                    continue
                }
                el.at("gridRenderer", "items").arr()?.let {
                    visit(it)
                    continue
                }
                if (isEmptyMessage(el) || isSkippableSearchOrFeedItem(el)) {
                    sawSkippedOrEmpty = true
                } else {
                    sawLeaf = true
                }
            }
        }

        visit(raw)
        if (found.isEmpty() && continuation == null && (sawBrokenLeaf || (sawLeaf && !sawSkippedOrEmpty))) {
            changed("no recognised playlist entries")
        }
        return YouTubePage(found, continuation)
    }

    /** Parses a page of videos inside one YouTube playlist (`VL<id>` or its continuation). */
    fun playlistVideos(answer: JsonObject): YouTubePage<YouTubeVideo> {
        val raw = continuationItems(answer) ?: browseTabItems(answer) ?: changed("playlist videos container")
        val found = ArrayList<YouTubeVideo>()
        val seen = HashSet<String>()
        var continuation: String? = null
        var sawLeaf = false
        var sawBrokenLeaf = false
        var sawSkippedOrEmpty = false

        fun addVideo(video: YouTubeVideo?) {
            sawLeaf = true
            if (video == null) {
                sawBrokenLeaf = true
            } else if (seen.add(video.videoId)) {
                found += video
            }
        }

        fun visit(items: JsonArray) {
            for (el in items) {
                continuationToken(el)?.let {
                    continuation = it
                    continue
                }
                el.at("playlistVideoRenderer")?.let { node ->
                    if (isUnplayablePlaylistEntry(node)) {
                        sawSkippedOrEmpty = true
                    } else {
                        addVideo(playlistVideoRenderer(node))
                    }
                    continue
                }
                el.at("videoRenderer")?.let {
                    addVideo(videoRenderer(it, "", null))
                    continue
                }
                el.at("playlistVideoListRenderer")?.let { list ->
                    val nested = list.at("contents").arr()
                    if (nested == null || nested.isEmpty()) sawSkippedOrEmpty = true else visit(nested)
                    continue
                }
                el.at("itemSectionRenderer", "contents").arr()?.let {
                    visit(it)
                    continue
                }
                if (isEmptyMessage(el) || isSkippableSearchOrFeedItem(el)) {
                    sawSkippedOrEmpty = true
                } else {
                    sawLeaf = true
                }
            }
        }

        visit(raw)
        if (found.isEmpty() && continuation == null && (sawBrokenLeaf || (sawLeaf && !sawSkippedOrEmpty))) {
            changed("no recognised playlist video entries")
        }
        return YouTubePage(found, continuation)
    }

    /** Parses a page of the signed-in subscription list (`FEchannels` or its continuation). */
    fun channels(answer: JsonObject): YouTubePage<YouTubeChannel> {
        val raw = continuationItems(answer) ?: browseTabItems(answer) ?: changed("channels container")
        val found = ArrayList<YouTubeChannel>()
        val seen = HashSet<String>()
        var continuation: String? = null
        var sawLeaf = false
        var sawBrokenLeaf = false
        var sawExpectedEmptyOrSkip = false

        fun addChannel(channel: YouTubeChannel?) {
            sawLeaf = true
            if (channel == null) {
                sawBrokenLeaf = true
            } else if (seen.add(channel.channelId)) {
                found += channel
            }
        }

        fun visit(items: JsonArray) {
            for (el in items) {
                continuationToken(el)?.let {
                    continuation = it
                    continue
                }
                el.at("channelRenderer")?.let {
                    addChannel(channelRenderer(it))
                    continue
                }
                el.at("gridChannelRenderer")?.let {
                    addChannel(channelRenderer(it))
                    continue
                }
                el.at("richItemRenderer", "content")?.let { content ->
                    val renderer = content.at("channelRenderer") ?: content.at("gridChannelRenderer")
                    if (renderer != null) {
                        addChannel(channelRenderer(renderer))
                    } else if (isEmptyMessage(content)) {
                        sawExpectedEmptyOrSkip = true
                    } else {
                        sawLeaf = true
                    }
                    continue
                }
                el.at("itemSectionRenderer", "contents").arr()?.let {
                    visit(it)
                    continue
                }
                el.at("shelfRenderer", "content")?.let { content ->
                    val nested = content.at("expandedShelfContentsRenderer", "items").arr()
                        ?: content.at("gridRenderer", "items").arr()
                    if (nested != null) visit(nested) else sawLeaf = true
                    continue
                }
                el.at("gridRenderer", "items").arr()?.let {
                    visit(it)
                    continue
                }
                if (isEmptyMessage(el)) {
                    sawExpectedEmptyOrSkip = true
                } else {
                    sawLeaf = true
                }
            }
        }

        visit(raw)
        if (found.isEmpty() && continuation == null && (sawBrokenLeaf || (sawLeaf && !sawExpectedEmptyOrSkip))) {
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
        var sawLeaf = false
        var sawBrokenLeaf = false
        var sawSkippedOrEmpty = false

        fun addVideo(video: YouTubeVideo?) {
            sawLeaf = true
            if (video == null) {
                sawBrokenLeaf = true
            } else if (seen.add(video.videoId)) {
                found += video
            }
        }

        fun visit(items: JsonArray) {
            for (el in items) {
                continuationToken(el)?.let {
                    continuation = it
                    continue
                }
                el.at("videoRenderer")?.let {
                    addVideo(videoRenderer(it, fallbackChannelName, fallbackChannelId))
                    continue
                }
                el.at("gridVideoRenderer")?.let {
                    addVideo(videoRenderer(it, fallbackChannelName, fallbackChannelId))
                    continue
                }
                el.at("lockupViewModel")?.let {
                    if (isNonVideoLockup(it)) sawSkippedOrEmpty = true else addVideo(lockupVideo(it, fallbackChannelName, fallbackChannelId))
                    continue
                }
                el.at("richItemRenderer", "content")?.let { content ->
                    when {
                        content.at("videoRenderer") != null -> addVideo(videoRenderer(content.at("videoRenderer")!!, fallbackChannelName, fallbackChannelId))
                        content.at("gridVideoRenderer") != null -> addVideo(videoRenderer(content.at("gridVideoRenderer")!!, fallbackChannelName, fallbackChannelId))
                        content.at("lockupViewModel") != null -> {
                            val lockup = content.at("lockupViewModel")!!
                            if (isNonVideoLockup(lockup)) sawSkippedOrEmpty = true else addVideo(lockupVideo(lockup, fallbackChannelName, fallbackChannelId))
                        }
                        isSkippableSearchOrFeedItem(content) || isEmptyMessage(content) -> sawSkippedOrEmpty = true
                        else -> sawLeaf = true
                    }
                    continue
                }
                el.at("itemSectionRenderer", "contents").arr()?.let {
                    visit(it)
                    continue
                }
                el.at("richSectionRenderer", "content")?.let { content ->
                    val shelf = content.at("shelfRenderer", "content")
                    if (shelf != null) {
                        val nested = shelf.at("gridRenderer", "items").arr()
                            ?: shelf.at("expandedShelfContentsRenderer", "items").arr()
                        if (nested != null) visit(nested) else sawLeaf = true
                    } else if (isSkippableSearchOrFeedItem(content) || isEmptyMessage(content)) {
                        sawSkippedOrEmpty = true
                    } else {
                        sawLeaf = true
                    }
                    continue
                }
                el.at("shelfRenderer", "content")?.let { content ->
                    val nested = content.at("gridRenderer", "items").arr()
                        ?: content.at("expandedShelfContentsRenderer", "items").arr()
                        ?: content.at("verticalListRenderer", "items").arr()
                    if (nested != null) visit(nested) else sawLeaf = true
                    continue
                }
                el.at("gridRenderer", "items").arr()?.let {
                    visit(it)
                    continue
                }
                if (isSkippableSearchOrFeedItem(el) || isEmptyMessage(el)) {
                    sawSkippedOrEmpty = true
                } else {
                    sawLeaf = true
                }
            }
        }

        visit(raw)
        if (found.isEmpty() && continuation == null && (sawBrokenLeaf || (sawLeaf && !sawSkippedOrEmpty))) {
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
        // Prefer appendContinuationItemsAction across all containers so a preceding header reload
        // slot does not hide the feed's appended items.
        for (actions in containers) {
            for (action in actions) {
                action.at("appendContinuationItemsAction", "continuationItems").arr()?.let { return it }
            }
        }
        for (actions in containers) {
            for (action in actions) {
                val reload = action.at("reloadContinuationItemsCommand") ?: continue
                if (reload.at("slot").str() == "RELOAD_CONTINUATION_SLOT_HEADER") continue
                reload.at("continuationItems").arr()?.let { return it }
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
        val onTap = node.at("rendererContext", "commandContext", "onTap", "innertubeCommand")
        if (onTap.at("reelWatchEndpoint") != null) return null
        val videoId = node.at("contentId").str()?.takeIf { it.isNotBlank() }
            ?: onTap.at("watchEndpoint", "videoId").str()?.takeIf { it.isNotBlank() }
            ?: return null
        val meta = node.at("metadata", "lockupMetadataViewModel")
        val title = meta.at("title", "content").str()?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        val rows = meta.at("metadata", "contentMetadataViewModel", "metadataRows").arr().orEmpty()
        val parts = rows.flatMap { row ->
            row.at("metadataParts").arr().orEmpty().mapNotNull { it.at("text", "content").str()?.trim()?.takeIf(String::isNotEmpty) }
        }
        val channelName = fallbackChannelName.ifEmpty { parts.firstOrNull().orEmpty() }
        val extra = if (fallbackChannelName.isEmpty() && parts.isNotEmpty()) parts.drop(1) else parts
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

    private fun playlistRenderer(node: JsonElement): YouTubePlaylist? {
        val playlistId = node.at("playlistId").str()?.takeIf { it.isNotBlank() }?.let(::stripVlPrefix)
            ?: playlistIdFromBrowse(node.at("navigationEndpoint"))
            ?: return null
        val title = textOf(node.at("title")).ifBlank { return null }
        val author = textOf(node.at("shortBylineText")).ifBlank { textOf(node.at("longBylineText")) }
        val count = textOf(node.at("videoCountText")).ifBlank { textOf(node.at("videoCountShortText")) }
        val thumb = bestThumbnail(node.at("thumbnail", "thumbnails").arr())
            ?: bestThumbnail(node.at("thumbnails", 0, "thumbnails").arr())
        return YouTubePlaylist(
            playlistId = playlistId,
            title = title,
            author = author,
            countText = count,
            thumbnailUrl = thumb,
        )
    }

    private fun lockupPlaylist(node: JsonElement): YouTubePlaylist? {
        if (isNonPlaylistLockup(node)) return null
        val onTap = node.at("rendererContext", "commandContext", "onTap", "innertubeCommand")
        val playlistId = node.at("contentId").str()?.takeIf { it.isNotBlank() }?.let(::stripVlPrefix)
            ?: playlistIdFromBrowse(onTap)
            ?: onTap.at("watchEndpoint", "playlistId").str()?.takeIf { it.isNotBlank() }?.let(::stripVlPrefix)
            ?: return null
        val meta = node.at("metadata", "lockupMetadataViewModel")
        val title = meta.at("title", "content").str()?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        val rows = meta.at("metadata", "contentMetadataViewModel", "metadataRows").arr().orEmpty()
        val parts = rows.flatMap { row ->
            row.at("metadataParts").arr().orEmpty().mapNotNull { it.at("text", "content").str()?.trim()?.takeIf(String::isNotEmpty) }
        }
        val thumbView = node.at("contentImage", "collectionThumbnailViewModel", "primaryThumbnail", "thumbnailViewModel")
            ?: node.at("contentImage", "thumbnailViewModel")
        val thumb = bestThumbnail(thumbView.at("image", "sources").arr())
        val badgeCount = thumbView.at("overlays").arr().orEmpty().firstNotNullOfOrNull { overlay ->
            overlay.at("thumbnailOverlayBadgeViewModel", "thumbnailBadges").arr().orEmpty().firstNotNullOfOrNull { badge ->
                badge.at("thumbnailBadgeViewModel", "text").str()?.trim()?.takeIf(String::isNotEmpty)
            }
        }.orEmpty()
        val filteredMeta = parts.filterNot {
            it.equals("Playlist", ignoreCase = true) ||
                it.equals("View full playlist", ignoreCase = true)
        }
        val countPart = filteredMeta.firstOrNull { VIDEO_COUNT_PATTERN.containsMatchIn(it) }
        val count = badgeCount.ifEmpty { countPart.orEmpty() }
        val author = filteredMeta.firstOrNull { it != countPart && !VIDEO_COUNT_PATTERN.containsMatchIn(it) }.orEmpty()
        return YouTubePlaylist(
            playlistId = playlistId,
            title = title,
            author = author,
            countText = count,
            thumbnailUrl = thumb,
        )
    }

    private fun playlistIdFromBrowse(endpoint: JsonElement?): String? {
        val raw = endpoint.at("browseEndpoint", "browseId").str() ?: return null
        if (!raw.startsWith(YouTubeInterface.PLAYLIST_BROWSE_PREFIX)) return null
        return raw.removePrefix(YouTubeInterface.PLAYLIST_BROWSE_PREFIX).takeIf { it.isNotBlank() }
    }

    private fun stripVlPrefix(id: String): String =
        if (id.startsWith(YouTubeInterface.PLAYLIST_BROWSE_PREFIX) && id.length > YouTubeInterface.PLAYLIST_BROWSE_PREFIX.length) {
            id.removePrefix(YouTubeInterface.PLAYLIST_BROWSE_PREFIX)
        } else {
            id
        }

    private val VIDEO_COUNT_PATTERN = Regex("""(?i)\b(\d[\d,.]*|no)\s+videos?\b""")

    private fun playlistVideoRenderer(node: JsonElement): YouTubeVideo? {
        val videoId = node.at("videoId").str()?.takeIf { it.isNotBlank() } ?: return null
        val title = textOf(node.at("title")).ifBlank { return null }
        val ownerNode = node.at("shortBylineText") ?: node.at("longBylineText")
        val channelName = textOf(ownerNode)
        val channelId = firstBrowseId(ownerNode)
        val duration = textOf(node.at("lengthText")).ifBlank { liveBadge(node) }
        val infoParts = node.at("videoInfo", "runs").arr().orEmpty()
            .mapNotNull { it.at("text").str()?.trim() }
            .filter { it.isNotEmpty() && it != "•" && it != "·" }
        val views = infoParts.firstOrNull { it.contains("view", ignoreCase = true) || it.contains("watching", ignoreCase = true) }.orEmpty()
        val published = infoParts.firstOrNull { it != views }.orEmpty()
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

    /**
     * Deleted and private playlist items carry `isPlayable: false`, or in proto3 JSON omit
     * `isPlayable` (default false) together with `navigationEndpoint`, byline and length while
     * keeping `videoId` and placeholder title.
     */
    private fun isUnplayablePlaylistEntry(node: JsonElement): Boolean {
        val playable = node.at("isPlayable")?.toString()
        if (playable == "false") return true
        if (playable != null) return false
        val hasVideoId = !node.at("videoId").str().isNullOrBlank()
        val hasNav = node.at("navigationEndpoint") != null
        val hasMeta = node.at("shortBylineText") != null ||
            node.at("longBylineText") != null ||
            node.at("lengthText") != null
        return hasVideoId && !hasNav && !hasMeta
    }

    private fun isNonVideoLockup(node: JsonElement): Boolean {
        val type = node.at("contentType").str()
        if (type != null && type != "LOCKUP_CONTENT_TYPE_VIDEO") return true
        return node.at("rendererContext", "commandContext", "onTap", "innertubeCommand", "reelWatchEndpoint") != null
    }

    private fun isNonPlaylistLockup(node: JsonElement): Boolean {
        val type = node.at("contentType").str()
        return type != null && type != "LOCKUP_CONTENT_TYPE_PLAYLIST" && type != "LOCKUP_CONTENT_TYPE_PODCAST"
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
            el.at("displayAdRenderer") != null ||
            el.at("inFeedAdLayoutRenderer") != null ||
            el.at("statementBannerRenderer") != null ||
            el.at("brandVideoSingletonRenderer") != null ||
            el.at("compactPromotedItemRenderer") != null ||
            el.at("feedFilterChipBarRenderer") != null ||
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
            el.at("alertRenderer") != null ||
            el.at("feedNudgeRenderer") != null

    private fun changed(what: String): Nothing = throw YouTubeException(YouTubeException.Kind.Changed, "unexpected answer: $what")
}
