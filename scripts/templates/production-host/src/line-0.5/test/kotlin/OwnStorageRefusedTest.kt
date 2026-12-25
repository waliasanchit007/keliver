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
package @@PACKAGE@@

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

/** This host binds `storage` itself (BundleIndex.kt, as this line writes it), so an app's own service of that name is refused. */
class OwnStorageRefusedTest {
  /** A 0.4 host allowed the name. The refusal says how to keep the old values: silence would hide them. */
  @Test
  fun anAppsOwnStorageIsRefusedWithTheWayToKeepItsValues() {
    val said = assertFailsWith<IllegalArgumentException> { servedBridgesOf(listOf(DeclaredBridge("storage", 1, null))) }.message!!
    assertTrue("An app that bound its own storage" in said, said)
    assertEquals(setOf("AppStorage"), servedBridgesOf(listOf(DeclaredBridge("AppStorage", 1, null))).keys)
  }
}
