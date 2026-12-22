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

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue
import kotlinx.coroutines.test.runTest

/**
 * T9, the degenerate path (docs/nf5-b2/DESIGN.md 1.4, 3.2): `Destination(route)` composes the kind's screen inline, in
 * the caller. That is what a tap with nothing prepared, a tap during a preparation and a host without retained container 2
 * get, and it must show the screen the bound entry shows.
 */
@OptIn(ExperimentalKeliverNavKindApi::class, ExperimentalKeliverNavRetentionApi::class)
class KindInlinePathTest {
  private fun KNode.contentOf(name: String): String = all(name).single().children.joinToString(",") { it.dump() }

  @Test
  fun theInlineTreeEqualsTheBoundTreeForTheSameRoute() = runTest {
    val inline = KindRig(this) { Leaf("profile:${it?.id}") }
    val bound = KindRig(this) { Leaf("profile:${it?.id}") }
    try {
      inline.nav.navigate(KRoute.Profile(7))
      inline.h.settle()
      bound.prepare()
      bound.nav.navigate(KRoute.Profile(7))
      bound.h.settle()
      assertEquals(
        inline.h.root.all("epoch").last().children.joinToString { it.dump() },
        bound.h.root.all("epoch").last().children.joinToString { it.dump() },
        "the same screen under the entry's content root",
      )
      assertEquals("profile:7", bound.h.root.all("epoch").last().children.single().dump())
    } finally {
      inline.close()
      bound.close()
    }
  }

  @Test
  fun theInlineEntryHasAtMostThePlainOpensNodesPlusTheEpochRoot() = runTest {
    // The B-3 proxy: a tap during a preparation costs what an open without preparation costs, plus one ContentEpoch node.
    val plain = KindRig(this, declareKinds = false) { Leaf("profile:${it?.id}") }
    val inline = KindRig(this) { Leaf("profile:${it?.id}") }
    try {
      plain.nav.navigate(KRoute.Profile(7))
      plain.h.settle()
      inline.nav.kindController.prepare(inline.kind)
      inline.h.runTasks()
      inline.h.frame() // C0 ran
      inline.nav.navigate(KRoute.Profile(7))
      inline.h.settle()
      fun count(n: KNode): Int = 1 + n.children.sumOf { count(it) }
      // The tapped entry's own subtree (every entry of a container with kinds declares, so the list's has its root too).
      val tapped = count(inline.h.root.all("entry").last())
      assertTrue(tapped <= count(plain.h.root.all("entry").last()) + 1, "${inline.dump} vs ${plain.dump}")
      assertEquals(count(plain.h.root.all("entry").last()) + 1, tapped, "exactly the ContentEpoch root more")
    } finally {
      plain.close()
      inline.close()
    }
  }

  @Test
  fun destinationOutsideAHostIsAnError() = runTest {
    val rig = KindRig(this) { Leaf("profile:${it?.id}") }
    val h = KHarness(this)
    try {
      assertFailsWith<IllegalStateException> {
        h.setContent { rig.kind.Destination(KRoute.Profile(1)) }
      }
    } finally {
      h.close()
      rig.close()
    }
  }

  @Test
  fun aHostWithoutAKindFrameComposesTheContentLambdaEvenWithKinds() = runTest {
    // A frame that is only a host frame (no kind hooks): the kinds are not active; the route's screen is composed inline.
    val rig = KindRig(this, features = setOf(KeliverHostFeaturesForTests.CONTAINER_1_ONLY)) { Leaf("profile:${it?.id}") }
    try {
      rig.prepare()
      assertTrue(rig.nav.kindController.prepared.isEmpty(), "KeliverNavPrepare does nothing where kinds are not active")
      rig.nav.navigate(KRoute.Profile(7))
      rig.h.settle()
      assertEquals(1, rig.h.root.all("profile:7").size)
    } finally {
      rig.close()
    }
  }
}

internal object KeliverHostFeaturesForTests {
  @OptIn(dev.keliver.compose.ExperimentalKeliverHostFeaturesApi::class)
  const val CONTAINER_1_ONLY: String = dev.keliver.compose.KeliverHostFeatures.NAV_RETAINED_CONTAINER_1
}
