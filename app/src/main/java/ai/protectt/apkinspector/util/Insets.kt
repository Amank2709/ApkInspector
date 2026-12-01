package ai.protectt.apkinspector.util

import android.view.View
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat

/**
 * From Android 15 (targetSdk 35) apps always draw edge to edge, so every screen has to
 * pad itself away from the status and navigation bars.
 */
fun View.padForSystemBars(top: Boolean = true, bottom: Boolean = true) {
    val startTop = paddingTop
    val startBottom = paddingBottom
    val startLeft = paddingLeft
    val startRight = paddingRight
    ViewCompat.setOnApplyWindowInsetsListener(this) { view, insets ->
        val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
        view.setPadding(
            startLeft + bars.left,
            if (top) startTop + bars.top else startTop,
            startRight + bars.right,
            if (bottom) startBottom + bars.bottom else startBottom
        )
        insets
    }
    requestApplyInsets()
}
