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

import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.graphics.drawable.Drawable
import android.widget.CheckBox
import android.widget.FrameLayout
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.BiasAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringArrayResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import java.text.Collator
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.fundamentalos.clock.ClockOption
import org.fundamentalos.clock.ClockSettings
import org.fundamentalos.lockscreen.CornerButton
import org.fundamentalos.lockscreen.LockscreenState
import org.fundamentalos.lockscreen.clock.Clock
import org.fundamentalos.lockscreen.clock.ClockState
import org.fundamentalos.lockscreen.clock.ClockStore
import org.fundamentalos.lockscreen.clock.ClockView
import org.fundamentalos.lockscreen.config.LockscreenConfig
import org.fundamentalos.lockscreen.config.Widget
import org.fundamentalos.lockscreen.part.lunarDate
import org.fundamentalos.lockscreen.widget.LocalAppContext
import org.fundamentalos.lockscreen.widget.WidgetInfo
import org.fundamentalos.lockscreen.widget.WidgetView
import org.fundamentalos.ui.component.Exchange
import org.fundamentalos.ui.component.LocalPanelColors
import org.fundamentalos.ui.component.PANEL_PADDING
import org.fundamentalos.ui.component.PillButton
import org.fundamentalos.ui.component.RoundButton
import org.fundamentalos.ui.component.WeightSlider
import org.fundamentalos.ui.component.panelTile
import org.fundamentalos.ui.foundation.textStyle
import org.fundamentalos.ui.icon.SymbolIcon
import org.fundamentalos.ui.interaction.pressable
import org.fundamentalos.ui.material.Backdrop
import org.fundamentalos.ui.material.Material
import org.fundamentalos.ui.material.material

/** Everything around the lock screen while it is edited; what is on it is edited in place. */
@Composable
internal fun BoxScope.EditBar(statusBar: Dp, onCancel: () -> Unit, onDone: () -> Unit, onWallpaper: () -> Unit) {
    Row(Modifier.align(Alignment.TopCenter).offset(y = statusBar - 7.dp).fillMaxWidth().padding(horizontal = 18.dp),
        Arrangement.SpaceBetween) {
        RoundButton(R.drawable.ic_fundamental_close, stringResource(R.string.fundamental_editor_cancel), onClick = onCancel)
        RoundButton(R.drawable.ic_fundamental_check, stringResource(R.string.fundamental_editor_done), onClick = onDone)
    }
    // Between the shortcuts, in place of the line about charging.
    PillButton(stringResource(R.string.fundamental_editor_wallpaper), Modifier.align(Alignment.BottomCenter).padding(bottom = 32.dp),
        R.drawable.ic_fundamental_image, onClick = onWallpaper)
}

/** null is the material itself. Their names are in fundamental_editor_colors. */
private val COLORS = listOf(null, 0xffffffff, 0xffa8e2fa, 0xffbccdfb, 0xffdacbf8, 0xfff4c3e6, 0xffffbdb5, 0xffffd5a6, 0xfffbea96, 0xffc8f0a9, 0xffa5ecd6)
    .map { it?.toInt() }

/** For showing what a clock is like before anything has been chosen. */
private val PLAIN = ClockSettings(emptyMap())

@Composable
private fun Choices(space: Dp, content: @Composable RowScope.() -> Unit) =
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 18.dp), Arrangement.spacedBy(space), content = content)

@Composable
private fun ItemChoices(clock: Clock, option: ClockOption.Choice, settings: ClockSettings, onChoose: (String) -> Unit) = Choices(10.dp) {
    val chosen = settings.getItem(option.id)?.takeIf { id -> option.items.any { it.id == id } } ?: option.items.firstOrNull()?.id
    for (item in option.items)
        Box(Modifier.size(70.dp, 54.dp).pressable(1.08f, label = item.label) { onChoose(item.id) }
            .semantics { selected = item.id == chosen }
            .panelTile(item.id == chosen), Alignment.Center) {
            Canvas(Modifier.size(54.dp, 24.dp).material()) { drawIntoCanvas { clock.drawItem(it.nativeCanvas, size, option.id, item.id) } }
        }
}

/** What a tile shows is part of its label already. */
private fun Modifier.silent() = clearAndSetSemantics {}

/** What there is to choose from is up to the clocks; only the colour belongs to the lock screen. */
@Composable
internal fun ClockPanel(config: LockscreenConfig, clocks: ClockStore, state: ClockState, backdrop: Backdrop?, onChange: (LockscreenConfig) -> Unit) {
    val colors = LocalPanelColors.current
    val still = remember(state) { ClockState(state.minute, state.minute, state.is24Hour) }
    val clock = clocks.byId(config.clock)
    val settings = config.clockSettings
    fun choose(option: ClockOption, value: String) = onChange(config.copy(clockOptions = config.clockOptions + (option.id to value)))

    Choices(10.dp) {
        for (c in clocks.all) {
            Column(Modifier.pressable(1.05f, label = c.name) { if (c.id != config.clock) onChange(config.copy(clock = c.id, clockHeight = 0f)) }
                .semantics { selected = c.id == clock.id }
                .panelTile(c.id == clock.id).padding(start = 10.dp, end = 10.dp, top = 12.dp, bottom = 9.dp),
                horizontalAlignment = Alignment.CenterHorizontally) {
                Box(Modifier.size(82.dp, 62.dp), Alignment.Center) {
                    val width = 360.dp
                    val height = c.heights(PLAIN).start
                    val s = minOf(82.dp / width, 62.dp / height)
                    ClockView(c, still, PLAIN, config.lunar, Modifier.requiredSize(width, height).graphicsLayer { scaleX = s; scaleY = s })
                }
                BasicText(c.name, Modifier.padding(top = 6.dp).silent(), textStyle(12f, 500, colors.ink))
            }
        }
    }
    val hasLunar = lunarDate(state.minute().toLocalDate(), Locale.getDefault()) != null
    // Those of the last clock stay until they are out of sight.
    Exchange(clock, { c -> c.showsDate to c.options(settings).map(ClockOption::id) }, clip = true) { c ->
        Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
            // With other clocks a tap on the date does this.
            if (c.showsDate && hasLunar) PanelSwitch(stringResource(R.string.fundamental_editor_lunar), config.lunar, Modifier.padding(top = 12.dp)) {
                onChange(config.copy(lunar = it))
            }
            for (option in c.options(settings)) when (option) {
                is ClockOption.Choice -> Box(Modifier.padding(top = 12.dp)) { ItemChoices(c, option, settings) { choose(option, it) } }
                is ClockOption.Range -> WeightSlider(settings.getNumber(option.id, option.min, option.max, option.initial), option.min..option.max,
                    option.label, Modifier.padding(start = 18.dp, end = 18.dp, top = 8.dp)) { choose(option, it.toString()) }
            }
        }
    }
    Box(Modifier.padding(start = 18.dp, end = 18.dp, top = 10.dp).fillMaxWidth().height(.7.dp).background(colors.tile))
    Box(Modifier.padding(top = 12.dp, bottom = 18.dp)) {
        val names = stringArrayResource(R.array.fundamental_editor_colors)
        Choices(12.dp) {
            COLORS.forEachIndexed { i, c ->
                Box(Modifier.size(42.dp).pressable(1.12f, label = names.getOrNull(i)) { onChange(config.copy(color = c)) }
                    .semantics { selected = c == config.color }
                    .then(if (c == config.color) Modifier.border(2.dp, colors.ink, CircleShape) else Modifier).padding(5.dp)
                    .clip(CircleShape)) {
                    if (c != null) Box(Modifier.fillMaxSize().background(Color(c)))
                    else backdrop?.let { Image(it.blurred(Material.Primary), null, Modifier.fillMaxSize(), BiasAlignment(0f, -.5f), ContentScale.Crop) }
                    // Keeps bright ones visible on a bright panel.
                    Box(Modifier.fillMaxSize().border(1.dp, Color.Black.copy(alpha = .12f), CircleShape))
                }
            }
        }
    }
}

private class AppEntry(val widget: Widget.App, val label: String, val icon: Drawable)

/** Only those of this user: apps of the work profile would need the profile saved with them. */
private fun apps(context: Context): List<AppEntry> {
    val pm = context.packageManager
    return pm.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0)
        .map { AppEntry(Widget.App("${it.activityInfo.packageName}/${it.activityInfo.name}"), it.loadLabel(pm).toString(), it.loadIcon(pm)) }
        .distinctBy { it.widget }
        .sortedWith(compareBy(Collator.getInstance()) { it.label })
}

/** The widgets as they will look; a tap adds one. Our own come first, then those of other apps, then the shortcuts. */
@Composable
internal fun WidgetPanel(config: LockscreenConfig, state: LockscreenState, provided: List<WidgetInfo>, height: Dp,
    host: EditorHost, onChange: (LockscreenConfig) -> Unit) {
    val context = LocalContext.current
    val apps = LocalAppContext.current ?: context
    val free = LockscreenConfig.COLUMNS - config.widgets.sumOf(Widget::columns)
    val entries by produceState(emptyList<AppEntry>()) { value = withContext(Dispatchers.IO) { apps(apps) } }
    val own = provided.filter { it.isTrusted }
    val others = provided.filter { !it.isTrusted }.groupBy { it.packageName }
    val present = config.widgets.filterIsInstance<Widget.Provided>().map { it.packageName }.toSet()

    @Composable fun Tile(w: Widget, label: String, icon: Drawable? = null,
        onAdd: () -> Unit = { onChange(config.copy(widgets = config.widgets + w)) }) {
        val can = w !in config.widgets && w.columns <= free
        Column(Modifier.graphicsLayer { alpha = if (can) 1f else .4f }
            .pressable(if (can) 1.08f else 1f, label = label) { if (can) onAdd() }
            .semantics { if (!can) disabled() },
            horizontalAlignment = Alignment.CenterHorizontally) {
            Box(Modifier.fillMaxWidth().height(84.dp).panelTile().silent(), Alignment.Center) {
                WidgetView(w, state)
                if (icon != null) Canvas(Modifier.align(Alignment.BottomEnd).padding(3.dp).size(22.dp)) {
                    icon.setBounds(0, 0, size.width.toInt(), size.height.toInt())
                    drawIntoCanvas { icon.draw(it.nativeCanvas) }
                }
            }
            BasicText(label, Modifier.padding(top = 5.dp).silent(), textStyle(12f, color = LocalPanelColors.current.ink), maxLines = 1,
                overflow = TextOverflow.Ellipsis)
        }
    }

    LazyVerticalGrid(GridCells.Fixed(4), Modifier.fillMaxWidth().height(height), contentPadding = PaddingValues(start = PANEL_PADDING, end = PANEL_PADDING, bottom = PANEL_PADDING),
        horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        items(own, span = { GridItemSpan(it.width) }) { Tile(it.widget, it.name) }
        for ((name, widgets) in others) {
            val isPresent = name in present
            item(span = { GridItemSpan(maxLineSpan) }) {
                Heading(widgets.first().app) {
                    if (isPresent && widgets.any { it.asksPublic }) PanelSwitch(stringResource(R.string.fundamental_editor_widget_public), name in config.publicApps, Modifier.padding(start = 12.dp)) { on ->
                        onChange(config.copy(publicApps = if (on) config.publicApps + name else config.publicApps - name))
                    }
                }
            }
            items(widgets, span = { GridItemSpan(it.width) }) { w ->
                Tile(w.widget, w.name) {
                    fun add(isPublic: Boolean) = onChange(config.copy(widgets = config.widgets + w.widget,
                        publicApps = if (isPublic) config.publicApps + name else config.publicApps - name))
                    // From now on the app runs whenever the lock screen is lit.
                    if (isPresent) add(name in config.publicApps)
                    else introduce(context, host, w.app, asksPublic = widgets.any { it.asksPublic }, ::add)
                }
            }
        }
        item(span = { GridItemSpan(maxLineSpan) }) { Heading(stringResource(R.string.fundamental_editor_apps)) }
        items(entries, key = { it.widget.component }) { Tile(it.widget, it.label, it.icon) }
    }
}

@Composable
private fun Heading(text: String, end: @Composable () -> Unit = {}) =
    Row(Modifier.fillMaxWidth().padding(top = 6.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
        BasicText(text, Modifier.weight(1f, fill = false), textStyle(14f, 600, LocalPanelColors.current.ink), maxLines = 1,
            overflow = TextOverflow.Ellipsis)
        end()
    }

@Composable
private fun PanelSwitch(label: String, isOn: Boolean, modifier: Modifier = Modifier, onChange: (Boolean) -> Unit) {
    val colors = LocalPanelColors.current
    Row(modifier.pressable(1.05f, label = label) { onChange(!isOn) }
        .semantics { toggleableState = ToggleableState(isOn) }
        .panelTile(isOn).padding(horizontal = 10.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        BasicText(label, Modifier.silent(), textStyle(12f, 500, colors.ink), maxLines = 1)
        if (isOn) SymbolIcon(R.drawable.ic_fundamental_check_small, Modifier.padding(start = 5.dp).size(12.dp), colors.ink)
    }
}

/** Before the first widget of an app: what adding it means. */
private fun introduce(context: Context, host: EditorHost, app: String, asksPublic: Boolean, onAdd: (isPublic: Boolean) -> Unit) {
    val dialog = AlertDialog.Builder(host.dialogContext ?: context, host.dialogTheme)
        .setTitle(context.getString(R.string.fundamental_editor_widget_add, app))
        .setMessage(context.getString(R.string.fundamental_editor_widget_about, app))
        .setNegativeButton(android.R.string.cancel, null)
    val box = if (!asksPublic) null else CheckBox(dialog.context).apply { setText(R.string.fundamental_editor_widget_public) }
    if (box != null) {
        val side = (20 * context.resources.displayMetrics.density).toInt()
        dialog.setView(FrameLayout(dialog.context).apply {
            setPadding(side, side / 2, side, 0)
            addView(box)
        })
    }
    dialog.setPositiveButton(R.string.fundamental_editor_widget_confirm) { _, _ -> onAdd(box?.isChecked == true) }
    host.show(dialog.create())
}

private val WidgetInfo.packageName get() = id.substringBefore('/')
private val WidgetInfo.widget get() = Widget.Provided(id, width)

/** As LockscreenConfig reads it back. */
private val WidgetInfo.width get() = columns.coerceIn(1, 2)

/** All that the system offers for the corners. The minus on the button itself leaves the corner empty. */
@Composable
internal fun ButtonPanel(affordances: List<Affordance>, now: CornerButton?, host: EditorHost, onOpen: (Intent) -> Unit,
    onPick: (CornerButton) -> Unit) {
    val colors = LocalPanelColors.current
    val context = LocalContext.current
    if (affordances.isEmpty()) return BasicText(stringResource(R.string.fundamental_editor_no_buttons),
        Modifier.fillMaxWidth().padding(start = 18.dp, end = 18.dp, bottom = 22.dp), textStyle(14f, 500, colors.ink).copy(textAlign = TextAlign.Center))
    // The one in use is in view from the start, with a part of the one before it.
    val before = (affordances.indexOfFirst { it.button.id == now?.id } - 1).coerceAtLeast(0)
    val scroll = rememberScrollState(with(LocalDensity.current) { (102.dp * before).roundToPx() })
    Row(Modifier.horizontalScroll(scroll).padding(start = PANEL_PADDING, end = PANEL_PADDING, bottom = PANEL_PADDING), Arrangement.spacedBy(10.dp)) {
        for (a in affordances) {
            val b = a.button
            Column(Modifier.size(92.dp).graphicsLayer { alpha = if (a.enabled) 1f else .4f }
                .pressable(if (a.enabled) 1.08f else 1f, label = b.label) { if (a.enabled) onPick(b) else explain(context, host, a, onOpen) }
                .semantics { selected = b.id == now?.id }.panelTile(b.id == now?.id), Arrangement.Center, Alignment.CenterHorizontally) {
                val symbol = b.symbol
                // A copy, because the button on the lock screen is another colour.
                val icon = remember(b.icon) { b.icon?.run { constantState?.newDrawable()?.mutate() ?: this } }
                if (symbol != null) SymbolIcon(symbol, Modifier.size(34.dp), colors.ink)
                else Canvas(Modifier.size(34.dp)) {
                    if (icon == null) return@Canvas
                    icon.setTint(colors.ink.toArgb())
                    icon.setBounds(0, 0, size.width.toInt(), size.height.toInt())
                    drawIntoCanvas { icon.draw(it.nativeCanvas) }
                }
                BasicText(b.label, Modifier.padding(start = 6.dp, top = 6.dp, end = 6.dp).silent(),
                    textStyle(13f, 600, colors.ink).copy(textAlign = TextAlign.Center), maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

/** Why it cannot be used, in SystemUI's words, and the way to change that if there is one. */
private fun explain(context: Context, host: EditorHost, a: Affordance, onOpen: (Intent) -> Unit) {
    val dialog = AlertDialog.Builder(host.dialogContext ?: context, host.dialogTheme).setTitle(a.title ?: a.button.label).setMessage(a.explanation)
    if (a.action != null && a.actionText != null) {
        dialog.setNegativeButton(android.R.string.cancel, null)
        dialog.setPositiveButton(a.actionText) { _, _ -> onOpen(a.action) }
    } else dialog.setPositiveButton(android.R.string.ok, null)
    host.show(dialog.create())
}
