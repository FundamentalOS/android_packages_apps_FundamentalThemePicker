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

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.IBinder
import android.os.RemoteException
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.fundamentalos.lockscreen.LockscreenContract
import org.fundamentalos.lockscreen.widget.ILockscreenWidgetCallback
import org.fundamentalos.lockscreen.widget.ILockscreenWidgetProvider
import org.fundamentalos.lockscreen.widget.WidgetContent
import org.fundamentalos.lockscreen.widget.WidgetInfo

/** The widgets that come from outside. Nothing is missing without them but those widgets. */
internal class WidgetProvider(private val context: Context) {
    /** Everything the user can choose from. */
    var widgets by mutableStateOf<List<WidgetInfo>>(emptyList())
        private set

    /** By id. Kept while not connected. */
    val contents = mutableStateMapOf<String, WidgetContent>()

    /** Stays connected until it is cancelled. */
    suspend fun run() {
        val calls = Channel<Event>(Channel.UNLIMITED) // none may be lost: after an update it has to be bound again
        val callback = object : ILockscreenWidgetCallback.Stub() {
            override fun onContent(id: String, content: WidgetContent?) {
                if (content == null) contents.remove(id) else contents[id] = content
            }

            override fun onWidgetsChanged() {
                calls.trySend(Event.Ask)
            }
        }
        var provider: ILockscreenWidgetProvider? = null
        var registered = true
        val connection = object : ServiceConnection {
            override fun onServiceConnected(name: ComponentName, binder: IBinder) {
                provider = ILockscreenWidgetProvider.Stub.asInterface(binder)
                calls.trySend(Event.Ask)
            }

            // The system starts it again and connects.
            override fun onServiceDisconnected(name: ComponentName) {
                provider = null
            }

            // After an update of the provider it does not.
            override fun onBindingDied(name: ComponentName) {
                calls.trySend(Event.Bind)
            }
        }
        try {
            if (!bind(connection)) return
            for (event in calls) {
                if (event == Event.Bind) {
                    context.unbindService(connection)
                    registered = false
                    delay(RETRY_MILLIS)
                    registered = true
                    if (!bind(connection)) return
                } else provider?.let { ask(it, callback) }
            }
        } finally {
            provider?.let { observe(it, callback, emptyList()) }
            if (registered) context.unbindService(connection)
        }
    }

    private enum class Event { Bind, Ask }

    /** False: there is no provider. Even then the connection has to be unbound. */
    private fun bind(connection: ServiceConnection) = try {
        context.bindService(Intent(LockscreenContract.ACTION_WIDGET_PROVIDER).setPackage(LockscreenContract.WIDGET_PROVIDER_PACKAGE),
            connection, Context.BIND_AUTO_CREATE)
    } catch (e: SecurityException) {
        Log.w(TAG, "widgets", e)
        false
    }

    private suspend fun ask(provider: ILockscreenWidgetProvider, callback: ILockscreenWidgetCallback) {
        val all = withContext(Dispatchers.IO) {
            try {
                provider.widgets.orEmpty().filter { it.id.isNotEmpty() }.distinctBy { it.id }
            } catch (e: RemoteException) {
                Log.w(TAG, "widgets", e)
                null
            } catch (e: RuntimeException) { // thrown by the provider
                Log.w(TAG, "widgets", e)
                null
            }
        } ?: return
        widgets = all
        // All of them, because the panel shows what each looks like.
        observe(provider, callback, all.map { it.id })
    }

    private fun observe(provider: ILockscreenWidgetProvider, callback: ILockscreenWidgetCallback, ids: List<String>) {
        try {
            provider.setObserved(callback, ids.toTypedArray())
        } catch (e: RemoteException) {
            Log.w(TAG, "widgets", e)
        }
    }

    private companion object {
        const val RETRY_MILLIS = 1000L
    }
}
