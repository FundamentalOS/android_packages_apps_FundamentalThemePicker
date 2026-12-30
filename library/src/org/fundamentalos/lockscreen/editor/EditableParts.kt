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
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.coerceIn
import androidx.compose.ui.unit.dp
import java.util.Locale
import org.fundamentalos.lockscreen.LockscreenState
import org.fundamentalos.lockscreen.clock.Clock
import org.fundamentalos.lockscreen.clock.ClockPart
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
    if (lunarDate(state.clock.minute().toLocalDate(), Locale.getDefault()) == null) return
    Box(Modifier.align(Alignment.TopCenter).offset(y = f.dateBaseline - 30.dp).padding(horizontal = 10.dp).fillMaxWidth().height(44.dp)
        .then(if (editing == null) Modifier else Modifier.tap { edit?.onChange(current.copy(lunar = !current.lunar)) })) {
        Outline(Modifier.fillMaxSize(), editing != null && editing.open == null)
    }
}

@Composable
internal fun BoxScope.EditableClock(f: LockscreenFrame, state: LockscreenState, editing: LockscreenEditing?) {
    val config = state.config
    val current by rememberUpdatedState(config)
    val frame by rememberUpdatedState(f)
    val edit by rememberUpdatedState(editing)
    var stretching by remember { mutableStateOf(false) }
    val settling by animateDpAsState(f.clockHeight, if (stretching) snap() else spring(stiffness = 500f))
    val height = if (stretching) f.clockHeight else settling // exactly under the finger
    val lowest = state.clocks.byId(config.clock).heights(config.clockSettings).start.value
    val view = LocalView.current
    ClockPart(f, state, height)
    if (editing != null) Box(Modifier.align(Alignment.TopCenter).offset(y = f.clockTop).padding(horizontal = f.side).fillMaxWidth()
        .height(height).tap { edit?.onOpen(EditPart.Clock) })
    val clockShown = editing != null && (editing.open == null || editing.open == EditPart.Clock)
    Outline(Modifier.align(Alignment.TopCenter).offset(y = f.clockTop - 10.dp).padding(horizontal = 10.dp).fillMaxWidth()
        .height(height + 20.dp), clockShown)
    AnimatedVisibility(f.stretches && clockShown,
        Modifier.align(Alignment.TopEnd).offset(y = f.clockTop + height + 10.dp - 44.dp), fadeIn(), fadeOut()) {
        Box(
            // It is at the edge, where a drag would otherwise be the back gesture.
            Modifier.size(54.dp, 46.dp).systemGestureExclusion()
                .pointerInput(config.clock, lowest) {
                    var h = 0f
                    var place = WidgetPlace.Bottom
                    detectDragGestures(
                        onDragStart = { h = frame.clockHeight.value; place = current.widgetPlace; stretching = true },
                        onDragEnd = { stretching = false },
                        onDragCancel = { stretching = false },
                    ) { change, drag ->
                        change.consume()
                        h += drag.y / density
                        val to = h.coerceIn(lowest, frame.maxClock.value)
                        // The widgets make room at once, and come back if it ends where it began.
                        val next = current.copy(clockHeight = if (to > lowest) to else 0f, widgetPlace = if (to > lowest) WidgetPlace.Bottom else place)
                        if (next.widgetPlace != current.widgetPlace && current.widgets.isNotEmpty())
                            view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                        edit?.onChange(next)
                    }
                },
        ) {
            // The corner of the outline, drawn thicker towards the inside, so that it keeps off the widgets below.
            Canvas(Modifier.fillMaxSize().material()) {
                val x = size.width - 10.dp.toPx() - HANDLE.toPx() / 2
                val y = 44.dp.toPx() - HANDLE.toPx() / 2
                val p = continuousCorner(Offset(x, y), (CORNER - HANDLE / 2).toPx())
                drawPath(p, Color.White, style = Stroke(HANDLE.toPx(), cap = StrokeCap.Round))
            }
        }
    }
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
            Outline(Modifier.requiredSize(f.shortcut + 12.dp), marked, shape = CircleShape)
        }
        AnimatedVisibility(marked && button != null,
            Modifier.align(if (start) Alignment.TopStart else Alignment.TopEnd).offset(
                x = if (start) f.shortcutInset - 13.dp else -(f.shortcutInset + f.shortcut - 23.dp), y = f.shortcutY - f.shortcut / 2 - 13.dp), fadeIn(), fadeOut()) {
            RemoveBadge(stringResource(R.string.fundamental_editor_remove)) { edit?.onRemoveButton(start) }
        }
    }
}

private val CORNER = 20.dp
private val HANDLE = 4.dp

@Composable
internal fun Outline(modifier: Modifier, shown: Boolean, width: Dp = 1.2.dp, shape: Shape = continuous(CORNER)) {
    val visible by animateFloatAsState(if (shown) .8f else 0f)
    Box(modifier.graphicsLayer { alpha = visible }.materialBorder(width, shape))
}
