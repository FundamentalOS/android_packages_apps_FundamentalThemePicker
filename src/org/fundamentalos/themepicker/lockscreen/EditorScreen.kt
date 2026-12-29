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

package org.fundamentalos.themepicker.lockscreen

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.provider.Settings
import android.text.format.DateFormat
import android.util.Log
import android.view.RoundedCorner
import android.view.WindowInsets
import android.widget.Toast
import androidx.activity.ComponentActivity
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
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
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
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpRect
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.repeatOnLifecycle
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.Locale
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.fundamentalos.lockscreen.LockscreenContract
import org.fundamentalos.lockscreen.LockscreenState
import org.fundamentalos.lockscreen.clock.ClockState
import org.fundamentalos.lockscreen.clock.ClockStore
import org.fundamentalos.lockscreen.clockHeights
import org.fundamentalos.lockscreen.config.LockscreenConfig
import org.fundamentalos.lockscreen.config.Widget
import org.fundamentalos.lockscreen.layout.LockscreenFrame
import org.fundamentalos.lockscreen.part.LockState
import org.fundamentalos.lockscreen.part.SensorRing
import org.fundamentalos.lockscreen.part.lunarDate
import org.fundamentalos.themepicker.R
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

internal const val TAG = "LockscreenEditor"

/** How long SystemUI takes to show it, in milliseconds. */
private const val FADE_IN = 150L

/** Lock is how it opens and closes: the lock screen as it is, from edge to edge. */
private enum class Stage { Lock, Choose, Edit }

private val ConfigSaver = Saver<LockscreenConfig, String>({ it.toJson() }, { LockscreenConfig.fromJson(it) })

@Composable
internal fun EditorScreen(
    activity: EditorActivity,
    /** The window is opaque from now on. */
    onCovered: () -> Unit,
    /** It turns back into the lock screen. */
    onLeaving: () -> Unit,
    onClosed: () -> Unit,
) {
    // Everything saveable is what the user has done so far: it outlives the process, for example while the wallpaper
    // picker is open.
    var draft by rememberSaveable(stateSaver = ConfigSaver) { mutableStateOf(readConfig(activity)) }
    var stage by rememberSaveable { mutableStateOf(Stage.Lock) }
    var panel by rememberSaveable { mutableStateOf<EditPart?>(null) }
    // What the user has put into the corners: null is what was there before, "" nothing at all.
    var start by rememberSaveable { mutableStateOf<String?>(null) }
    var end by rememberSaveable { mutableStateOf<String?>(null) }

    val view = LocalView.current
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()

    val source = remember { WallpaperSource(activity) }
    val wallpapers = source.wallpapers
    WhileStarted(activity) { source.run(view) }
    val shown = wallpapers?.lock

    var system by remember { mutableStateOf<SystemUi?>(null) }
    WhileStarted(activity) { system = withContext(Dispatchers.IO) { readSystemUi(activity) } }

    val widgetHost = remember { WidgetHost(activity.applicationContext) }
    WhileStarted(activity) { widgetHost.run(snapshotFlow { draft.widgets }) }
    // Those of an app that is gone would keep their place forever.
    LaunchedEffect(widgetHost.widgets) {
        val known = widgetHost.widgets?.map { it.id }.orEmpty()
        if (known.isNotEmpty() && draft.widgets.any { it is Widget.Provided && it.id !in known })
            draft = draft.copy(widgets = draft.widgets.filter { it !is Widget.Provided || it.id in known })
    }

    val time = remember { mutableStateOf(LocalDateTime.now()) }
    var is24Hour by remember { mutableStateOf(DateFormat.is24HourFormat(activity)) }
    WhileStarted(activity) {
        is24Hour = DateFormat.is24HourFormat(activity)
        while (true) {
            time.value = LocalDateTime.now()
            delay(1000L - System.currentTimeMillis() % 1000)
        }
    }
    val minute = remember { derivedStateOf { time.value.withSecond(0).withNano(0) } }
    val clockState = remember(is24Hour) { ClockState({ time.value }, { minute.value }, is24Hour) }
    var charging by remember { mutableStateOf<String?>(null) }
    WhileStarted(activity) { chargingFlow(activity).collect { charging = it } }

    // One that cannot be used is not on the lock screen either.
    fun button(id: String?) = system?.affordances?.find { it.button.id == id && it.enabled }?.button
    val startButton = button(start ?: system?.start)
    val endButton = button(end ?: system?.end)

    val clockNow by rememberUpdatedState(clockState)
    val startNow by rememberUpdatedState(startButton)
    val endNow by rememberUpdatedState(endButton)
    val clocks = remember { ClockStore(activity.applicationContext) }
    WhileStarted(activity) { clocks.refresh() }
    val state = remember {
        object : LockscreenState {
            override val config get() = draft
            override val clocks = clocks
            override val clock get() = clockNow
            override val lock get() = if (activity.isOverLockscreen) LockState.Unlocked else LockState.Locked
            override val start get() = startNow
            override val end get() = endNow
            override val ticker = null
            override fun content(id: String) = widgetHost.content(id, minute.value.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli())
        }
    }

    var leaving by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    fun close() { panel = null }
    fun leave() {
        close()
        if (!leaving) onLeaving()
        leaving = true
        stage = Stage.Lock
    }
    fun done() {
        if (saving || leaving) return
        saving = true
        close()
        scope.launch {
            val saved = withContext(Dispatchers.IO + NonCancellable) {
                save(activity, draft, start.takeIf { it != system?.start }, end.takeIf { it != system?.end })
            }
            saving = false
            if (saved) leave() else toast(activity, R.string.fundamental_editor_not_saved)
        }
    }
    BackHandler(!leaving) { if (panel != null) close() else leave() }

    // It opens as the lock screen, so it waits for the parts of that which do not appear one by one.
    val ready = wallpapers != null && system != null
    LaunchedEffect(ready) {
        if (!ready) return@LaunchedEffect
        withFrameNanos {}
        onCovered()
        // The lock screen is still in front of it for a moment.
        if (activity.isOverLockscreen) delay(FADE_IN)
        if (stage == Stage.Lock && !leaving) stage = Stage.Choose
    }

    // 0: the lock screen fills the display. 1: it and the home screen lie side by side as cards.
    val small = remember { Animatable(if (stage == Stage.Choose) 1f else 0f) }
    LaunchedEffect(stage, leaving) {
        small.animateTo(if (stage == Stage.Choose) 1f else 0f, ZOOM)
        if (leaving) onClosed()
    }
    if (!ready) return

    val statusBar = with(density) {
        activity.windowManager.currentWindowMetrics.windowInsets.getInsetsIgnoringVisibility(WindowInsets.Type.statusBars()).top.toDp()
    }
    val page = remember(shown) { BackdropState(shown) }
    val lock = remember(shown) { BackdropState(shown) }
    val round = remember { activity.display?.getRoundedCorner(RoundedCorner.POSITION_TOP_LEFT)?.radius?.toFloat() ?: 0f }

    CompositionLocalProvider(LocalBackdrop provides page) {
        BoxWithConstraints(Modifier.fillMaxSize().background(Color.Black).onPlaced { page.coordinates = it }) {
            val w = maxWidth
            val h = maxHeight
            val sensor = with(density) {
                system?.sensor?.let { DpRect(it.left.toDp(), it.top.toDp(), it.right.toDp(), it.bottom.toDp()) }
            }
            // The same as on the lock screen of a phone without a sensor under the display.
            val sensorPlace = sensor ?: DpRect(w / 2, h * .78f, w / 2, h * .78f)

            // Always there, but behind the lock screen: it comes into view as that gets smaller.
            Box(Modifier.fillMaxSize().graphicsLayer { alpha = if (small.value == 0f) 0f else 1f }) {
                shown?.let { Image(it.blurred(Material.Page), null, Modifier.fillMaxSize(), contentScale = ContentScale.FillBounds) }
                ChooseText(w, h, stage == Stage.Choose, { small.value }, ::leave)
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
                val home = wallpapers?.home ?: shown
                val homeLabel = stringResource(R.string.fundamental_editor_home)
                Card({ small.value }, round, home, Modifier.offset(x = w * NEXT)
                    .clickable(null, null, enabled = stage == Stage.Choose) { toast(activity, R.string.fundamental_editor_home_later) }
                    .semantics { contentDescription = homeLabel }) {
                    home?.let { Image(it.wallpaper, null, Modifier.fillMaxSize(), contentScale = ContentScale.FillBounds) }
                    HomeSketch(1 / SCALE, Modifier.fillMaxSize().padding(10.dp / SCALE))
                }
                Card({ small.value }, round, shown) {
                    LockscreenPreview(
                        state, shown, sensorPlace, statusBar,
                        // While a panel is open, the parts of the lock screen still react; the rest closes it.
                        Modifier.pointerInput(panel != null) { if (panel != null) detectTapGestures { close() } }
                            .then(if (stage == Stage.Edit) Modifier else Modifier.clearAndSetSemantics {}),
                        charging = charging,
                        editing = if (stage != Stage.Edit) null else LockscreenEditing(
                            open = panel,
                            onOpen = { panel = it },
                            onChange = { draft = it },
                            onRemoveButton = { if (it) start = "" else end = "" },
                        ),
                    )
                    if (sensor != null) {
                        val ring by animateFloatAsState(if (stage == Stage.Edit) 0f else 1f)
                        Box(Modifier.fillMaxSize().graphicsLayer { alpha = ring }) { Fingerprint(sensor, shown, clockState) }
                    }
                    if (stage == Stage.Edit && panel == null) EditTargets(
                        LockscreenFrame(w, h, sensorPlace, statusBar, draft, state.clockHeights()), draft, clockState, { draft = it }, { panel = it })
                    AnimatedVisibility(stage == Stage.Edit && panel == null, enter = fadeIn(), exit = fadeOut()) {
                        CompositionLocalProvider(LocalBackdrop provides lock) {
                            Box(Modifier.fillMaxSize().onPlaced { lock.coordinates = it }) {
                                EditBar(statusBar, ::leave, ::done, onWallpaper = { activity.awayFromLockscreen { pickWallpaper(activity) } })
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
                val affordances = system?.affordances.orEmpty()
                when (it) {
                    EditPart.Clock -> ClockPanel(draft, clocks, clockState, shown) { draft = it }
                    EditPart.Widgets -> WidgetPanel(draft, state, widgetHost.widgets.orEmpty(), h * .33f) { draft = it }
                    EditPart.Start -> ButtonPanel(affordances, startButton) { start = it.id; close() }
                    EditPart.End -> ButtonPanel(affordances, endButton) { end = it.id; close() }
                    EditPart.Wallpaper -> {} // the system's picker does that
                }
            }
        }
    }
}

/** Runs [block] from every start of the activity to the next stop. */
@Composable
private fun WhileStarted(activity: ComponentActivity, block: suspend CoroutineScope.() -> Unit) =
    LaunchedEffect(Unit) { activity.repeatOnLifecycle(Lifecycle.State.STARTED, block) }

private fun readConfig(context: Context) =
    LockscreenConfig.fromJson(Settings.Secure.getString(context.contentResolver, LockscreenContract.SETTING_CONFIG))

/** [start] and [end] are ids of quick affordances; null leaves that corner as it is. SystemUI observes all of this. */
private fun save(context: Context, config: LockscreenConfig, start: String?, end: String?): Boolean = try {
    Settings.Secure.putString(context.contentResolver, LockscreenContract.SETTING_CONFIG, config.toJson()) &&
        (start == null || writeAffordance(context, SLOT_START, start)) && (end == null || writeAffordance(context, SLOT_END, end))
} catch (e: RuntimeException) { // no permission, or whatever SystemUI throws
    Log.e(TAG, "not saved", e)
    false
}

private fun toast(c: Context, text: Int) = Toast.makeText(c, text, Toast.LENGTH_SHORT).show()

private fun pickWallpaper(activity: ComponentActivity) {
    val intent = Intent(Intent.ACTION_SET_WALLPAPER)
    // The system's own; any other only if that is missing.
    for (i in listOf(Intent(intent).setPackage("com.android.wallpaper"), intent)) try {
        return activity.startActivity(i)
    } catch (_: ActivityNotFoundException) {
    }
    toast(activity, R.string.fundamental_editor_no_picker)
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
    lunarDate(clock.minute().toLocalDate(), Locale.getDefault())?.let {
        Target(it, f.dateBaseline - 30.dp, 44.dp) { onChange(config.copy(lunar = !config.lunar)) }
    }
    Target(stringResource(R.string.fundamental_editor_clock), f.clockTop, f.clockHeight) { onOpen(EditPart.Clock) }
    Target(stringResource(R.string.fundamental_editor_widgets), f.rowTop, f.rowHeight) { onOpen(EditPart.Widgets) }
}

@Composable
private fun Fingerprint(sensor: DpRect, backdrop: Backdrop?, clock: ClockState) {
    val state = remember(backdrop) { BackdropState(backdrop) }
    CompositionLocalProvider(LocalBackdrop provides state) {
        Box(Modifier.fillMaxSize().onPlaced { state.coordinates = it }) {
            SensorRing(clock, Modifier.offset(sensor.left, sensor.top)
                .size(sensor.right - sensor.left, sensor.bottom - sensor.top).padding(6.dp))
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
