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

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import org.fundamentalos.lockscreen.BatteryInfo
import org.fundamentalos.themepicker.R

internal fun batteryFlow(context: Context): Flow<BatteryInfo> = callbackFlow {
    val receiver = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) {
            trySend(batteryInfo(context, i))
        }
    }
    context.registerReceiver(receiver, IntentFilter(Intent.ACTION_BATTERY_CHANGED), Context.RECEIVER_NOT_EXPORTED)
    awaitClose { context.unregisterReceiver(receiver) }
}

/** Follows SettingsLib's BatteryStatus and SystemUI's KeyguardIndicationController, which word it on the lock screen. */
private fun batteryInfo(context: Context, i: Intent): BatteryInfo {
    val percent = i.getIntExtra(BatteryManager.EXTRA_LEVEL, 0) * 100 / i.getIntExtra(BatteryManager.EXTRA_SCALE, 100).coerceAtLeast(1)
    val plugged = i.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0)
    val status = i.getIntExtra(BatteryManager.EXTRA_STATUS, 0)
    val full = status == BatteryManager.BATTERY_STATUS_FULL || percent >= 100
    val charging = plugged != 0 && (full || status == BatteryManager.BATTERY_STATUS_CHARGING)
    val saved = i.getIntExtra("android.os.extra.CHARGING_STATUS", 1) == 4 // held back for the battery's sake
    val volts = i.getIntExtra("max_charging_voltage", 0).let { if (it > 0) it else 5_000_000 } / 1e6
    val watts = i.getIntExtra("max_charging_current", 0) / 1e6 * volts
    val text = when {
        plugged != 0 && saved -> R.string.fundamental_editor_charging_held
        !charging -> null
        full -> R.string.fundamental_editor_charged
        plugged == BatteryManager.BATTERY_PLUGGED_WIRELESS -> R.string.fundamental_editor_charging_wireless
        watts > 20 -> R.string.fundamental_editor_charging_fast
        watts > 0 && watts < 5 -> R.string.fundamental_editor_charging_slow
        else -> R.string.fundamental_editor_charging
    }
    return BatteryInfo(percent, charging, text?.let { context.getString(it, percent) })
}
