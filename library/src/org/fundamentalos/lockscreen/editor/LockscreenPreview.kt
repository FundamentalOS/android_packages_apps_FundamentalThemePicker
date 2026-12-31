/*
 * Copyright (C) 2026 FundamentalOS
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package org.fundamentalos.lockscreen.editor

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpRect
import androidx.compose.ui.unit.dp
import org.fundamentalos.lockscreen.LockscreenState
import org.fundamentalos.lockscreen.clockHeights
import org.fundamentalos.lockscreen.layout.LockscreenFrame
import org.fundamentalos.lockscreen.layout.rememberBackdropState
import org.fundamentalos.lockscreen.layout.topShade
import org.fundamentalos.lockscreen.part.LockPart
import org.fundamentalos.lockscreen.part.STATUS_HEIGHT
import org.fundamentalos.lockscreen.part.StatusLine
import org.fundamentalos.lockscreen.part.StatusText
import org.fundamentalos.ui.material.LocalBackdrop
import org.fundamentalos.ui.material.Material

/**
 * The whole lock screen on top of its wallpaper. While nothing is edited it is the same as what SystemUI makes of these parts, see
 * FundamentalRootElementProvider.
 */
@Composable
internal fun LockscreenPreview(
    state: LockscreenState,
    wallpaper: Wallpaper?,
    /** Relative to this element. */
    sensor: DpRect,
    /** Height of the system's status bar. */
    statusBar: Dp,
    modifier: Modifier = Modifier,
    editing: LockscreenEditing? = null,
    /** Of the picture of the wallpaper, with black behind it: the real one may be behind this. */
    pictureAlpha: () -> Float = { 1f },
    /** See [EditorHost.dim]. */
    dim: Float = 0f,
    /** The line about charging, as the system words it. */
    charging: String? = null,
) {
    val backdrop = wallpaper?.backdrop
    val lit = rememberBackdropState(backdrop, state, dozeWallpaper = false)
    val dimmed = remember(dim) { ColorFilter.lighting(Color(1 - dim, 1 - dim, 1 - dim), Color.Black) }
    BoxWithConstraints(modifier.fillMaxSize().onPlaced { lit.coordinates = it }) {
        // A new wallpaper lies under the old one, which fades out.
        AnimatedContent(wallpaper?.picture ?: backdrop?.blurred(Material.SurfaceDim), Modifier.fillMaxSize().graphicsLayer { alpha = pictureAlpha() }.background(Color.Black),
            { ContentTransform(EnterTransition.None, fadeOut(tween(300)), -1f, null) }) {
            if (it != null) Image(it, null, Modifier.fillMaxSize(), contentScale = ContentScale.FillBounds, colorFilter = dimmed)
        }
        if (backdrop != null) Box(Modifier.fillMaxSize().topShade(backdrop) { 1f })

        // The panel with the widgets needs the bottom, so they move up while it is open.
        val f = LockscreenFrame(maxWidth, maxHeight, sensor, statusBar, state.config, state.clockHeights(), rowUp = editing?.open == EditPart.Widgets)
        CompositionLocalProvider(LocalBackdrop provides lit) {
            Box(Modifier.fillMaxSize()) {
                LockPart(f, state, visible = editing == null, onTap = {})
                EditableDate(f, state, editing)
                EditableClock(f, state, editing)
                EditableWidgets(f, state, editing)
                EditableButtons(f, state, editing)
                ChargingText(f, charging.takeIf { editing == null })
            }
        }
    }
}

/** Between the corner buttons. On the lock screen the system's own messages are in this place. */
@Composable
private fun BoxScope.ChargingText(f: LockscreenFrame, text: String?) =
    StatusLine(text?.let { StatusText(it) }, Modifier.align(Alignment.TopCenter).offset(y = f.shortcutY - STATUS_HEIGHT / 2)
        .padding(horizontal = f.shortcutInset + f.shortcut + 8.dp).fillMaxWidth().height(STATUS_HEIGHT))
