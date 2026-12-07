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
package dev.keliver.calls.composeui

import androidx.compose.ui.semantics.Role
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** MS4-45 (L2): the semantics `role` setter's decoder: every Compose role by the guest's int, and no role for an unknown int. */
class RoleDecodeTest {
  @Test fun everyRoleComposeHasDecodesToItself() {
    val expected = listOf(Role.Button, Role.Checkbox, Role.Switch, Role.RadioButton, Role.Tab, Role.Image, Role.DropdownList, Role.ValuePicker, Role.Carousel)
    assertEquals(expected, expected.indices.map { roleOfInt(it) })
  }

  @Test fun anUnknownIntSetsNoRole() {
    assertNull(roleOfInt(9))
    assertNull(roleOfInt(-1))
    assertNull(roleOfInt(1000))
  }
}
