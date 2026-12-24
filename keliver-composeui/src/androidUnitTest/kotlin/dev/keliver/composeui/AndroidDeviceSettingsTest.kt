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

import android.content.res.Configuration
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import assertk.assertThat
import assertk.assertions.containsExactly
import assertk.assertions.isEqualTo
import java.util.Locale
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLooper

/** What an Android host sends of the device's settings (docs/COMPOSE_GENERATOR_DESIGN.md §47). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [26], qualifiers = "hi-rIN")
class AndroidDeviceSettingsTest {
  @get:Rule
  val composeTestRule = createAndroidComposeRule<ComponentActivity>()

  @Test
  fun theLanguageAndTheTwentyFourHourSettingAndItsChange() {
    val resolver = composeTestRule.activity.contentResolver
    Settings.System.putString(resolver, Settings.System.TIME_12_24, "24")
    lateinit var settings: DeviceSettings
    composeTestRule.setContent { settings = deviceSettings() }
    composeTestRule.waitForIdle()
    assertThat(settings.languageTags).containsExactly("hi-IN")
    assertThat(settings.is24Hour).isEqualTo(true)

    // The user changes it: the setting is not in Android's Configuration, so nothing but the observer says so.
    Settings.System.putString(resolver, Settings.System.TIME_12_24, "12")
    ShadowLooper.idleMainLooper()
    composeTestRule.waitForIdle()
    assertThat(settings.is24Hour).isEqualTo(false)
  }

  /** A user who never chose a clock has the language's: an activity that handles the change itself keeps its context and its composition. */
  @Test
  fun aClockThatWasNeverChosenFollowsTheLanguage() {
    val activity = composeTestRule.activity
    Settings.System.putString(activity.contentResolver, Settings.System.TIME_12_24, null)
    lateinit var settings: DeviceSettings
    composeTestRule.setContent { settings = deviceSettings() }
    composeTestRule.waitForIdle()
    assertThat(settings.is24Hour).isEqualTo(false)

    composeTestRule.runOnUiThread {
      val german = Configuration(activity.resources.configuration).apply { setLocale(Locale.GERMANY) }
      @Suppress("DEPRECATION")
      activity.resources.updateConfiguration(german, activity.resources.displayMetrics)
      activity.window.decorView.dispatchConfigurationChanged(german)
    }
    composeTestRule.waitForIdle()
    assertThat(settings.languageTags).containsExactly("de-DE")
    assertThat(settings.is24Hour).isEqualTo(true)

    // The setting is still watched after the language changed.
    Settings.System.putString(activity.contentResolver, Settings.System.TIME_12_24, "12")
    ShadowLooper.idleMainLooper()
    composeTestRule.waitForIdle()
    assertThat(settings.is24Hour).isEqualTo(false)
  }
}
