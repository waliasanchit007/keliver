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
package dev.keliver.portal.migrate

import kotlin.test.Test
import kotlin.test.assertNull
import kotlin.test.assertTrue

class EdgeToEdgeNoteTest {
  @Test
  fun aRewriteSaysOneLineAboutTheBarsAndTheSwitch() {
    val note = checkNotNull(edgeToEdgeNote(rewrote = true))
    assertTrue('\n' !in note)
    assertTrue("safeDrawingPadding()" in note && "keliver.padRoot=true" in note && "PAD_ROOT" in note)
  }

  @Test
  fun aRunThatChangesNothingSaysNothing() {
    assertNull(edgeToEdgeNote(rewrote = false))
  }
}
