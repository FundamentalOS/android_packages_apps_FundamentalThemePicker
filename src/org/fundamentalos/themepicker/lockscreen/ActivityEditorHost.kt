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

package org.fundamentalos.themepicker.lockscreen

import android.content.ActivityNotFoundException
import android.content.Intent
import android.provider.Settings
import android.text.format.DateFormat
import android.util.Log
import android.view.WindowInsets
import androidx.activity.ComponentActivity
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.repeatOnLifecycle
import java.time.LocalDateTime
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.fundamentalos.lockscreen.LockscreenContract
import org.fundamentalos.lockscreen.clock.ClockState
import org.fundamentalos.lockscreen.clock.ClockStore
import org.fundamentalos.lockscreen.config.LockscreenConfig
import org.fundamentalos.lockscreen.config.Widget
import org.fundamentalos.lockscreen.editor.EditorHost
import org.fundamentalos.lockscreen.editor.WidgetShelf
import org.fundamentalos.lockscreen.part.LockState

/** The editor in an app: nothing of the lock screen is there, so all of it is asked for. */
internal class ActivityEditorHost(private val activity: ComponentActivity) : EditorHost {
    private val wallpapers = WallpaperSource(activity)
    private var system by mutableStateOf<SystemUi?>(null)
    private var time by mutableStateOf(LocalDateTime.now())
    private val minute by derivedStateOf { time.withSecond(0).withNano(0) }
    private var is24Hour by mutableStateOf(DateFormat.is24HourFormat(activity))
    private val clock24 = ClockState({ time }, { minute }, true)
    private val clock12 = ClockState({ time }, { minute }, false)

    override val saved =
        LockscreenConfig.fromJson(Settings.Secure.getString(activity.contentResolver, LockscreenContract.SETTING_CONFIG),
            activity.resources)
    override val isReady get() = wallpapers.wallpapers != null && system != null
    override val isOverWallpaper get() = false
    override val lockWallpaper get() = wallpapers.wallpapers?.lock
    override val homeWallpaper get() = wallpapers.wallpapers?.home
    /** SystemUI has it as lockscreen_behind_scrim_alpha. */
    override val dim get() = .2f
    override val clocks = ClockStore(activity.applicationContext)
    override val clock get() = if (is24Hour) clock24 else clock12
    override val lock get() = LockState.Locked
    override val corners get() = system?.corners
    override val widgets = WidgetShelf()
    override var charging by mutableStateOf<String?>(null)
        private set
    override val statusBar: Dp
        get() {
            val insets = activity.windowManager.currentWindowMetrics.windowInsets
            return (insets.getInsetsIgnoringVisibility(WindowInsets.Type.statusBars()).top / activity.resources.displayMetrics.density).dp
        }
    override val sensor get() = system?.sensor
    override val isSensorShown get() = true

    /** From every start of the activity to the next stop. */
    override suspend fun run(onLockscreen: Flow<List<Widget>>) = activity.repeatOnLifecycle(Lifecycle.State.STARTED) {
        launch { wallpapers.run(activity.window.decorView) }
        launch { system = withContext(Dispatchers.IO) { readSystemUi(activity) } }
        launch { WidgetConnection(activity.applicationContext, widgets).run(onLockscreen) }
        launch { clocks.refresh() }
        launch { chargingFlow(activity).collect { charging = it } }
        is24Hour = DateFormat.is24HourFormat(activity)
        while (true) {
            time = LocalDateTime.now()
            delay(1000L - System.currentTimeMillis() % 1000)
        }
    }

    /** SystemUI observes all of this. */
    override suspend fun save(config: LockscreenConfig, start: String?, end: String?) = withContext(Dispatchers.IO + NonCancellable) {
        try {
            Settings.Secure.putString(activity.contentResolver, LockscreenContract.SETTING_CONFIG, config.toJson()) &&
                (start == null || writeAffordance(activity, SLOT_START, start)) && (end == null || writeAffordance(activity, SLOT_END, end))
        } catch (e: RuntimeException) { // no permission, or whatever SystemUI throws
            Log.e(TAG, "not saved", e)
            false
        }
    }

    override fun onClosed() = activity.finish()

    override fun chooseWallpaper(): Boolean {
        val intent = Intent(Intent.ACTION_SET_WALLPAPER)
        // The system's own; any other only if that is missing.
        return start(Intent(intent).setPackage("com.android.wallpaper")) || start(intent)
    }

    override fun open(intent: Intent) {
        start(intent)
    }

    private fun start(intent: Intent) = try {
        activity.startActivity(intent)
        true
    } catch (e: ActivityNotFoundException) {
        Log.w(TAG, "nothing for ${intent.action}", e)
        false
    } catch (e: SecurityException) {
        Log.w(TAG, "not allowed: ${intent.action}", e)
        false
    }
}
