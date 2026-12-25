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
package dev.keliver.compose.core.composeui

import androidx.activity.ComponentActivity
import androidx.activity.ComponentDialog
import androidx.compose.material3.Text
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.window.Dialog
import dev.keliver.composeui.CoveredBack
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowDialog

/** Back in a generated window on Android, where a dialog has a back dispatcher of its own: the guest's handler inside it comes first. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [26])
class WindowBackAndroidTest {
  @get:Rule
  val rule = createAndroidComposeRule<ComponentActivity>()

  @Test fun theGuestsHandlerInADialogTakesTheDialogsBack() {
    val log = mutableListOf<String>()
    rule.setContent {
      CoveredBack(covered = false) {
        GeneratedWindow(onBack = { log += "guest" }) {
          Dialog(onDismissRequest = { log += "dismiss" }) { WindowSlot { Text("dialog") } }
        }
      }
    }
    rule.waitForIdle()
    rule.runOnIdle { (ShadowDialog.getLatestDialog() as ComponentDialog).onBackPressedDispatcher.onBackPressed() }
    rule.waitForIdle()
    assertEquals(listOf("guest"), log)
  }
}
