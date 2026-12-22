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
@file:Suppress("ktlint:compose:modifier-missing-check") // The document's app root takes no modifier.
@file:OptIn(
  ExperimentalKeliverNavKindApi::class,
  ExperimentalKeliverNavRetentionApi::class,
  ExperimentalKeliverHostFeaturesApi::class,
)

package dev.keliver.nav.testing

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import dev.keliver.compose.ExperimentalKeliverHostFeaturesApi
import dev.keliver.compose.KeliverHostFeatures
import dev.keliver.compose.material3.Text
import dev.keliver.nav.ExperimentalKeliverNavKindApi
import dev.keliver.nav.ExperimentalKeliverNavRetentionApi
import dev.keliver.nav.KeliverNavDefaults
import dev.keliver.nav.KeliverNavHost
import dev.keliver.nav.KeliverNavKind
import dev.keliver.nav.KeliverNavKindFrame
import dev.keliver.nav.KeliverNavKinds
import dev.keliver.nav.KeliverNavPrepare
import dev.keliver.nav.LocalKeliverNavDefaults
import dev.keliver.nav.core.CoreKeliverNavFrame
import dev.keliver.nav.rememberKeliverNavController
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/*
 * The code of docs/nf5-b2/S1_USAGE.md's "What an app adds" (NF5 B2 S10), compiled so the document cannot rot: a 0.5 starter has no
 * navigation, and an app that adds it (and a prepared screen) writes this. The reference app's logic/InventoryApp.kt (the 0.5
 * port) is the same shape on the real inventory; this is what CI builds. Keep the two in step with the document.
 */

// --- begin S1_USAGE "What an app adds" ---
sealed interface DocRoute {
  data object Home : DocRoute

  data class Detail(val id: String) : DocRoute
}

val DocDetailKind = KeliverNavKind.simple<DocRoute, DocRoute.Detail>(
  id = "detail",
  match = { it as? DocRoute.Detail },
  samples = listOf(DocRoute.Detail("a"), DocRoute.Detail("b")),
) { route ->
  Text(route?.id ?: "")
}

/** The 0.5 hosts declare retainedContainer@2 (the entry states), not @1 (the host-back wiring): the frame is named for @2. */
val DocNavDefaults = KeliverNavDefaults(
  hostFrame = CoreKeliverNavFrame,
  hostFrameFeature = KeliverHostFeatures.NAV_RETAINED_CONTAINER_2,
)

@Composable
fun DocApp() {
  val nav = rememberKeliverNavController<DocRoute>(DocRoute.Home)
  CompositionLocalProvider(LocalKeliverNavDefaults provides DocNavDefaults) {
    KeliverNavHost(nav, kinds = KeliverNavKinds(DocDetailKind)) { route ->
      when (route) {
        DocRoute.Home -> {
          Text("Home")
          KeliverNavPrepare(nav, DocDetailKind) // on the screen that opens it, once its data is there
        }
        is DocRoute.Detail -> DocDetailKind.Destination(route)
      }
    }
  }
}
// --- end S1_USAGE "What an app adds" ---

class UsageDocTest {
  /** The frame is the kind frame, and it is chosen on a host that declares @2 alone, which is what every 0.5 template declares. */
  @Test
  fun theDefaultsRetainWithTheKindFrameOnAHostThatDeclaresOnlyTwo() {
    val retention = DocNavDefaults.retentionFor(setOf(KeliverHostFeatures.NAV_RETAINED_CONTAINER_2))
    assertNotNull(retention)
    assertTrue(retention.frame is KeliverNavKindFrame)
    assertTrue(retention.depth > 0)
  }

  /** Why the line in the document is there: the defaults' own feature is @1, which no 0.5 template declares, so without it nothing is retained. */
  @Test
  fun withoutNamingTwoTheFrameWouldNeverBeChosenOnATemplateHost() {
    val plain = KeliverNavDefaults(hostFrame = CoreKeliverNavFrame)
    assertNull(plain.retentionFor(setOf(KeliverHostFeatures.NAV_RETAINED_CONTAINER_2)))
    assertEquals(KeliverHostFeatures.NAV_RETAINED_CONTAINER_1, plain.hostFrameFeature)
  }

  /** An older host (no features) gets no retention from them: the kind's screen is composed inline. */
  @Test
  fun anOlderHostGetsNone() {
    assertNull(DocNavDefaults.retentionFor(emptySet()))
  }
}
