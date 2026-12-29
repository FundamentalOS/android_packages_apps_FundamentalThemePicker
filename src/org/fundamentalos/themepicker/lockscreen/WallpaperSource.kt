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

import android.app.WallpaperColors
import android.app.WallpaperManager
import android.app.WallpaperManager.FLAG_LOCK
import android.app.WallpaperManager.FLAG_SYSTEM
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.View
import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.withContext
import org.fundamentalos.ui.material.StillBackdrop

/** [home] is null if both screens share one. [lock] is null if it could not be read. */
internal class Wallpapers(val lock: StillBackdrop?, val home: StillBackdrop?)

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

    private suspend fun load(view: View, which: Int, shared: Boolean): StillBackdrop? {
        val size = activity.windowManager.maximumWindowMetrics.bounds
        val rtl = view.layoutDirection == View.LAYOUT_DIRECTION_RTL
        val info = manager.getWallpaperInfo(which)
        val frame = if (info == null) null
            else captureLiveWallpaper(view, info, if (shared) FLAG_SYSTEM or FLAG_LOCK else which, size.width(), size.height())
        return withContext(Dispatchers.Default) {
            val picture = try {
                if (info != null) frame ?: info.loadThumbnail(activity.packageManager)?.toBitmap()
                else {
                    manager.forgetLoadedWallpaper() // or the one from before may come back
                    manager.getDrawable(which)?.toBitmap()?.let { visible(it, size.width(), size.height(), rtl) }
                }
            } catch (e: SecurityException) {
                Log.w(TAG, "wallpaper", e)
                null
            }
            picture?.let { StillBackdrop.create(it.darkened(systemDim(which)), size.width(), size.height(), activity.resources.displayMetrics.density) }
        }
    }

    /** The system makes every wallpaper that is neither dark nor bright a little darker, but not those of our own engine. */
    private fun systemDim(which: Int): Float {
        val hints = manager.getWallpaperColors(which)?.colorHints ?: return 0f
        if (hints and (WallpaperColors.HINT_SUPPORTS_DARK_TEXT or WallpaperColors.HINT_SUPPORTS_DARK_THEME) != 0) return 0f
        val id = activity.resources.getIdentifier("config_wallpaperDimAmount", "dimen", "android")
        return if (id == 0) 0f else activity.resources.getFloat(id)
    }

    /**
     * A picture may be wider than the display, so that it can move with the pages of the home screen. WindowManager
     * shows the side where reading starts until the home screen says otherwise.
     */
    private fun visible(b: Bitmap, width: Int, height: Int, rtl: Boolean): Bitmap {
        val w = (b.height * width / height.toFloat()).roundToInt().coerceAtLeast(1)
        return if (w >= b.width) b else Bitmap.createBitmap(b, if (rtl) b.width - w else 0, 0, w, b.height)
    }
}

private fun Bitmap.darkened(by: Float): Bitmap {
    if (by <= 0f) return this
    // The one of the system may be in the memory of the GPU, or in use elsewhere.
    val copy = copy(Bitmap.Config.ARGB_8888, true) ?: return this
    Canvas(copy).drawColor(Color.argb(by, 0f, 0f, 0f))
    return copy
}

private fun Drawable.toBitmap(): Bitmap? {
    (this as? BitmapDrawable)?.bitmap?.let { return it }
    if (intrinsicWidth <= 0 || intrinsicHeight <= 0) return null
    return Bitmap.createBitmap(intrinsicWidth, intrinsicHeight, Bitmap.Config.ARGB_8888).also {
        setBounds(0, 0, it.width, it.height)
        draw(Canvas(it))
    }
}
