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

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import org.fundamentalos.lockscreen.config.Widget
import org.fundamentalos.lockscreen.widget.WidgetInfo
import org.fundamentalos.widget.WidgetContent
import org.fundamentalos.widget.at

/** The widgets of all apps to choose from, and what they show. The host fills it, on any thread. */
@Stable
class WidgetShelf {
    /** Null: not known yet. */
    var all by mutableStateOf<List<WidgetInfo>?>(null)

    /** By id. Kept while there is no connection. */
    private val contents = mutableStateMapOf<String, List<WidgetContent>>()

    fun put(id: String, timeline: List<WidgetContent>) {
        contents[id] = timeline
    }

    /** What the widget shows at [time]. One that has not been asked shows what its app has declared for that. */
    fun content(id: String, time: Long): WidgetContent? {
        contents[id]?.let { return it.at(time) }
        val info = all?.find { it.id == id } ?: return null
        return info.preview?.let {
            WidgetContent().apply {
                layout = it
                description = info.name
            }
        }
    }

    /**
     * Those to ask. The panel shows what each of our own looks like now, but other apps only run once the user has added
     * them.
     */
    fun wanted(onLockscreen: List<Widget>): List<String> {
        val own = all.orEmpty().filter(WidgetInfo::isTrusted).map(WidgetInfo::id)
        return (own + onLockscreen.filterIsInstance<Widget.Provided>().map { it.id }).distinct()
    }
}
