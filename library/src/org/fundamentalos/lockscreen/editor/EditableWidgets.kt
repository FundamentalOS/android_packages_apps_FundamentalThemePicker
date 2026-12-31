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

import android.view.HapticFeedbackConstants
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.coerceIn
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import kotlin.math.abs
import kotlin.math.roundToInt
import org.fundamentalos.lockscreen.LockscreenState
import org.fundamentalos.lockscreen.config.Widget
import org.fundamentalos.lockscreen.config.WidgetPlace
import org.fundamentalos.lockscreen.layout.LockscreenFrame
import org.fundamentalos.lockscreen.widget.WidgetView
import org.fundamentalos.lockscreen.widget.alignment
import org.fundamentalos.lockscreen.widget.place
import org.fundamentalos.lockscreen.widget.width
import org.fundamentalos.ui.component.RemoveBadge
import org.fundamentalos.ui.foundation.continuous
import org.fundamentalos.ui.foundation.inset
import org.fundamentalos.ui.foundation.textStyle
import org.fundamentalos.ui.icon.Glyph
import org.fundamentalos.ui.icon.GlyphIcon
import org.fundamentalos.ui.interaction.tap
import org.fundamentalos.ui.material.Material
import org.fundamentalos.ui.material.material
import org.fundamentalos.ui.material.surface

@Composable
internal fun BoxScope.EditableWidgets(f: LockscreenFrame, state: LockscreenState, editing: LockscreenEditing?) {
    val config = state.config
    if (config.widgets.isEmpty() && editing == null) return
    val current by rememberUpdatedState(config)
    val frame by rememberUpdatedState(f)
    val edit by rememberUpdatedState(editing)
    val view = LocalView.current
    val target = with(LocalDensity.current) { f.rowTop.toPx() }
    var top by remember { mutableFloatStateOf(target) }
    var held by remember { mutableStateOf(false) }
    var speed by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(target, held) {
        if (held) return@LaunchedEffect
        // Goes on from where the finger let go, and as fast.
        if (top != target) animate(top, target, speed, spring(.86f, 420f)) { v, _ -> top = v }
        speed = 0f
    }
    Box(
        Modifier.align(Alignment.TopCenter).offset { IntOffset(0, top.roundToInt()) }
            .padding(horizontal = f.shortcutInset).fillMaxWidth().height(f.rowHeight)
            .then(if (editing == null) Modifier else Modifier
                .tap { edit?.onOpen(EditPart.Widgets) }
                .then(if (editing.open != null) Modifier else Modifier.pointerInput(Unit) {
                    val tracker = VelocityTracker()
                    detectVerticalDragGestures(
                        onDragStart = {
                            tracker.resetTracking()
                            held = true
                            view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                        },
                        onDragCancel = { held = false },
                        onDragEnd = {
                            // A quarter of the way or a flick is enough to get to the other place.
                            val v = tracker.calculateVelocity().y
                            val from = frame.place
                            val other = WidgetPlace.entries.first { it != from }
                            val way = (frame.rowTop(other) - frame.rowTop(from)).toPx()
                            speed = v
                            held = false
                            if ((top + v * .15f - frame.rowTop(from).toPx()) / way > .25f) {
                                view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                                edit?.onChange(current.copy(widgetPlace = other,
                                    clockHeight = if (other == WidgetPlace.BelowClock) 0f else current.clockHeight))
                            }
                        },
                    ) { change, dy ->
                        change.consume()
                        val ends = WidgetPlace.entries.map { frame.rowTop(it).toPx() }
                        top = (top + dy).coerceIn(ends.min() - 20.dp.toPx(), ends.max() + 20.dp.toPx())
                        tracker.addPosition(change.uptimeMillis, Offset(0f, top))
                    }
                })),
        Alignment.Center,
    ) {
        val open = editing?.open == EditPart.Widgets
        // As wide as the outline of the clock, and below it.
        Outline(Modifier.requiredSize(f.width - (f.side - OUTSIDE) * 2, f.rowHeight + (f.gap - OUTSIDE - BETWEEN) * 2),
            outlineStage(open || editing != null && editing.open == null, open), DpSize(0.dp, 4.dp))
        if (config.widgets.isEmpty()) Row(Modifier.material(), Arrangement.spacedBy(6.dp), Alignment.CenterVertically) {
            GlyphIcon(Glyph.Plus, Modifier.size(20.dp).border(1.5.dp, Color.White, CircleShape), stroke = 2.2f)
            BasicText(stringResource(R.string.fundamental_editor_add_widgets), style = textStyle(16f, 600))
        } else EditableWidgetRow(config.widgets, f.rowWidth, state, Modifier.fillMaxSize(),
            if (open) { w -> edit?.onChange(current.copy(widgets = current.widgets - w)) } else null,
            // Only once a tap has opened the row; before that it moves as a whole.
            if (open) { to -> edit?.onChange(current.copy(widgets = to)) } else null)
    }
}

/** The tiles are parallel to the outline of the open row, 9 dp inside of its outer edge. */
private val TILE = continuous(CORNER).inset(9.dp - OPEN_LINE / 2)
/** How far a tile reaches beyond its widget. */
private val TILE_X = 13.dp
private val TILE_Y = 8.dp

/** As [WidgetRow], but the widgets can be moved and removed. */
@Composable
private fun EditableWidgetRow(widgets: List<Widget>, room: Dp, state: LockscreenState, modifier: Modifier,
    /** Shows every widget on a tile with a button to remove it. */
    onRemove: ((Widget) -> Unit)?,
    /** Lets the user drag the widgets into another order. */
    onOrder: ((List<Widget>) -> Unit)?) {
    val density = LocalDensity.current
    val view = LocalView.current
    val commit by rememberUpdatedState(onOrder)
    var order by remember(widgets) { mutableStateOf(widgets) }
    var held by remember { mutableStateOf<Widget?>(null) }
    Box(modifier, Alignment.Center) {
        for (w in order) key(w) {
            val target = with(density) { order.place(w, room).toPx() }
            var x by remember { mutableFloatStateOf(target) }
            val lifted = held == w
            LaunchedEffect(target, lifted) {
                if (!lifted && x != target) animate(x, target, 0f, spring(.8f, 500f)) { v, _ -> x = v }
            }
            val size by animateFloatAsState(if (lifted) 1.1f else 1f, spring(.7f, 600f))
            Box(Modifier.zIndex(if (lifted) 1f else 0f).offset { IntOffset(x.roundToInt(), 0) }.width(w.width)
                .graphicsLayer { scaleX = size; scaleY = size }
                .then(if (onOrder == null) Modifier else Modifier.pointerInput(widgets, room) {
                    detectHorizontalDragGestures(
                        onDragStart = { held = w; view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK) },
                        onDragEnd = { held = null; if (order != widgets) commit?.invoke(order) },
                        onDragCancel = { held = null; order = widgets },
                    ) { change, dx ->
                        change.consume()
                        x += dx
                        // The others make room as soon as another place is nearer.
                        val rest = order - w
                        val best = (0..rest.size).map { rest.take(it) + w + rest.drop(it) }
                            .minBy { abs(it.place(w, room).toPx() - x) }
                        if (best != order) {
                            order = best
                            view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                        }
                    }
                }), Alignment.Center) {
                if (onRemove != null) Box(Modifier.matchParentSize().surface(TILE, Material.SurfaceDim, DpSize(TILE_X, TILE_Y)))
                WidgetView(w, state, order.alignment(w))
                // On the corner of the tile. Out of the way while anything is dragged.
                if (onRemove != null) AnimatedVisibility(held == null, Modifier.align(Alignment.TopStart).offset(-TILE_X - 15.dp, -TILE_Y - 15.dp),
                    fadeIn(tween(150)), fadeOut(tween(100))) { RemoveBadge(stringResource(R.string.fundamental_editor_remove)) { onRemove(w) } }
            }
        }
    }
}
