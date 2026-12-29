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

import android.app.WallpaperManager
import android.app.WallpaperManager.FLAG_LOCK
import android.app.WallpaperManager.FLAG_SYSTEM
import android.os.Handler
import android.os.Looper
import android.view.View
import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.withContext
import org.fundamentalos.lockscreen.editor.Wallpaper
import org.fundamentalos.lockscreen.editor.readWallpaper

/** [home] is null if both screens share one. [lock] is null if it could not be read. */
internal class Wallpapers(val lock: Wallpaper?, val home: Wallpaper?)

/** The wallpapers as still pictures. Of a live one it is a single frame, taken from the wallpaper itself. */
internal class WallpaperSource(private val activity: ComponentActivity) {
    private val manager = activity.getSystemService(WallpaperManager::class.java)
    private var ids: Pair<Int, Int>? = null

    /** Null until the first attempt is over. */
    var wallpapers by mutableStateOf<Wallpapers?>(null)
        private set

    /** Reads them, and again when they change, until it is cancelled. [view] has to be attached to a window. */
    suspend fun run(view: View) {
        changes().collect { changed ->
            val now = manager.getWallpaperId(FLAG_SYSTEM) to manager.getWallpaperId(FLAG_LOCK)
            fun isLive(which: Int) = manager.getWallpaperInfo(which) != null
            // A live one may have been set up differently while the user was away. After that its colours may change
            // all the time, while those of a picture only change with the picture.
            val again = if (changed == 0) isLive(FLAG_SYSTEM) || isLive(FLAG_LOCK)
                else listOf(FLAG_SYSTEM, FLAG_LOCK).any { changed and it != 0 && !isLive(it) }
            if (now == ids && wallpapers != null && !again) return@collect
            val shared = now.second < 0
            val lock = load(view, if (shared) FLAG_SYSTEM else FLAG_LOCK, shared)
            val home = if (shared) null else load(view, FLAG_SYSTEM, false)
            // Better the old one than none.
            wallpapers = Wallpapers(lock ?: wallpapers?.lock, home)
            ids = now
        }
    }

    /** The FLAG_* of the screens that have changed; 0 once at the start. */
    private fun changes(): Flow<Int> = callbackFlow {
        trySend(0)
        // The ids change before the new picture can be read, the colours after that.
        val listener = WallpaperManager.OnColorsChangedListener { _, which -> trySend(which) }
        manager.addOnColorsChangedListener(listener, Handler(Looper.getMainLooper()))
        awaitClose { manager.removeOnColorsChangedListener(listener) }
    }

    private suspend fun load(view: View, which: Int, shared: Boolean): Wallpaper? {
        val size = activity.windowManager.maximumWindowMetrics.bounds
        val frame = manager.getWallpaperInfo(which)
            ?.let { captureLiveWallpaper(view, it, if (shared) FLAG_SYSTEM or FLAG_LOCK else which, size.width(), size.height()) }
        return withContext(Dispatchers.Default) { readWallpaper(activity, which, size.width(), size.height(), frame) }
    }
}
