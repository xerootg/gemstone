package io.github.xerootg.gemstone.ui

import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import androidx.activity.ComponentActivity
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.text.AnnotatedString
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ActivityController
import java.time.Duration

// What the twist's tests share: letting a composed screen come to rest, and finding its tabs.

/** Runs the screen's frames for a while and draws it, so what changed is composed, laid out and still. */
internal fun settleScreen(controller: ActivityController<ComponentActivity>) {
    repeat(3) {
        Snapshot.sendApplyNotifications()
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(500))
        drawScreen(controller)
    }
    shadowOf(Looper.getMainLooper()).idle()
}

/** Draws the screen once, which lays out first what has moved since. */
internal fun drawScreen(controller: ActivityController<ComponentActivity>) {
    Snapshot.sendApplyNotifications()
    shadowOf(Looper.getMainLooper()).idle()
    val view = controller.get().window.decorView
    view.draw(Canvas(Bitmap.createBitmap(view.width.coerceAtLeast(1), view.height.coerceAtLeast(1), Bitmap.Config.ARGB_8888)))
}

/** The strip's tabs, in the order screen readers come to them. */
internal fun tabNodes(controller: ActivityController<ComponentActivity>): List<SemanticsNode> {
    val root = (findRoot(controller.get().window.decorView) as ViewRootForTest).semanticsOwner.unmergedRootSemanticsNode
    val found = mutableListOf<SemanticsNode>()
    fun walk(node: SemanticsNode) {
        if (node.config.getOrNull(SemanticsProperties.Role) == Role.Tab) found += node
        node.children.forEach(::walk)
    }
    walk(root)
    return found
}

/** The tab named [name], which each section has only once. */
internal fun tabNamed(controller: ActivityController<ComponentActivity>, name: String): SemanticsNode =
    tabNodes(controller).single { it.tabText() == name }

internal fun SemanticsNode.tabText(): String =
    (config.getOrNull(SemanticsProperties.Text).orEmpty() + children.flatMap { it.config.getOrNull(SemanticsProperties.Text).orEmpty() })
        .joinToString("", transform = AnnotatedString::text)

private fun findRoot(view: View): View? = when {
    view is ViewRootForTest -> view
    view is ViewGroup -> (0 until view.childCount).firstNotNullOfOrNull { findRoot(view.getChildAt(it)) }
    else -> null
}
