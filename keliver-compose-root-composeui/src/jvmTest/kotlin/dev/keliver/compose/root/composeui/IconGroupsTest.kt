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
package dev.keliver.compose.root.composeui

import dev.keliver.compose.core.composeui.IconRegistry
import dev.keliver.compose.icons.core.composeui.IconsCore
import dev.keliver.compose.icons.extended.composeui.IconsExtended
import dev.keliver.compose.material.icons.Icons
import dev.keliver.compose.material.icons.automirrored.filled.ArrowBack
import dev.keliver.compose.material.icons.automirrored.filled.TrendingUp
import dev.keliver.compose.material.icons.filled.Close
import dev.keliver.compose.material.icons.filled.History
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** MS4-19: icons-core is in every host, icons-extended only where the app passes it. */
class IconGroupsTest {
  @BeforeTest fun before() = IconRegistry.reset()

  @AfterTest fun after() = IconRegistry.reset()

  @Test fun aSecondSystemWithDifferentGroupsIsRefusedAndTheFirstKeepsItsIcons() {
    keliverComposeWidgetSystem()
    keliverComposeWidgetSystem() // the same groups again: fine
    keliverComposeWidgetSystem(iconsExtended = IconsExtended) // refused (reported once; see IconRegistryTest)
    assertNotNull(IconRegistry.resolve(Icons.Filled.Close.name))
    assertNull(IconRegistry.resolve(Icons.Filled.History.name), "the first installation (no extended) is kept")
  }

  @Test fun theDefaultHostResolvesCoreAndNotExtended() {
    keliverComposeWidgetSystem()
    assertNotNull(IconRegistry.resolve(Icons.Filled.Close.name))
    assertNotNull(IconRegistry.resolve(Icons.AutoMirrored.Filled.ArrowBack.name))
    assertNull(IconRegistry.resolve(Icons.Filled.History.name), "an extended icon is the placeholder's on a default host")
  }

  @Test fun anAppThatPassesExtendedResolvesItsAllowlist() {
    keliverComposeWidgetSystem(iconsExtended = IconsExtended)
    assertNotNull(IconRegistry.resolve(Icons.Filled.Close.name))
    assertNotNull(IconRegistry.resolve(Icons.Filled.History.name))
    assertNotNull(IconRegistry.resolve(Icons.AutoMirrored.Filled.TrendingUp.name))
    assertNull(IconRegistry.resolve("Filled.Fingerprint"), "an extended icon outside the allowlist is not linked")
  }

  @Test fun everyListedNameResolvesAndTheGroupsDoNotOverlap() {
    for (name in IconsCore.names) assertNotNull(IconsCore.resolve(name), name)
    for (name in IconsExtended.names) assertNotNull(IconsExtended.resolve(name), name)
    assertEquals(emptySet(), IconsCore.names.intersect(IconsExtended.names))
    assertNull(IconsCore.resolve("Filled.History"))
    assertNull(IconsExtended.resolve("Filled.Close"))
    assertTrue(IconsCore.names.size > IconsExtended.names.size)
  }

  @Test fun theGuestStubsSendTheNamesTheResolversListed() {
    // A stub is an extension property whose value is the name; the host's table is keyed by it.
    assertTrue(Icons.Filled.Close.name in IconsCore.names)
    assertTrue(Icons.Filled.History.name in IconsExtended.names)
    assertTrue(Icons.AutoMirrored.Filled.TrendingUp.name in IconsExtended.names)
  }
}
