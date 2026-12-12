package io.github.xerootg.gemstone.ui

import android.app.Application
import android.view.WindowManager.LayoutParams
import androidx.activity.ComponentActivity
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Full-screen pages turn without the system's animation for as long as any of them is up. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class FullScreenCutTest {
    @Test
    fun theWindowsOwnAnimationComesBackOnlyWithTheLastPage() {
        val controller = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        try {
            val window = controller.get().window
            window.attributes = window.attributes.apply { rotationAnimation = LayoutParams.ROTATION_ANIMATION_CROSSFADE }
            // The viewer, then the video player opened from it while the viewer is still leaving.
            holdCut(window)
            holdCut(window)
            assertEquals(LayoutParams.ROTATION_ANIMATION_JUMPCUT, window.attributes.rotationAnimation)
            releaseCut(window)
            assertEquals("the video player still turns by itself", LayoutParams.ROTATION_ANIMATION_JUMPCUT, window.attributes.rotationAnimation)
            releaseCut(window)
            assertEquals(LayoutParams.ROTATION_ANIMATION_CROSSFADE, window.attributes.rotationAnimation)
        } finally {
            controller.pause().stop().destroy()
        }
    }
}
