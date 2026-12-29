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

import android.app.KeyguardManager
import android.content.Intent
import android.os.Bundle
import android.os.Message
import android.os.Messenger
import android.os.PowerManager
import android.os.RemoteException
import android.util.Log
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.view.WindowManager
import android.view.WindowManagerGlobal
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.fundamentalos.lockscreen.LockscreenContract

/**
 * Started by a long press on the lock screen and from the settings, but any app may do it. So it takes nothing from
 * the intent but whom to tell that it is there, sets no result, and shows and changes nothing before the phone is
 * unlocked.
 *
 * On a phone that is unlocked but still shows the lock screen it lies on top of that, and the lock screen is there
 * again when it closes.
 */
class EditorActivity : ComponentActivity() {
    private val keyguard by lazy { getSystemService(KeyguardManager::class.java) }
    private var unlocked by mutableStateOf(false)
    private var asked = false
    /** Grows with every start from outside: each begins with what is saved, not with what was left half done. */
    private var session by mutableIntStateOf(0)
    private var uncover: Job? = null

    /** The lock screen is right behind it. */
    var isOverLockscreen by mutableStateOf(false)
        private set

    /** It came from the lock screen, which had to go for the wallpaper picker. */
    private var returnsToLockscreen = false
    private var isPicking = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        session = savedInstanceState?.getInt(SESSION) ?: 0
        returnsToLockscreen = savedInstanceState?.getBoolean(RETURNS) ?: false
        window.setDecorFitsSystemWindows(false)
        window.insetsController?.hide(WindowInsets.Type.navigationBars())
        window.insetsController?.setSystemBarsAppearance(0, WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS)
        // It looks like the lock screen when it opens and when it closes, so nothing should slide.
        overrideActivityTransition(OVERRIDE_TRANSITION_OPEN, android.R.anim.fade_in, android.R.anim.fade_out)
        overrideActivityTransition(OVERRIDE_TRANSITION_CLOSE, android.R.anim.fade_in, android.R.anim.fade_out)
        // The manifest allows it over the lock screen, or it could not open there. That ends here on a locked phone.
        isOverLockscreen = savedInstanceState == null && keyguard.isKeyguardLocked && !keyguard.isDeviceLocked
        setShowWhenLocked(isOverLockscreen)
        setContent {
            if (unlocked) key(session) { EditorScreen(this, ::onCovered, ::onLeaving, ::close) }
        }
        // The phone may be locked while the display stays on, for example by another device.
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.RESUMED) {
                while (true) {
                    if (isOverLockscreen && keyguard.isDeviceLocked) giveUpLockscreen()
                    delay(LOCK_CHECK)
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        asked = false
        session++
        returnsToLockscreen = false
        showWallpaper()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putInt(SESSION, session)
        outState.putBoolean(RETURNS, returnsToLockscreen)
    }

    override fun onResume() {
        super.onResume()
        isPicking = false
        if (!keyguard.isKeyguardLocked || isOverLockscreen && !keyguard.isDeviceLocked) {
            unlocked = true
            return
        }
        // If the system does not ask right now, the editor just appears after the next unlock.
        if (asked) return
        asked = true
        dismissKeyguard({ unlocked = true }, ::finish)
    }

    override fun onPause() {
        super.onPause()
        // It must not be what is there when the display goes on again.
        if (isOverLockscreen && !getSystemService(PowerManager::class.java).isInteractive) giveUpLockscreen()
    }

    override fun onStop() {
        super.onStop()
        if (isOverLockscreen) giveUpLockscreen()
        // Whoever goes elsewhere and comes back does not expect the lock screen any more.
        if (!isPicking) returnsToLockscreen = false
    }

    private fun giveUpLockscreen() {
        unlocked = false
        setShowWhenLocked(false)
        finish()
    }

    /** The first picture is complete and hides everything behind the window. */
    private fun onCovered() {
        val view = window.decorView
        val messenger = intent.getParcelableExtra(LockscreenContract.EXTRA_COVERED, Messenger::class.java)
        intent.removeExtra(LockscreenContract.EXTRA_COVERED)
        if (messenger != null) {
            view.viewTreeObserver.registerFrameCommitCallback {
                try {
                    messenger.send(Message.obtain())
                } catch (_: RemoteException) {
                }
            }
            view.invalidate()
        }
        // Not before it has faded in.
        uncover = lifecycleScope.launch {
            delay(FADED_IN)
            window.clearFlags(WindowManager.LayoutParams.FLAG_SHOW_WALLPAPER)
        }
    }

    private fun showWallpaper() {
        uncover?.cancel()
        window.addFlags(WindowManager.LayoutParams.FLAG_SHOW_WALLPAPER) // as in the theme
    }

    /** From here on the wallpaper runs again, so that it is there when the window goes. */
    private fun onLeaving() = showWallpaper()

    private fun close() {
        if (!returnsToLockscreen) return finish()
        // A coroutine of the activity, because those of the window stop with it.
        lifecycleScope.launch {
            try {
                WindowManagerGlobal.getWindowManagerService()?.lockNow(null)
                var waited = 0L
                while (!keyguard.isKeyguardLocked && waited < LOCK_LIMIT) {
                    delay(LOCK_STEP)
                    waited += LOCK_STEP
                }
                delay(FADED_IN)
            } catch (e: RemoteException) {
                Log.w(TAG, "no lock screen", e)
            } catch (e: SecurityException) {
                Log.w(TAG, "no lock screen", e)
            } catch (e: LinkageError) { // not part of the system
                Log.w(TAG, "no lock screen", e)
            }
            finish()
        }
    }

    /** Runs [block], which opens another app, where that can be seen. */
    fun awayFromLockscreen(block: () -> Unit) {
        if (!isOverLockscreen) {
            isPicking = true
            return block()
        }
        dismissKeyguard({
            isOverLockscreen = false
            returnsToLockscreen = true
            isPicking = true
            setShowWhenLocked(false)
            block()
        }, {})
    }

    private fun dismissKeyguard(onGone: () -> Unit, onFailed: () -> Unit) =
        keyguard.requestDismissKeyguard(this, object : KeyguardManager.KeyguardDismissCallback() {
            override fun onDismissSucceeded() = onGone()

            override fun onDismissCancelled() = onFailed()

            // Usually because the display is off. It would be an empty window until somebody goes back.
            override fun onDismissError() = onFailed()
        })

    private companion object {
        const val SESSION = "session"
        const val RETURNS = "returns"
        const val FADED_IN = 500L
        const val LOCK_LIMIT = 1_000L
        const val LOCK_STEP = 30L
        const val LOCK_CHECK = 500L
    }
}
