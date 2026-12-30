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

import android.app.Dialog
import android.content.Context
import android.content.Intent
import android.graphics.RectF
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.Stable
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.unit.Dp
import kotlinx.coroutines.flow.Flow
import org.fundamentalos.lockscreen.CornerButton
import org.fundamentalos.lockscreen.clock.ClockState
import org.fundamentalos.lockscreen.clock.ClockStore
import org.fundamentalos.lockscreen.config.LockscreenConfig
import org.fundamentalos.lockscreen.config.Widget
import org.fundamentalos.lockscreen.part.LockState
import org.fundamentalos.ui.material.Backdrop

/** A screen without what is on it. */
@Immutable
class Wallpaper(
    /** As large as the display; null: it could not be read, and what is blurred has to do. */
    val picture: ImageBitmap?,
    /** The same for the material. */
    val backdrop: Backdrop?,
)

/** One of the system's quick affordances, which a corner button can be. */
@Immutable
class Affordance(
    val button: CornerButton,
    /** If not, the rest says why, and maybe what to do about it. */
    val enabled: Boolean,
    val title: String?,
    val explanation: String?,
    val actionText: String?,
    val action: Intent?,
)

@Immutable
class Corners(
    /** Empty if the corners cannot be changed at all, for example because of a device policy. */
    val affordances: List<Affordance>,
    /** The ids of those in the corners at the moment. */
    val start: String?,
    val end: String?,
)

/**
 * Who shows the editor: the lock screen itself, or an app on the unlocked phone. It supplies what is on the lock screen
 * and saves what the user has made of it. The properties are snapshot state.
 */
@Stable
interface EditorHost {
    /** What the editor starts with. */
    val saved: LockscreenConfig
    /** All that the first picture needs is there. Until then the editor shows nothing. */
    val isReady: Boolean

    /**
     * Whether the real wallpaper is behind the editor. Then the pictures are only there while the screens are cards,
     * and [onFullSize] says when they are not needed any more.
     */
    val isOverWallpaper: Boolean
    val lockWallpaper: Wallpaper?
    /** Null: the same. */
    val homeWallpaper: Wallpaper?
    /** How much black the lock screen lays over its wallpaper, so that everything can be read. 0: none. */
    val dim: Float

    val clocks: ClockStore
    val clock: ClockState
    val lock: LockState
    val corners: Corners?
    val widgets: WidgetShelf
    /** The line between the corner buttons while nothing is edited. */
    val charging: String?
    /** Height of the system's status bar. */
    val statusBar: Dp
    /** The fingerprint sensor in pixels of the display; null: there is none under it. */
    val sensor: RectF?
    /** Whether there is a ring around it. */
    val isSensorShown: Boolean

    /** Keeps all of this up to date while the editor is open. [onLockscreen] are the widgets as edited. */
    suspend fun run(onLockscreen: Flow<List<Widget>>)

    /**
     * [start] and [end] are ids of quick affordances, or empty for none; null leaves that corner as it is. True once the
     * lock screen looks like that.
     */
    suspend fun save(config: LockscreenConfig, start: String?, end: String?): Boolean

    /** The lock screen fills the display again, to be edited or for good. Its wallpaper is about to show through. */
    fun onFullSize(isLeaving: Boolean) {}
    /** It looks like the lock screen again and may go. */
    fun onClosed()

    /** False: there is nothing to choose one with. */
    fun chooseWallpaper(): Boolean
    fun open(intent: Intent)
    /** For dialogs; null: that of the editor. */
    val dialogContext: Context? get() = null
    /** 0: that of the context. */
    val dialogTheme: Int get() = 0
    fun show(dialog: Dialog) = dialog.show()
}
