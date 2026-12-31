/*
 * Copyright (C) 2026-2027 FundamentalOS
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
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterExitState
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.systemGestureExclusion
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.coerceIn
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.lerp
import java.util.Locale
import kotlin.math.abs
import org.fundamentalos.lockscreen.LockscreenState
import org.fundamentalos.lockscreen.clock.Clock
import org.fundamentalos.lockscreen.clock.ClockView
import org.fundamentalos.lockscreen.config.LockscreenConfig
import org.fundamentalos.lockscreen.config.WidgetPlace
import org.fundamentalos.lockscreen.layout.LockscreenFrame
import org.fundamentalos.lockscreen.part.CornerButtonFace
import org.fundamentalos.lockscreen.part.DatePart
import org.fundamentalos.lockscreen.part.cornerButton
import org.fundamentalos.lockscreen.part.lunarDate
import org.fundamentalos.ui.component.RemoveBadge
import org.fundamentalos.ui.foundation.continuous
import org.fundamentalos.ui.foundation.continuousCorner
import org.fundamentalos.ui.interaction.pressable
import org.fundamentalos.ui.interaction.tap
import org.fundamentalos.ui.material.material
import org.fundamentalos.ui.material.materialBorder

/** Reports what the user does in edit mode. */
internal class LockscreenEditing(
    /** The part whose panel is open; the others then lose their outlines. */
    val open: EditPart?,
    val onOpen: (EditPart) -> Unit,
    val onChange: (LockscreenConfig) -> Unit,
    /** The corner buttons are not part of the config: the system keeps them. True: the one at the start. */
    val onRemoveButton: (Boolean) -> Unit = {},
)

internal enum class EditPart { Clock, Widgets, Start, End, Wallpaper }

// Each is a part of the lock screen with what the user can do to it on top. Without an [LockscreenEditing] it only shows it,
// so that everything can fade when editing begins and ends.

/** A tap switches the lunar calendar on and off, where there is one. */
@Composable
internal fun BoxScope.EditableDate(f: LockscreenFrame, state: LockscreenState, editing: LockscreenEditing?) {
    val current by rememberUpdatedState(state.config)
    val edit by rememberUpdatedState(editing)
    DatePart(f, state)
    if (!f.hasDate || lunarDate(state.clock.minute().toLocalDate(), Locale.getDefault()) == null) return
    // Around the middle of the text, down to the outline of the clock.
    val middle = f.dateBaseline - 8.4.dp
    val half = f.clockTop - OUTSIDE - BETWEEN - middle
    Box(Modifier.align(Alignment.TopCenter).offset(y = middle - half).padding(horizontal = f.side - OUTSIDE).fillMaxWidth().height(half * 2)
        .then(if (editing == null) Modifier else Modifier.tap { edit?.onChange(current.copy(lunar = !current.lunar)) })) {
        Outline(Modifier.fillMaxSize(), outlineStage(editing != null && editing.open == null))
    }
}

@Composable
internal fun BoxScope.EditableClock(f: LockscreenFrame, state: LockscreenState, editing: LockscreenEditing?) {
    val config = state.config
    val current by rememberUpdatedState(config)
    val frame by rememberUpdatedState(f)
    val edit by rememberUpdatedState(editing)
    // Where the finger pulls it. That is only saved at the end, because everything else depends on what is saved.
    var pull by remember { mutableStateOf<Dp?>(null) }
    // Softly behind the finger, and with its speed when it lets go. The outline also goes from one clock to the next.
    val motion = if (pull != null) spring(1f, 2000f) else settling<Dp>()
    val height by animateDpAsState(pull ?: f.clockHeight, motion)
    val top by animateDpAsState(f.clockTop, settling())
    val settings = remember(config.clockOptions) { config.clockSettings }
    val lowest = state.clocks.byId(config.clock).heights(settings).start.value
    val view = LocalView.current
    // Clocks fade into each other, each in its own place, see ClockView for why not with fadeIn and fadeOut.
    AnimatedContent(config.clock, Modifier.align(Alignment.TopCenter).padding(horizontal = f.side), {
        (EnterTransition.None togetherWith ExitTransition.None).using(SizeTransform(clip = false))
    }) { id ->
        val alpha = transition.animateFloat({ if (targetState == EnterExitState.Visible) tween(220, 60) else tween(140) }, "clock") {
            if (it == EnterExitState.Visible) 1f else 0f
        }
        val own by animateDpAsState(pull ?: f.clockHeight, motion)
        val last = remember { arrayOf(f.clockTop, own) }
        if (id == config.clock) { last[0] = f.clockTop; last[1] = own }
        ClockView(state.clocks.byId(id), state.clock, settings, config.lunar,
            Modifier.padding(top = last[0]).fillMaxWidth().height(last[1])) { alpha.value }
    }
    if (editing != null) Box(Modifier.align(Alignment.TopCenter).offset(y = top).padding(horizontal = f.side).fillMaxWidth()
        .height(height).tap { edit?.onOpen(EditPart.Clock) })
    val clockShown = editing != null && (editing.open == null || editing.open == EditPart.Clock)
    val stage = outlineStage(clockShown, editing?.open == EditPart.Clock)
    Outline(Modifier.align(Alignment.TopCenter).offset(y = top - OUTSIDE).padding(horizontal = f.side - OUTSIDE).fillMaxWidth()
        .height(height + OUTSIDE * 2), stage)
    AnimatedVisibility(f.stretches && clockShown,
        Modifier.align(Alignment.TopEnd).offset(y = top + height + OUTSIDE - 44.dp), fadeIn(), fadeOut()) {
        Box(
            // It is at the edge, where a drag would otherwise be the back gesture.
            Modifier.size(54.dp, 46.dp).systemGestureExclusion()
                .pointerInput(config.clock, lowest) {
                    var h = 0f
                    var place = WidgetPlace.Bottom
                    var high = false
                    // The widgets make room at once, and come back if it ends where it began.
                    fun save() {
                        val to = h.coerceIn(lowest, frame.maxClock.value)
                        edit?.onChange(current.copy(clockHeight = if (high) to else 0f, widgetPlace = if (high) WidgetPlace.Bottom else place))
                    }
                    val end = { save(); pull = null }
                    try {
                        detectDragGestures(
                            onDragStart = {
                                h = frame.clockHeight.value
                                high = h > lowest
                                place = current.widgetPlace
                                pull = h.dp
                            },
                            onDragEnd = end,
                            onDragCancel = end,
                        ) { change, drag ->
                            change.consume()
                            h += drag.y / density
                            pull = resisting(h, lowest, frame.maxClock.value).dp
                            if (h > lowest == high) return@detectDragGestures
                            high = !high
                            if (place != WidgetPlace.Bottom && current.widgets.isNotEmpty())
                                view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                            save()
                        }
                    } finally { // the clock may change, or editing end, with the finger still down
                        if (pull != null) end()
                    }
                },
        ) {
            // The corner of the outline, drawn thicker towards the inside, so that it keeps off the widgets below.
            val density = LocalDensity.current
            val corner = remember(density) { with(density) { continuousCorner((CORNER - HANDLE / 2).toPx()) } }
            Canvas(Modifier.fillMaxSize().graphicsLayer {
                val out = outset(stage.value, GROWTH)
                translationX = out.width.toPx()
                translationY = out.height.toPx()
            }.material()) {
                val x = size.width - (f.side - OUTSIDE).toPx() - HANDLE.toPx() / 2
                val y = 44.dp.toPx() - HANDLE.toPx() / 2
                translate(x, y) { drawPath(corner, Color.White, style = Stroke(HANDLE.toPx(), cap = StrokeCap.Round)) }
            }
        }
    }
}

/** For everything that gets another place while the lock screen is edited, so that it moves together. */
internal fun <T> settling() = spring<T>(.86f, 420f)

/** [h] between [min] and [max]. Beyond them it still follows, but less and less. */
private fun resisting(h: Float, min: Float, max: Float): Float {
    val to = h.coerceIn(min, max)
    val beyond = (h - to) / 2
    return to + beyond / (1 + abs(beyond) / 16)
}

@Composable
internal fun BoxScope.EditableButtons(f: LockscreenFrame, state: LockscreenState, editing: LockscreenEditing?) {
    val edit by rememberUpdatedState(editing)
    for ((button, start) in listOf(state.start to true, state.end to false)) {
        if (button == null && editing == null) continue
        val part = if (start) EditPart.Start else EditPart.End
        val marked = editing != null && (editing.open == null || editing.open == part)
        Box(Modifier.align(Alignment.TopStart).cornerButton(f, start, state.clock)
            .pressable(label = button?.label ?: stringResource(R.string.fundamental_editor_add_button)) { edit?.onOpen(part) },
            Alignment.Center) {
            CornerButtonFace(button, Modifier.fillMaxSize())
            Outline(Modifier.requiredSize(f.shortcut + EDGE * 2), outlineStage(marked, editing?.open == part), shape = CircleShape)
        }
        AnimatedVisibility(marked && button != null,
            Modifier.align(if (start) Alignment.TopStart else Alignment.TopEnd).offset(
                x = if (start) f.shortcutInset - 16.dp else -(f.shortcutInset + f.shortcut - 20.dp), y = f.shortcutY - f.shortcut / 2 - 16.dp), fadeIn(), fadeOut()) {
            RemoveBadge(stringResource(R.string.fundamental_editor_remove)) { edit?.onRemoveButton(start) }
        }
    }
}

/** How far the outlines of the corner buttons reach beyond them. */
private val EDGE = 8.dp
/** The outlines of the clock, the date and the row of widgets: how far they are outside of the clock, and from one to the next. */
internal val OUTSIDE = 6.dp
internal val BETWEEN = 4.dp
/** Along the middle of the line. */
internal val CORNER = 20.dp
/** How wide an outline is while the panel of its part is open. */
internal val OPEN_LINE = 2.2.dp
private val HANDLE = 4.dp

/** How much further out an outline is while the panel of its part is open. */
private val GROWTH = DpSize(3.dp, 3.dp)
/** How far inside it starts when it appears. */
private val START = DpSize((-5).dp, (-5).dp)

/** Of an [Outline]: 0 hidden, 1 shown, 2 the panel of its part is open. */
@Composable
internal fun outlineStage(shown: Boolean, open: Boolean = false): State<Float> =
    animateFloatAsState(if (!shown) 0f else if (open) 2f else 1f, spring(.75f, 420f))

private fun outset(stage: Float, growth: DpSize) = if (stage < 1) lerp(START, DpSize.Zero, stage) else growth * (stage - 1)

/** Comes out of what it is around, and grows once more and gets thicker when that is opened. */
@Composable
internal fun Outline(modifier: Modifier, stage: State<Float>, growth: DpSize = GROWTH, shape: Shape = continuous(CORNER)) {
    val width = remember(stage) { { lerp(1.2.dp, OPEN_LINE, (stage.value - 1).coerceIn(0f, 1f)) } }
    val outset = remember(stage, growth) { { outset(stage.value, growth) } }
    Box(modifier.graphicsLayer {
        alpha = .8f * stage.value.coerceIn(0f, 1f)
        // A layer would cut off what is outside.
        compositingStrategy = CompositingStrategy.ModulateAlpha
    }.materialBorder(width, outset, shape))
}
