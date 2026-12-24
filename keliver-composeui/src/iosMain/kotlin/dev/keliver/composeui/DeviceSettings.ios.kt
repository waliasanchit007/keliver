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

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import platform.Foundation.NSCurrentLocaleDidChangeNotification
import platform.Foundation.NSDateFormatter
import platform.Foundation.NSLocale
import platform.Foundation.NSNotificationCenter
import platform.Foundation.NSOperationQueue
import platform.Foundation.currentLocale

/** iOS's "24-Hour Time" setting is part of the current locale, whose change is notified. */
@Composable
internal actual fun is24HourClock(): Boolean? {
  var is24Hour by remember { mutableStateOf(readIs24Hour()) }
  DisposableEffect(Unit) {
    val center = NSNotificationCenter.defaultCenter
    val observer = center.addObserverForName(NSCurrentLocaleDidChangeNotification, null, NSOperationQueue.mainQueue) {
      is24Hour = readIs24Hour()
    }
    onDispose { center.removeObserver(observer) }
  }
  return is24Hour
}

/** The template "j" is the locale's own hour format: an "a" in it is the AM/PM mark. */
private fun readIs24Hour(): Boolean? =
  NSDateFormatter.dateFormatFromTemplate("j", 0uL, NSLocale.currentLocale)?.let { !it.contains("a") }
