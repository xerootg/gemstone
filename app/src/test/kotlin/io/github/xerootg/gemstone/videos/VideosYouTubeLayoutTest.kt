package io.github.xerootg.gemstone.videos

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import io.github.xerootg.gemstone.GemApp
import io.github.xerootg.gemstone.Screen
import io.github.xerootg.gemstone.TestRecomposer
import io.github.xerootg.gemstone.motion
import io.github.xerootg.gemstone.motion.GemNavHost
import io.github.xerootg.gemstone.motion.GemNavigator
import io.github.xerootg.gemstone.music.LocalArtwork
import io.github.xerootg.gemstone.settings.SettingPage
import io.github.xerootg.gemstone.settings.SettingPageScreen
import io.github.xerootg.gemstone.sources.youtube.YouTubeChannel
import io.github.xerootg.gemstone.sources.youtube.YouTubeInterface
import io.github.xerootg.gemstone.sources.youtube.YouTubePlaylist
import io.github.xerootg.gemstone.ui.LocalOverlay
import io.github.xerootg.gemstone.ui.OverlayState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config
import java.time.Duration

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = GemApp::class, qualifiers = "w411dp-h891dp")
class VideosYouTubeLayoutTest {
    @get:Rule
    val screen = TestRecomposer()

    private fun settle(controller: ActivityController<ComponentActivity>) {
        repeat(3) {
            Snapshot.sendApplyNotifications()
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(700))
            val view = controller.get().window.decorView
            view.draw(Canvas(Bitmap.createBitmap(view.width.coerceAtLeast(1), view.height.coerceAtLeast(1), Bitmap.Config.ARGB_8888)))
        }
        shadowOf(Looper.getMainLooper()).idle()
    }

    @Test
    fun videosWithYouTubeOnAndChannelPageAndSettingsComposeCleanly() {
        val controller = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        val app = controller.get().application as GemApp
        app.prefs.chooseYtVideos(true)
        var navigator: GemNavigator<Screen>? = null
        controller.get().setContent(screen.recomposer) {
            val scope = rememberCoroutineScope()
            val nav = remember { GemNavigator<Screen>(scope, Screen.Videos) { it.motion } }
            navigator = nav
            val overlay = remember { OverlayState() }
            CompositionLocalProvider(
                LocalOverlay provides overlay,
                LocalArtwork provides app.artwork,
            ) {
                Box(Modifier.fillMaxSize()) {
                    GemNavHost(nav) { current ->
                        when (current) {
                            Screen.Videos -> VideosScreen(app, requestAccess = {}) { next, hero -> nav.push(next, hero) }
                            is Screen.YouTubeChannel -> YouTubeChannelPage(app, current.channel) { next, hero -> nav.push(next, hero) }
                            is Screen.YouTubePlaylist -> YouTubePlaylistPage(app, current.playlist) { next, hero -> nav.push(next, hero) }
                            is Screen.Setting -> SettingPageScreen(app, current.page, requestEarbuds = {}) { next, hero -> nav.push(next, hero) }
                            else -> Box(Modifier.fillMaxSize())
                        }
                    }
                }
            }
        }
        settle(controller)

        // Open a channel page and verify layout/measurement succeeds.
        navigator!!.push(Screen.YouTubeChannel(YouTubeChannel("UCtest123", "Test Channel", "@test", "10K subscribers", null)))
        settle(controller)

        // Open a playlist page and verify layout/measurement succeeds.
        navigator!!.push(Screen.YouTubePlaylist(YouTubePlaylist("PLtest123", "Watch Later", "Owner", "12 videos", null)))
        settle(controller)

        // Open Settings -> youtube page and verify layout/measurement succeeds.
        navigator!!.push(Screen.Setting(SettingPage.YtMusic))
        settle(controller)
        controller.destroy()
    }

    @Test
    fun openYouTubeUrlSendsBrowsableActionViewAndRejectsNonHttps() {
        val controller = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        val activity = controller.get()
        assertFalse(openYouTubeUrl(activity, null))
        assertFalse(openYouTubeUrl(activity, "http://www.youtube.com/watch?v=abc"))
        assertTrue(openYouTubeUrl(activity, "https://www.youtube.com/watch?v=dQw4w9WgXcQ"))
        val launched = shadowOf(activity).nextStartedActivity
        assertEquals(Intent.ACTION_VIEW, launched.action)
        assertEquals("https://www.youtube.com/watch?v=dQw4w9WgXcQ", launched.dataString)
        assertTrue(launched.hasCategory(Intent.CATEGORY_BROWSABLE))

        val inPlaylist = YouTubeInterface.watchUrl("dQw4w9WgXcQ", "PLtest_1")
        assertTrue(openYouTubeUrl(activity, inPlaylist))
        val launchedInList = shadowOf(activity).nextStartedActivity
        assertEquals("https://www.youtube.com/watch?v=dQw4w9WgXcQ&list=PLtest_1", launchedInList.dataString)
        controller.destroy()
    }
}
