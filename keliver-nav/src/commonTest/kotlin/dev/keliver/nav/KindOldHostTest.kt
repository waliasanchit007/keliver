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
package dev.keliver.nav

import androidx.compose.runtime.Composable
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlinx.coroutines.test.runTest

/**
 * T11, I8: a host without retained container 2 never receives what only it understands (entry states, epoch roots), and an
 * app that declares no kind behaves exactly as without the feature (the existing keliver-nav tests are the other half).
 */
@OptIn(ExperimentalKeliverNavKindApi::class, ExperimentalKeliverNavRetentionApi::class)
class KindOldHostTest {
  private val content: @Composable (KRoute.Profile?) -> Unit = { Leaf("profile:${it?.id}") }

  @Test
  fun aHostWithoutContainer2ReceivesNoStateAndNoEpochRoot() = runTest {
    val r = KindRig(this, features = setOf(KeliverHostFeaturesForTests.CONTAINER_1_ONLY), content = content)
    try {
      r.prepare()
      r.nav.navigate(KRoute.Profile(7))
      r.h.settle()
      assertEquals("root[stack[entry[home],entry[profile:7]]]", r.dump)
      assertFalse(r.dump.contains("epoch"), r.dump)
      assertEquals(emptyList(), r.h.root.all("entry").filter { it.state != null }, "no entry declares a state")
    } finally {
      r.close()
    }
  }

  @Test
  fun aHostWithNoFeaturesAtAllIsTheSame() = runTest {
    val r = KindRig(this, features = emptySet(), content = content)
    try {
      r.nav.navigate(KRoute.Profile(7))
      r.h.settle()
      assertEquals("root[stack[entry[home],entry[profile:7]]]", r.dump)
    } finally {
      r.close()
    }
  }

  @Test
  fun aGuestThatDeclaresNoKindIsTheSameOnABothHostsTree() = runTest {
    val declaring = KindRig(this, features = emptySet(), declareKinds = false, content = content)
    val plain = KindRig(this, features = Container2, declareKinds = false, content = content)
    try {
      for (r in listOf(declaring, plain)) {
        r.nav.navigate(KRoute.Profile(7))
        r.h.settle()
        r.nav.pop()
        r.h.settle()
      }
      assertEquals(declaring.dump, plain.dump, "container 2 changes nothing for a guest with no kind")
      assertEquals("root[stack[entry[home]]]", plain.dump)
    } finally {
      declaring.close()
      plain.close()
    }
  }

  @Test
  fun kindsWithNothingInThemAreNoKinds() = runTest {
    val noKinds = KHarness(this)
    val nav = KeliverNavController<KRoute>(KRoute.Home)
    try {
      noKinds.setContent {
        FeaturesProvided(Container2) {
          KeliverNavHost(nav, KeliverNavRetention(KFrame, 2), { KeliverNavEntryRetention.Retain }, KeliverNavKinds<KRoute>()) { Leaf("home") }
        }
      }
      noKinds.settle()
      assertEquals("root[stack[entry[home]]]", noKinds.root.dump())
      assertFalse(nav.kindController.active)
    } finally {
      noKinds.close()
    }
  }
}
