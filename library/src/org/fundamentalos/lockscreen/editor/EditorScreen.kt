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

import android.content.res.Resources
import android.view.RoundedCorner
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpRect
import androidx.compose.ui.unit.dp
import java.time.ZoneId
import java.util.Locale
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.fundamentalos.lockscreen.LockscreenState
import org.fundamentalos.lockscreen.clock.ClockState
import org.fundamentalos.lockscreen.clockSpace
import org.fundamentalos.lockscreen.config.LockscreenConfig
import org.fundamentalos.lockscreen.config.Widget
import org.fundamentalos.lockscreen.layout.LockscreenFrame
import org.fundamentalos.lockscreen.part.SensorButton
import org.fundamentalos.lockscreen.part.lunarDate
import org.fundamentalos.ui.component.Panel
import org.fundamentalos.ui.foundation.PillShape
import org.fundamentalos.ui.foundation.Standard
import org.fundamentalos.ui.foundation.drawContinuous
import org.fundamentalos.ui.foundation.textStyle
import org.fundamentalos.ui.foundation.underLine
import org.fundamentalos.ui.material.Backdrop
import org.fundamentalos.ui.material.BackdropState
import org.fundamentalos.ui.material.LocalBackdrop
import org.fundamentalos.ui.material.Material
import org.fundamentalos.ui.material.drawMaterial
import org.fundamentalos.ui.material.material
import org.fundamentalos.ui.material.surface

/** Lock is how it opens and closes: the lock screen as it is, from edge to edge. */
private enum class Stage { Lock, Choose, Edit }

private fun configSaver(resources: Resources) =
    Saver<LockscreenConfig, String>({ it.toJson() }, { LockscreenConfig.fromJson(it, resources) })

/** Fills the display. */
@Composable
fun EditorScreen(host: EditorHost) {
    // Everything saveable is what the user has done so far: it outlives the process, for example while the wallpaper
    // picker is open.
    val resources = LocalContext.current.resources
    var draft by rememberSaveable(stateSaver = remember(resources) { configSaver(resources) }) { mutableStateOf(host.saved) }
    var stage by rememberSaveable { mutableStateOf(Stage.Lock) }
    var panel by rememberSaveable { mutableStateOf<EditPart?>(null) }
    // What the user has put into the corners: null is what was there before, "" nothing at all.
    var start by rememberSaveable { mutableStateOf<String?>(null) }
    var end by rememberSaveable { mutableStateOf<String?>(null) }

    val view = LocalView.current
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()

    LaunchedEffect(host) { host.run(snapshotFlow { draft.widgets }) }
    // Those of an app that is gone would keep their place forever. If it comes back, it has to ask again.
    LaunchedEffect(host.widgets.all) {
        val known = host.widgets.all?.map { it.id }?.toSet().orEmpty()
        val apps = known.map { it.substringBefore('/') }.toSet()
        if (known.isNotEmpty()) draft = draft.copy(
            widgets = draft.widgets.filter { it !is Widget.Provided || it.id in known },
            publicApps = draft.publicApps intersect apps,
        )
    }

    // One that cannot be used is not on the lock screen either.
    fun button(id: String?) = host.corners?.affordances?.find { it.button.id == id && it.enabled }?.button
    val startNow by rememberUpdatedState(button(start ?: host.corners?.start))
    val endNow by rememberUpdatedState(button(end ?: host.corners?.end))
    val state = remember(host) {
        object : LockscreenState {
            override val config get() = draft
            override val clocks get() = host.clocks
            override val clock get() = host.clock
            override val lock get() = host.lock
            override val start get() = startNow
            override val end get() = endNow
            override val ticker = null
            override fun content(id: String) =
                host.widgets.content(id, host.clock.minute().atZone(ZoneId.systemDefault()).toInstant().toEpochMilli())
        }
    }

    var leaving by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    val message = remember { MessageState() }
    val notSaved = stringResource(R.string.fundamental_editor_not_saved)
    val noPicker = stringResource(R.string.fundamental_editor_no_picker)
    val homeLater = stringResource(R.string.fundamental_editor_home_later)
    fun close() { panel = null }
    fun leave() {
        close()
        leaving = true
        stage = Stage.Lock
    }
    fun cancel() {
        if (saving || leaving) return
        // It turns back into the lock screen as it is.
        draft = host.saved
        start = null
        end = null
        leave()
    }
    fun save(then: () -> Unit) {
        if (saving || leaving) return
        saving = true
        close()
        scope.launch {
            val saved = host.save(draft, start.takeIf { it != host.corners?.start }, end.takeIf { it != host.corners?.end })
            saving = false
            if (saved) then() else message.show(notSaved)
        }
    }
    /** Opening another app from the lock screen ends the editor, so nothing may be lost. */
    fun away(open: () -> Unit) = if (host.isOverWallpaper) save(open) else open()
    // Also on the way out, where it does nothing: it must not reach what is behind the editor.
    BackHandler { if (panel != null) close() else cancel() }

    LaunchedEffect(host.isReady) {
        if (!host.isReady) return@LaunchedEffect
        // First it is seen as the lock screen.
        withFrameNanos {}
        if (stage == Stage.Lock && !leaving) stage = Stage.Choose
    }

    // 0: the lock screen fills the display. 1: it and the home screen lie side by side as cards.
    val small = remember { Animatable(if (stage == Stage.Choose) 1f else 0f) }
    // The picture of the wallpaper on the card. Where the real one is behind the editor, that takes over at full size.
    val picture = remember { Animatable(1f) }
    LaunchedEffect(stage, leaving) {
        if (stage == Stage.Choose) picture.snapTo(1f)
        small.animateTo(if (stage == Stage.Choose) 1f else 0f, ZOOM)
        if (stage != Stage.Choose && (stage == Stage.Edit || leaving) && host.isOverWallpaper) {
            host.onFullSize(leaving)
            picture.animateTo(0f, tween(UNCOVER))
        }
        if (leaving) host.onClosed()
    }
    if (!host.isReady) return

    val shown = host.lockWallpaper?.backdrop
    val statusBar = host.statusBar
    val page = remember(shown) { BackdropState(shown) }
    val lock = remember(shown) { BackdropState(shown) }
    val round = remember { view.display?.getRoundedCorner(RoundedCorner.POSITION_TOP_LEFT)?.radius?.toFloat() ?: 0f }

    CompositionLocalProvider(LocalBackdrop provides page) {
        BoxWithConstraints(Modifier.fillMaxSize().then(if (host.isOverWallpaper) Modifier else Modifier.background(Color.Black)).onPlaced { page.coordinates = it }) {
            val w = maxWidth
            val h = maxHeight
            val sensor = with(density) {
                host.sensor?.let { DpRect(it.left.toDp(), it.top.toDp(), it.right.toDp(), it.bottom.toDp()) }
            }
            // The same as on the lock screen of a phone without a sensor under the display.
            val sensorPlace = sensor ?: DpRect(w / 2, h * .78f, w / 2, h * .78f)

            // Always there, but behind the lock screen: it comes into view as that gets smaller.
            Box(Modifier.fillMaxSize().graphicsLayer { alpha = if (small.value == 0f) 0f else 1f }) {
                shown?.let { Image(it.blurred(Material.SurfaceDim), null, Modifier.fillMaxSize(), contentScale = ContentScale.FillBounds) }
                ChooseText(w, h, stage == Stage.Choose, { small.value }, ::cancel)
            }

            // The two screens move as one, like seen from further away.
            Box(Modifier.fillMaxSize().graphicsLayer {
                val p = small.value
                val s = 1 + (SCALE - 1) * p
                transformOrigin = TransformOrigin(0f, 0f)
                scaleX = s; scaleY = s
                translationX = w.toPx() * LEFT * p
                translationY = h.toPx() * TOP * p
            }) {
                val home = host.homeWallpaper ?: host.lockWallpaper
                val homeLabel = stringResource(R.string.fundamental_editor_home)
                Card({ small.value }, round, home?.backdrop, Modifier.offset(x = w * NEXT)
                    .clickable(null, null, enabled = stage == Stage.Choose) { message.show(homeLater) }
                    .semantics { contentDescription = homeLabel }) {
                    (home?.picture ?: home?.backdrop?.blurred(Material.SurfaceDim))?.let { Image(it, null, Modifier.fillMaxSize(), contentScale = ContentScale.FillBounds) }
                    HomeSketch(1 / SCALE, Modifier.fillMaxSize().padding(10.dp / SCALE))
                }
                Card({ small.value }, round, shown) {
                    LockscreenPreview(
                        state, host.lockWallpaper, sensorPlace, statusBar,
                        // While a panel is open, the parts of the lock screen still react; the rest closes it.
                        Modifier.pointerInput(panel != null) { if (panel != null) detectTapGestures { close() } }
                            .then(if (stage == Stage.Edit) Modifier else Modifier.clearAndSetSemantics {}),
                        pictureAlpha = { picture.value },
                        dim = host.dim,
                        charging = host.charging,
                        editing = if (stage != Stage.Edit) null else LockscreenEditing(
                            open = panel,
                            onOpen = { panel = it },
                            onChange = { draft = it },
                            onRemoveButton = { if (it) start = "" else end = "" },
                        ),
                    )
                    if (sensor != null) {
                        val ring by animateFloatAsState(if (host.isSensorShown && stage != Stage.Edit) 1f else 0f)
                        Box(Modifier.fillMaxSize().graphicsLayer { alpha = ring }) { Fingerprint(sensor, shown, host.clock) }
                    }
                    if (stage == Stage.Edit && panel == null) EditTargets(
                        LockscreenFrame(w, h, sensorPlace, statusBar, draft, state.clockSpace()), draft, host.clock, { draft = it }, { panel = it })
                    AnimatedVisibility(stage == Stage.Edit && panel == null, enter = fadeIn(), exit = fadeOut()) {
                        CompositionLocalProvider(LocalBackdrop provides lock) {
                            Box(Modifier.fillMaxSize().onPlaced { lock.coordinates = it }) {
                                EditBar(statusBar, ::cancel, { save(::leave) }, onWallpaper = { away { if (!host.chooseWallpaper()) message.show(noPicker) } })
                            }
                        }
                    }
                    if (stage == Stage.Choose) {
                        val label = stringResource(R.string.fundamental_editor_lock)
                        Box(Modifier.fillMaxSize().clickable(null, null, onClickLabel = stringResource(R.string.fundamental_editor_title)) {
                            stage = Stage.Edit
                        }.semantics { contentDescription = label })
                    }
                }
            }
            val titles = mapOf(
                EditPart.Clock to stringResource(R.string.fundamental_editor_clock),
                EditPart.Widgets to stringResource(R.string.fundamental_editor_add_widgets),
                EditPart.Start to stringResource(R.string.fundamental_editor_button_start),
                EditPart.End to stringResource(R.string.fundamental_editor_button_end),
            )
            Panel(panel, { titles[it].orEmpty() }, ::close,
                bottom = { if (it == EditPart.Start || it == EditPart.End) 104.dp else 10.dp }, // leaves the buttons free
                modal = false) {
                val affordances = host.corners?.affordances.orEmpty()
                when (it) {
                    EditPart.Clock -> ClockPanel(draft, host.clocks, host.clock, shown) { draft = it }
                    EditPart.Widgets -> WidgetPanel(draft, state, host.widgets.all.orEmpty(), h * .33f, host) { draft = it }
                    EditPart.Start -> ButtonPanel(affordances, startNow, host, { i -> away { host.open(i) } }) { start = it.id; close() }
                    EditPart.End -> ButtonPanel(affordances, endNow, host, { i -> away { host.open(i) } }) { end = it.id; close() }
                    EditPart.Wallpaper -> {} // the system's picker does that
                }
            }
            Message(message)
        }
    }
}

/** A line that goes away by itself. Not a toast: those are behind the lock screen. */
@Stable
private class MessageState {
    var text by mutableStateOf("")
        private set
    /** Grows with each, so that the same one again stays longer. */
    var count by mutableIntStateOf(0)
        private set
    var isShown by mutableStateOf(false)

    fun show(text: String) {
        this.text = text
        count++
        isShown = true
    }
}

@Composable
private fun BoxScope.Message(state: MessageState) {
    LaunchedEffect(state.count) {
        delay(MESSAGE_MILLIS)
        state.isShown = false
    }
    AnimatedVisibility(state.isShown, Modifier.align(Alignment.BottomCenter).padding(start = 32.dp, end = 32.dp, bottom = 96.dp), fadeIn(), fadeOut()) {
        BasicText(state.text, Modifier.surface(PillShape, Material.SurfaceDim).semantics { liveRegion = LiveRegionMode.Polite }
            .padding(horizontal = 18.dp, vertical = 11.dp), textStyle(15f, 500, Color.White).copy(textAlign = TextAlign.Center))
    }
}

/** The parts of the lock screen only react to touches. These lie over them for TalkBack and take none. */
@Composable
private fun EditTargets(f: LockscreenFrame, config: LockscreenConfig, clock: ClockState, onChange: (LockscreenConfig) -> Unit,
    onOpen: (EditPart) -> Unit) {
    @Composable fun Target(label: String, top: Dp, height: Dp, onClick: () -> Unit) =
        Box(Modifier.offset(y = top).padding(horizontal = 10.dp).fillMaxWidth().height(height).semantics {
            role = Role.Button
            contentDescription = label
            onClick { onClick(); true }
        })
    if (f.hasDate) lunarDate(clock.minute().toLocalDate(), Locale.getDefault())?.let {
        Target(it.toString(), f.dateBaseline - 30.dp, 44.dp) { onChange(config.copy(lunar = !config.lunar)) }
    }
    Target(stringResource(R.string.fundamental_editor_clock), f.clockTop, f.clockHeight) { onOpen(EditPart.Clock) }
    Target(stringResource(R.string.fundamental_editor_widgets), f.rowTop, f.rowHeight) { onOpen(EditPart.Widgets) }
}

@Composable
private fun Fingerprint(sensor: DpRect, backdrop: Backdrop?, clock: ClockState) {
    val state = remember(backdrop) { BackdropState(backdrop) }
    CompositionLocalProvider(LocalBackdrop provides state) {
        Box(Modifier.fillMaxSize().onPlaced { state.coordinates = it }) {
            SensorButton(clock, Modifier.offset(sensor.left, sensor.top)
                .size(sensor.right - sensor.left, sensor.bottom - sensor.top))
        }
    }
}

@Composable
private fun Pill(text: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Box(modifier.clip(PillShape).clickable(onClick = onClick), Alignment.Center) {
        BasicText(text, Modifier.padding(horizontal = 18.dp, vertical = 9.dp).material(), textStyle(16f, 600, Color.White))
    }
}

/** One of the two screens. As it gets smaller, the display's round corners become its own and a line grows around it. */
@Composable
private fun Card(small: () -> Float, round: Float, backdrop: Backdrop?, modifier: Modifier = Modifier, content: @Composable BoxScope.() -> Unit) {
    val state = remember(backdrop) { BackdropState(backdrop) }
    fun Density.corner() = (round + (CARD_CORNER.toPx() / SCALE - round) * small()).coerceAtLeast(0f)
    fun Density.line() = 1.5.dp.toPx() / SCALE * small().coerceAtLeast(0f)
    CompositionLocalProvider(LocalBackdrop provides state) {
        Box(modifier.fillMaxSize()) {
            Box(Modifier.fillMaxSize().onPlaced { state.coordinates = it }.graphicsLayer {
                clip = small() > 0
                shape = underLine(line() / 2, corner())
            }, content = content)
            Box(Modifier.fillMaxSize().graphicsLayer { alpha = if (small() > 0) 1f else 0f }.drawMaterial {
                val line = line()
                drawContinuous(it, Offset(line / 2, line / 2), Size(size.width - line, size.height - line), corner() - line / 2, Stroke(line))
            })
        }
    }
}

private val ZOOM = tween<Float>(400, easing = Standard)
/** From the picture of the wallpaper to the real one, in milliseconds. */
private const val UNCOVER = 250
private const val MESSAGE_MILLIS = 2_500L

// Where the cards end up, as parts of the display.
private const val SCALE = .43f
private const val LEFT = .053f
private const val TOP = .24f
/** From one screen to the next, before scaling. */
private const val NEXT = (.517f - LEFT) / SCALE
private val CARD_CORNER = 34.dp

/** The names stay below their cards. TalkBack finds them on the cards. */
@Composable
private fun BoxScope.ChooseText(w: Dp, h: Dp, active: Boolean, small: () -> Float, onCancel: () -> Unit) {
    Box(Modifier.fillMaxSize().then(if (active) Modifier else Modifier.clearAndSetSemantics {})) {
        Pill(stringResource(R.string.fundamental_editor_cancel), Modifier.offset(18.dp, 72.dp), onClick = { if (active) onCancel() })
        val names = listOf(stringResource(R.string.fundamental_editor_lock), stringResource(R.string.fundamental_editor_home))
        for ((n, text) in names.withIndex())
            Box(Modifier.width(w).clearAndSetSemantics {}.graphicsLayer {
                val p = small()
                val s = 1 + (SCALE - 1) * p
                translationX = w.toPx() * (LEFT * p + (n * NEXT + .5f) * s - .5f)
                translationY = h.toPx() * (TOP * p + s) + 14.dp.toPx()
            }, Alignment.Center) { BasicText(text, Modifier.material(), textStyle(16f, 600)) }
    }
}

@Composable
private fun HomeSketch(unit: Float, modifier: Modifier) {
    Box(modifier.drawMaterial {
        val gap = 7.dp.toPx() * unit
        val c = (size.width - 3 * gap) / 4
        fun block(x: Int, y: Float, n: Int = 1) = drawContinuous(it, Offset(x * (c + gap), y),
            Size(n * c + (n - 1) * gap, n * c + (n - 1) * gap), c * .28f)
        val top = 24.dp.toPx() * unit
        block(0, top, 2)
        for (r in 0..1) for (x in 2..3) block(x, top + r * (c + gap))
        for (x in 0..3) block(x, top + 2 * (c + gap))
        val bar = c * .62f
        val dock = size.height - 14.dp.toPx() * unit - bar
        for (x in 0..3) block(x, dock - gap - c)
        drawContinuous(it, Offset(0f, dock), Size(size.width, bar), bar / 2)
    })
}
