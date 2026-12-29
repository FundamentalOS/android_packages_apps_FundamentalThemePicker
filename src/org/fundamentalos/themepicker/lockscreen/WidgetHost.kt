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
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.withContext
import org.fundamentalos.lockscreen.LockscreenContract
import org.fundamentalos.lockscreen.config.Widget
import org.fundamentalos.lockscreen.widget.IWidgetHost
import org.fundamentalos.lockscreen.widget.WidgetInfo
import org.fundamentalos.widget.IWidgetCallback
import org.fundamentalos.widget.WidgetContent
import org.fundamentalos.widget.at

/** The widgets of all apps, as SystemUI hands them out. Nothing is missing without it but those widgets. */
internal class WidgetHost(private val context: Context) {
    /** Everything the user can choose from; null: not known yet. */
    var widgets by mutableStateOf<List<WidgetInfo>?>(null)
        private set

    /** By id. Kept while not connected. */
    private val contents = mutableStateMapOf<String, List<WidgetContent>>()

    /** What the widget shows at [time]. One that has not been asked shows what its app has declared for that. */
    fun content(id: String, time: Long): WidgetContent? {
        contents[id]?.let { return it.at(time) }
        val info = widgets?.find { it.id == id } ?: return null
        return info.preview?.let {
            WidgetContent().apply {
                layout = it
                description = info.name
            }
        }
    }

    /** Stays connected until it is cancelled. */
    suspend fun run(onLockscreen: Flow<List<Widget>>) {
        // Null: lost. The system starts SystemUI again, but it is as easy to bind anew.
        val states = Channel<IWidgetHost?>(Channel.CONFLATED)
        val connection = object : ServiceConnection {
            override fun onServiceConnected(name: ComponentName, binder: IBinder) {
                states.trySend(IWidgetHost.Stub.asInterface(binder))
            }

            override fun onServiceDisconnected(name: ComponentName) {
                states.trySend(null)
            }
        }
        val callback = object : IWidgetCallback.Stub() {
            override fun onContent(id: String, timeline: Array<WidgetContent>) {
                contents[id] = timeline.toList()
            }
        }
        val intent = Intent().setClassName(LockscreenContract.WIDGET_HOST_PACKAGE, LockscreenContract.WIDGET_HOST_SERVICE)
        var host: IWidgetHost? = null
        try {
            if (!context.bindService(intent, connection, Context.BIND_AUTO_CREATE)) return
            states.receiveAsFlow().collectLatest {
                host = it
                if (it == null) return@collectLatest
                val all = ask(it) ?: return@collectLatest
                widgets = all
                val own = all.filter(WidgetInfo::isTrusted).map(WidgetInfo::id)
                // The panel shows what each looks like now. But other apps only run once the user has added them.
                onLockscreen.map { row -> (own + row.filterIsInstance<Widget.Provided>().map { w -> w.id }).distinct() }
                    .distinctUntilChanged()
                    .collect { ids -> observe(it, callback, ids) }
            }
        } catch (e: SecurityException) {
            Log.w(TAG, "widgets", e)
        } finally {
            host?.let { observe(it, callback, emptyList()) }
            context.unbindService(connection)
        }
    }

    private suspend fun ask(host: IWidgetHost): List<WidgetInfo>? = withContext(Dispatchers.IO) {
        try {
            host.widgets
        } catch (e: RemoteException) {
            Log.w(TAG, "widgets", e)
            null
        }
    }

    private fun observe(host: IWidgetHost, callback: IWidgetCallback, ids: List<String>) {
        try {
            host.setObserved(callback, ids.toTypedArray())
        } catch (e: RemoteException) {
            Log.w(TAG, "widgets", e)
        }
    }
}
