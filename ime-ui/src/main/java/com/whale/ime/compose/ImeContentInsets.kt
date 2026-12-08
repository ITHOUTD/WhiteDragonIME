package com.whale.ime.compose

import android.graphics.Insets
import android.view.WindowInsets

/** Insets still needed inside the IME, after accounting for window-manager fitting. */
internal fun WindowInsets.imeContentInsets(fitted: Insets = Insets.NONE): Insets {
    val bars = getInsets(
        WindowInsets.Type.navigationBars() or WindowInsets.Type.displayCutout() or
            WindowInsets.Type.tappableElement(),
    )
    // The navigation bar can be marked hidden while the system draws the IME bar instead.
    // These sources overlap, so reserve the largest edge rather than summing their sizes.
    val navigation = getInsetsIgnoringVisibility(WindowInsets.Type.navigationBars())
    val gestures = getInsets(WindowInsets.Type.mandatorySystemGestures())
    // The IME caption bar is inside this window, unlike the display's system bars.
    val caption = getInsets(WindowInsets.Type.captionBar())
    return Insets.of(
        maxOf(caption.left, maxOf(bars.left, navigation.left) - fitted.left),
        0,
        maxOf(caption.right, maxOf(bars.right, navigation.right) - fitted.right),
        maxOf(caption.bottom, maxOf(bars.bottom, navigation.bottom, gestures.bottom) - fitted.bottom),
    )
}
