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
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/**
 * Started by a long press on the lock screen and from the settings, but any app may do it. So it takes nothing from
 * the intent, sets no result, and shows and changes nothing before the phone is unlocked.
 */
class EditorActivity : ComponentActivity() {
    private var unlocked by mutableStateOf(false)
    private var asked = false
    /** Grows with every start from outside: each begins with what is saved, not with what was left half done. */
    private var session by mutableIntStateOf(0)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        session = savedInstanceState?.getInt(SESSION) ?: 0
        window.setDecorFitsSystemWindows(false)
        window.insetsController?.hide(WindowInsets.Type.navigationBars())
        window.insetsController?.setSystemBarsAppearance(0, WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS)
        // It looks like the lock screen when it opens and when it closes, so nothing should slide.
        overrideActivityTransition(OVERRIDE_TRANSITION_OPEN, android.R.anim.fade_in, android.R.anim.fade_out)
        overrideActivityTransition(OVERRIDE_TRANSITION_CLOSE, android.R.anim.fade_in, android.R.anim.fade_out)
        setContent {
            if (unlocked) key(session) {
                EditorScreen(this, onCovered = { window.clearFlags(WindowManager.LayoutParams.FLAG_SHOW_WALLPAPER) })
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        asked = false
        session++
        window.addFlags(WindowManager.LayoutParams.FLAG_SHOW_WALLPAPER) // as in the theme
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putInt(SESSION, session)
    }

    override fun onResume() {
        super.onResume()
        val keyguard = getSystemService(KeyguardManager::class.java)
        if (!keyguard.isKeyguardLocked) {
            unlocked = true
            return
        }
        // SystemUI unlocks first; this is for others. The system never shows this activity over the lock screen, so
        // if it does not ask right now, the editor just appears after the next unlock.
        if (asked) return
        asked = true
        keyguard.requestDismissKeyguard(this, object : KeyguardManager.KeyguardDismissCallback() {
            override fun onDismissSucceeded() {
                unlocked = true
            }

            override fun onDismissCancelled() = finish()

            // Usually because the display is off. It would be an empty window until somebody goes back.
            override fun onDismissError() = finish()
        })
    }

    private companion object {
        const val SESSION = "session"
    }
}
