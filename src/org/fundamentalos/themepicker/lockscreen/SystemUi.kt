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

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Resources
import android.database.Cursor
import android.graphics.RectF
import android.graphics.drawable.Drawable
import android.net.Uri
import android.util.Log
import androidx.compose.runtime.Immutable
import java.net.URISyntaxException
import org.fundamentalos.lockscreen.CornerButton
import org.fundamentalos.lockscreen.part.buttonGlyph

/** One of the system's quick affordances, which a corner button can be. */
@Immutable
internal class Affordance(
    val button: CornerButton,
    /** If not, the rest says why, and maybe what to do about it. */
    val enabled: Boolean,
    val title: String?,
    val explanation: String?,
    val actionText: String?,
    val action: Intent?,
)

/** What only SystemUI knows. */
@Immutable
internal class SystemUi(
    /** Empty if the corners cannot be changed at all, for example because of a device policy. */
    val affordances: List<Affordance>,
    /** The ids of those in the corners at the moment. */
    val start: String?,
    val end: String?,
    /** The fingerprint sensor in pixels of the display; null: there is none under it. */
    val sensor: RectF?,
)

// SystemUI's CustomizationProviderContract. Its client library would bring in half of SystemUI's shared code.
private const val SYSTEM_UI = "com.android.systemui"
private val PROVIDER: Uri = Uri.parse("content://com.android.systemui.customization")
private val AFFORDANCES = Uri.withAppendedPath(PROVIDER, "lockscreen_quickaffordance/affordances")
private val SLOTS = Uri.withAppendedPath(PROVIDER, "lockscreen_quickaffordance/slots")
private val SELECTIONS = Uri.withAppendedPath(PROVIDER, "lockscreen_quickaffordance/selections")
private val RUNTIME_VALUES = Uri.withAppendedPath(PROVIDER, "runtime_values")
internal const val SLOT_START = "bottom_start"
internal const val SLOT_END = "bottom_end"

/** Waits for SystemUI: not for the main thread. */
internal fun readSystemUi(context: Context): SystemUi {
    val slots = context.rows(SLOTS) { text("id") }
    val selected = context.rows(SELECTIONS) { text("slot_id") to text("affordance_id") }.toMap()
    val affordances = if (SLOT_START !in slots || SLOT_END !in slots) emptyList() else context.rows(AFFORDANCES) {
        val id = text("id") ?: return@rows null
        val glyph = buttonGlyph(id)
        val icon = if (glyph != null) null else context.icon(text("icon_package_name"), int("icon"))
        Affordance(CornerButton(id, text("name") ?: id, glyph, icon), int("is_enabled") == 1, text("enablement_title"),
            text("enablement_explanation"), text("enablement_action_text"), text("enablement_action_intent")?.let(::intent))
    }.filterNotNull()
    val sensor = context.rows(RUNTIME_VALUES) { text("name") to text("value") }.toMap()["udfps_location"]?.let(::sensor)
    return SystemUi(affordances, selected[SLOT_START], selected[SLOT_END], sensor)
}

/** An empty [id] clears the slot. */
internal fun writeAffordance(context: Context, slot: String, id: String): Boolean {
    val resolver = context.contentResolver
    if (id.isNotEmpty())
        return resolver.insert(SELECTIONS, ContentValues().apply { put("slot_id", slot); put("affordance_id", id) }) != null
    resolver.delete(SELECTIONS, null, arrayOf(slot)) // 0 if it was empty already
    return true
}

private fun <T> Context.rows(uri: Uri, read: Cursor.() -> T): List<T> = try {
    contentResolver.query(uri, null, null, null, null)?.use { c -> buildList { while (c.moveToNext()) add(c.read()) } }.orEmpty()
} catch (e: RuntimeException) { // no permission, or whatever SystemUI throws
    Log.w(TAG, "$uri", e)
    emptyList()
}

private fun Cursor.text(column: String) = getColumnIndex(column).takeIf { it >= 0 }?.let(::getString)
private fun Cursor.int(column: String) = getColumnIndex(column).takeIf { it >= 0 }?.let(::getInt) ?: 0

private fun intent(uri: String): Intent? = try {
    Intent.parseUri(uri, Intent.URI_INTENT_SCHEME)
} catch (e: URISyntaxException) {
    Log.w(TAG, uri, e)
    null
}

private fun Context.icon(owner: String?, id: Int): Drawable? = try {
    packageManager.getResourcesForApplication(owner ?: SYSTEM_UI).getDrawable(id, null)
} catch (_: PackageManager.NameNotFoundException) {
    null
} catch (_: Resources.NotFoundException) {
    null
}

/** Written by SensorLocation.encode(): centre, radius, and what to multiply them with at the current resolution. */
private fun sensor(encoded: String): RectF? {
    val v = encoded.split(",").map { it.toFloatOrNull() ?: return null }
    if (v.size != 4) return null
    val (x, y, radius) = v.map { it * v[3] }
    return RectF(x - radius, y - radius, x + radius, y + radius)
}
