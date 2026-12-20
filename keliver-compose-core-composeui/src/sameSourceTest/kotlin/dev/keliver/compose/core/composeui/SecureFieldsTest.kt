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

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsNodeInteractionCollection
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import dev.keliver.compose.core.composeui.samples.guest.SecureFields as GuestSecureFields
import dev.keliver.compose.core.composeui.samples.native.SecureFields as NativeSecureFields
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals

/**
 * MS4-17e (docs/COMPOSE_GENERATOR_DESIGN.md §30.2): `SecureTextField` and `OutlinedSecureTextField` on a `TextFieldState`, with
 * `TextObfuscationMode` (a call record) and the obfuscation `Char`, and `PasswordVisualTransformation(mask)` (a `Char` in a
 * record). The generated guest draws the same pixels as native Compose for the same source, including after typing into a
 * field that reveals the last typed character.
 */
@OptIn(ExperimentalTestApi::class)
class SecureFieldsTest {
  private val hosts = mutableListOf<GuestOnHost>()

  @AfterTest fun closeGuests() {
    hosts.forEach { it.close() }
    hosts.clear()
  }

  private fun ComposeUiTest.pump(host: GuestOnHost, times: Int) {
    repeat(times) {
      waitForIdle()
      host.pump()
    }
    waitForIdle()
  }

  private fun ComposeUiTest.fields(under: String): SemanticsNodeInteractionCollection = onAllNodes(hasSetTextAction() and hasAnyAncestor(hasTestTag(under)))

  /** Shows the native sample, then the guest's in the same slot; [step] runs on each side, and the two frames are compared. */
  private fun ComposeUiTest.compare(name: String, step: ComposeUiTest.(under: String) -> Unit = {}) {
    val host = guestOnHost { GuestSecureFields() }.also { hosts += it }
    var showGuest by mutableStateOf(false)
    setContent {
      Theme {
        Box(Modifier.size(360.dp, 400.dp).testTag("slot")) {
          if (showGuest) {
            Box(Modifier.testTag("guest")) { host.root.Render(null) }
          } else {
            Box(Modifier.testTag("native")) { NativeSecureFields() }
          }
        }
      }
    }
    waitForIdle()
    step("native")
    waitForIdle()
    val native = onNodeWithTag("slot").captureToImage()
    showGuest = true
    pump(host, 5)
    step("guest")
    pump(host, 6)
    val guest = onNodeWithTag("slot").captureToImage()
    saveImage("ms4-17e/$name-native.png", native)
    saveImage("ms4-17e/$name-guest.png", guest)
    assertEquals(native.width to native.height, guest.width to guest.height, "sizes")
    assertEquals(0, differingPixels(native, guest, "ms4-17e/$name-diff.png"), "pixels that differ between native Compose and the generated guest ($name)")
  }

  /** A hidden password, a reveal-last-typed one, a visible one, a `'*'` one and a String field with a `'*'` mask. */
  @Test fun samePixelsForTheSecureFields() = runComposeUiTest {
    compare("secure")
  }

  /** A character typed into the reveal-last-typed field is shown (as the last one is), the same on both sides. */
  @Test fun samePixelsAfterTypingIntoTheRevealField() = runComposeUiTest {
    var before: androidx.compose.ui.graphics.ImageBitmap? = null
    compare("typed") { under ->
      if (under == "native") before = onNodeWithTag("slot").captureToImage()
      fields(under)[1].performTextInput("w")
    }
    // The typed character is not the same picture as before the edit (the last character is revealed).
    val after = onNodeWithTag("slot").captureToImage()
    assertNotEquals(0, differingPixels(before!!, after, "ms4-17e/typed-change.png"), "typing changed nothing on screen")
  }

  /**
   * What the replayed `keyboardOptions` default (the secure fields' own: no auto-correct, a password keyboard) and
   * `TextObfuscationMode` reach: each field's password flag and IME action are native Compose's for the same source.
   */
  @Test fun theFieldsAreFlaggedAsNativeComposeFlagsThem() = runComposeUiTest {
    val seen = mutableMapOf<String, List<Pair<Boolean, ImeAction?>>>()
    compare("flags") { under ->
      val fields = fields(under)
      fields.assertCountEquals(5)
      seen[under] = (0 until 5).map {
        val config = fields[it].fetchSemanticsNode().config
        (SemanticsProperties.Password in config) to config.getOrNull(SemanticsProperties.ImeAction)
      }
    }
    assertEquals(seen.getValue("native"), seen.getValue("guest"), "password flag and IME action of each field")
    // The first, second and fourth fields hide their text, so Compose flags them as passwords.
    assertEquals(true, listOf(0, 1, 3).all { seen.getValue("guest")[it].first }, "hidden fields are passwords: ${seen["guest"]}")
  }

  @Composable
  private fun Theme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = lightColorScheme(primary = Color(0xFF6750A4), secondaryContainer = Color(0xFFE8DEF8)), content = content)
  }
}
