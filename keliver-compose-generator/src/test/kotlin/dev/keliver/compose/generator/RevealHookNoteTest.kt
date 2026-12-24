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
package dev.keliver.compose.generator

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** NF5 B4c: a group with a click and no reveal hook is named by the generator (a marked widget of it never reveals). */
class RevealHookNoteTest {
  private val clicky = mapOf("Generated.kt" to "val onClick = (p_onClick as (() -> Unit)?) ?: {}\nm.clickable(enabled = e, onClick = {})")

  @Test
  fun aGroupWithTheHookSaysNothing() {
    assertNull(revealHookNote("core", listOf("Animated", "RevealsPrepared"), clicky))
  }

  @Test
  fun aGroupWithClicksAndNoHookIsNamedWithTheCount() {
    val note = assertNotNull(revealHookNote("material3overlays", listOf("Animated"), clicky))
    assertTrue("group material3overlays has 2 click handlers" in note, note)
    assertTrue("never reveals" in note, note)
  }

  @Test
  fun aGroupWithNoClickSaysNothing() {
    assertNull(revealHookNote("icons", emptyList(), mapOf("Generated.kt" to "val x = 1")))
  }

  @Test
  fun theCheckedInCoreConfigHasTheHookAndTheFrozenFixtureDoesNot() {
    val core = loadConfig(java.io.File("core.json"))
    val rich = loadConfig(fixture("rich.json"))
    assertEquals(true, "RevealsPrepared" in core.extraModifiers)
    assertEquals(false, "RevealsPrepared" in rich.extraModifiers)
  }
}
