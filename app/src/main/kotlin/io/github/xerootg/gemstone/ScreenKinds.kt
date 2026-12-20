package io.github.xerootg.gemstone

import io.github.xerootg.gemstone.motion.ScreenMotion

/**
 * What kind of screen each screen is, and so how it moves in and out (see [ScreenMotion]). Every
 * screen is listed, with no catch-all, so a new screen cannot be added without choosing its kind.
 */
val Screen.motion: ScreenMotion
    get() = when (this) {
        Screen.Home -> ScreenMotion.Home
        Screen.Settings -> ScreenMotion.SettingsList
        is Screen.Setting, Screen.Sources, Screen.YtMusicWarning, Screen.KeepAccount, Screen.Playback -> ScreenMotion.SettingPage
        is Screen.Form -> ScreenMotion.Form
        is Screen.MusicAlbum, is Screen.VideoShow, is Screen.VideoSeason, is Screen.VideoDetail,
        is Screen.YouTubeChannel, is Screen.YouTubePlaylist, is Screen.PodcastShow, is Screen.PodcastEpisode, is Screen.Audiobook,
        -> ScreenMotion.ItemPage
        is Screen.MusicGenre -> ScreenMotion.GenrePage
        Screen.NowPlaying -> ScreenMotion.NowPlaying
        Screen.NowPlayingList -> ScreenMotion.NowPlayingList
        Screen.Messaging -> ScreenMotion.Messaging
        is Screen.Conversation -> ScreenMotion.Conversation
        Screen.Pictures -> ScreenMotion.Pictures
        is Screen.PictureFolder -> ScreenMotion.PictureFolder
        Screen.VideoPlayer, is Screen.PictureViewer -> ScreenMotion.Flip
        Screen.Marketplace -> ScreenMotion.StoreFront
        Screen.MarketMusic, is Screen.MarketSearch, is Screen.MarketAppPage -> ScreenMotion.StorePage
        Screen.MarketTopAlbums, Screen.MarketTopSongs -> ScreenMotion.StoreChart
        Screen.MarketApps -> ScreenMotion.StoreApps
        is Screen.MarketAppCategory -> ScreenMotion.StoreShelf
        is Screen.MarketAlbumPage -> ScreenMotion.StoreAlbum
        is Screen.MarketSongPage -> ScreenMotion.StoreSong
        // The music page's artists and genres return as a ShallowSectionList; the page picks that by section.
        Screen.Contacts, Screen.Calendar, Screen.Music, is Screen.MusicArtist, Screen.Videos, Screen.Podcasts,
        is Screen.Automation,
        -> ScreenMotion.SectionList
        Screen.Apps, is Screen.AppConversations, is Screen.ContactDetail, Screen.MessagingApps,
        Screen.Navigation, Screen.NavigationApps, Screen.NavigationAppAdd, is Screen.AutomationChoose,
        Screen.ShortcutPicker, is Screen.MarketLibrary, Screen.Email,
        -> ScreenMotion.LibraryList
    }
