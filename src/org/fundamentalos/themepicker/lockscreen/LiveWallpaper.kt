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
import android.app.WallpaperInfo
import android.app.wallpaper.WallpaperDescription
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Rect
import android.graphics.RectF
import android.os.IBinder
import android.os.RemoteException
import android.service.wallpaper.IWallpaperConnection
import android.service.wallpaper.IWallpaperEngine
import android.service.wallpaper.IWallpaperService
import android.service.wallpaper.WallpaperService
import android.util.Log
import android.view.SurfaceControl
import android.view.View
import android.view.WindowManager
import android.window.ScreenCaptureInternal
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/**
 * One frame of a live wallpaper as it looks now. An engine of our own draws it into a window behind the one of [view],
 * as in the system's wallpaper picker, and is gone again after that. Null if anything about it fails.
 */
internal suspend fun captureLiveWallpaper(view: View, info: WallpaperInfo, which: Int, width: Int, height: Int): Bitmap? {
    val context = view.context.applicationContext
    val token = view.windowToken ?: return null
    val display = view.display?.displayId ?: return null
    val connection = EngineConnection()
    var service: IWallpaperService? = null
    try {
        val intent = Intent(WallpaperService.SERVICE_INTERFACE).setComponent(info.component)
        if (!context.bindService(intent, connection, Context.BIND_AUTO_CREATE or Context.BIND_IMPORTANT)) return null
        return withTimeoutOrNull(LIMIT_MILLIS) {
            val bound = IWallpaperService.Stub.asInterface(connection.binder.await())
            service = bound
            bound.attach(connection, token, WindowManager.LayoutParams.TYPE_APPLICATION_MEDIA, true, width, height, Rect(),
                display, which, null, WallpaperDescription.Builder().build())
            val engine = connection.engine.await()
            engine.setVisibility(true)
            connection.shown.await()
            withContext(Dispatchers.IO) { capture(engine, Rect(0, 0, width, height)) }
        }
    } catch (e: RemoteException) {
        Log.w(TAG, "live wallpaper", e)
    } catch (e: SecurityException) {
        Log.w(TAG, "live wallpaper", e)
    } catch (e: LinkageError) { // an app that is not part of the system may not use these classes
        Log.w(TAG, "live wallpaper", e)
    } finally {
        try {
            service?.detach(token) // this also ends the engine
        } catch (_: RemoteException) {
        }
        context.unbindService(connection)
    }
    return null
}

/** What the engine has drawn. One that draws on a thread of its own may say that it is shown before that is true. */
private suspend fun capture(engine: IWallpaperEngine, bounds: Rect): Bitmap? {
    val surface = engine.mirrorSurfaceControl() ?: return null
    try {
        // It has no parent, so this does not put it on the display.
        SurfaceControl.Transaction().use { it.setVisibility(surface, true).apply() }
        var frame: Bitmap? = null
        repeat(ATTEMPTS) {
            delay(ATTEMPT_MILLIS)
            // Only the GPU can read the captured one.
            frame = ScreenCaptureInternal.captureLayers(surface, bounds, 1f)
                ?.use { it.asBitmap()?.copy(Bitmap.Config.ARGB_8888, false) } ?: return null
            if (frame?.isBlank() == false) return frame
        }
        return frame
    } finally {
        surface.release()
    }
}

private fun Bitmap.isBlank(): Boolean {
    val pixels = IntArray(16 * 16)
    Bitmap.createScaledBitmap(this, 16, 16, true).getPixels(pixels, 0, 16, 0, 0, 16, 16)
    return pixels.all { Color.alpha(it) == 0 || it and 0xffffff == 0 }
}

private class EngineConnection : IWallpaperConnection.Stub(), ServiceConnection {
    val binder = CompletableDeferred<IBinder>()
    val engine = CompletableDeferred<IWallpaperEngine>()
    val shown = CompletableDeferred<Unit>()

    override fun onServiceConnected(name: ComponentName, service: IBinder) {
        binder.complete(service)
    }

    override fun onServiceDisconnected(name: ComponentName) {}

    override fun attachEngine(engine: IWallpaperEngine, displayId: Int) {
        this.engine.complete(engine)
    }

    override fun engineShown(engine: IWallpaperEngine) {
        shown.complete(Unit)
    }

    override fun onWallpaperColorsChanged(colors: WallpaperColors?, displayId: Int, persistedColors: WallpaperColors?) {}

    override fun onLocalWallpaperColorsChanged(area: RectF?, colors: WallpaperColors?, displayId: Int) {}
}

private const val LIMIT_MILLIS = 3000L
private const val ATTEMPTS = 10
private const val ATTEMPT_MILLIS = 100L
