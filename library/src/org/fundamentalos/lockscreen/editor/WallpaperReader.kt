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

import android.app.WallpaperColors
import android.app.WallpaperManager
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.util.Log
import android.view.View
import kotlin.math.roundToInt
import org.fundamentalos.ui.material.StillBackdrop

/**
 * The wallpaper of one screen as a still picture, for the user of [context] and a display of [width] x [height]. [which]
 * is one of WallpaperManager's FLAG_*. A live one only has [frame], or else its thumbnail. Null if it cannot be read.
 * Slow: not for the main thread.
 */
fun readWallpaper(context: Context, which: Int, width: Int, height: Int, frame: Bitmap? = null): Wallpaper? {
    val manager = context.getSystemService(WallpaperManager::class.java)
    val picture = try {
        val info = manager.getWallpaperInfo(which)
        if (info != null) frame ?: info.loadThumbnail(context.packageManager)?.toBitmap()
        else {
            manager.forgetLoadedWallpaper() // or the one from before may come back
            val rtl = context.resources.configuration.layoutDirection == View.LAYOUT_DIRECTION_RTL
            manager.getDrawable(which)?.toBitmap()?.let { visible(it, width, height, rtl) }
        }
    } catch (e: SecurityException) {
        Log.w("LockscreenEditor", "wallpaper", e)
        null
    } ?: return null
    val dark = picture.darkened(systemDim(context, manager, which))
    val backdrop = StillBackdrop.create(dark, width, height, context.resources.displayMetrics.density)
    return Wallpaper(backdrop.wallpaper, backdrop)
}

/** The system makes every wallpaper that is neither dark nor bright a little darker, but not those of our own engine. */
private fun systemDim(context: Context, manager: WallpaperManager, which: Int): Float {
    val hints = manager.getWallpaperColors(which)?.colorHints ?: return 0f
    if (hints and (WallpaperColors.HINT_SUPPORTS_DARK_TEXT or WallpaperColors.HINT_SUPPORTS_DARK_THEME) != 0) return 0f
    val id = context.resources.getIdentifier("config_wallpaperDimAmount", "dimen", "android")
    return if (id == 0) 0f else context.resources.getFloat(id)
}

/**
 * A picture may be wider than the display, so that it can move with the pages of the home screen. WindowManager
 * shows the side where reading starts until the home screen says otherwise.
 */
private fun visible(b: Bitmap, width: Int, height: Int, rtl: Boolean): Bitmap {
    val w = (b.height * width / height.toFloat()).roundToInt().coerceAtLeast(1)
    return if (w >= b.width) b else Bitmap.createBitmap(b, if (rtl) b.width - w else 0, 0, w, b.height)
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
