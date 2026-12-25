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

import androidx.compose.runtime.Composable
import dev.keliver.android.content.res.Configuration
import dev.keliver.compose.material3.Text
import dev.keliver.compose.ui.tooling.preview.Preview
import kotlin.test.Test
import kotlin.test.assertEquals

/** A preview file's usual dark preview compiles in the guest: the night-mode constants are Android's numbers. */
class PreviewFileTest {
  @Preview(name = "dark", uiMode = Configuration.UI_MODE_NIGHT_YES)
  @Composable
  @Suppress("UnusedPrivateMember", "ktlint:compose:preview-annotation-naming")
  private fun DarkPreview() {
    Text("preview")
  }

  @Test fun theNightModeConstantsAreAndroids() {
    assertEquals(0x30, Configuration.UI_MODE_NIGHT_MASK)
    assertEquals(0x00, Configuration.UI_MODE_NIGHT_UNDEFINED)
    assertEquals(0x10, Configuration.UI_MODE_NIGHT_NO)
    assertEquals(0x20, Configuration.UI_MODE_NIGHT_YES)
    assertEquals(0x0f, Configuration.UI_MODE_TYPE_MASK)
    assertEquals(0x00, Configuration.UI_MODE_TYPE_UNDEFINED)
    assertEquals(0x01, Configuration.UI_MODE_TYPE_NORMAL)
  }
}
