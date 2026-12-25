/*
 * Copyright (C) 2026 Keliver contributors.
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
package dev.keliver.composeui

import android.database.ContentObserver
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.text.format.DateFormat
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext

/**
 * `DateFormat.is24HourFormat`, as Compose's own time picker reads it. The setting is not in Android's `Configuration`, so
 * nothing recomposes when the user changes it: this watches the setting, as the platform's `TextClock` does. A user who never chose
 * has the language's own clock, so it is read again with every new configuration too.
 */
@Composable
internal actual fun is24HourClock(): Boolean? {
  val context = LocalContext.current
  var changes by remember { mutableIntStateOf(0) }
  DisposableEffect(context) {
    val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
      override fun onChange(selfChange: Boolean) {
        changes++
      }
    }
    context.contentResolver.registerContentObserver(Settings.System.getUriFor(Settings.System.TIME_12_24), false, observer)
    onDispose { context.contentResolver.unregisterContentObserver(observer) }
  }
  return remember(context, LocalConfiguration.current, changes) { DateFormat.is24HourFormat(context) }
}
