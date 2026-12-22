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
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest

/** T10: the kind's declaration and I7, the route as an argument: `A?`, and an equal-kind rebind keeps the composition. */
@OptIn(ExperimentalKeliverNavKindApi::class, ExperimentalKeliverNavRetentionApi::class)
class KindApiTest {
  private fun TestScope.rig(): KindRig {
    lateinit var rig: KindRig
    rig = KindRig(this) { route ->
      rig.probe += "content ${route ?: "shell"}"
      Leaf("profile:${route?.id}")
    }
    return rig
  }

  /** The reified overload: `match` is the route's type, and the explicit `match` still decides for a kind that needs more than the class. */
  @Test
  fun theReifiedOverloadMatchesTheRouteTypeAndTheExplicitMatchStays() {
    val byType = KeliverNavKind.simple<KRoute, KRoute.Profile>(id = "profile", samples = listOf(KRoute.Profile(1), KRoute.Profile(2))) { }
    assertEquals(KRoute.Profile(7), byType.match(KRoute.Profile(7)))
    assertNull(byType.match(KRoute.Home))
    assertNull(byType.match(KRoute.Order(7)))
    assertEquals(listOf(KRoute.Profile(1), KRoute.Profile(2)), byType.samples)
    assertEquals(KeliverNavDataArrives.Arguments, byType.dataArrives)
    assertEquals(true, byType.revealable)
    val byHand = KeliverNavKind.simple<KRoute, KRoute.Profile>(id = "even", match = { (it as? KRoute.Profile)?.takeIf { p -> p.id % 2 == 0 } }) { }
    assertNull(byHand.match(KRoute.Profile(7)))
    assertEquals(KRoute.Profile(8), byHand.match(KRoute.Profile(8)))
    val order = KeliverNavKind.simple<KRoute, KRoute.Order>(id = "order") { }
    assertSame(order, KeliverNavKinds(byType, order).kindOf(KRoute.Order(3)))
    assertSame(byType, KeliverNavKinds(byType, order).kindOf(KRoute.Profile(3)))
  }

  @Test
  fun theContentIsComposedWithNullForTheShellAndTheRouteAfterTheBind() = runTest {
    val r = rig()
    try {
      r.prepare()
      assertEquals(listOf("content shell"), r.probe.log.distinct())
      r.nav.navigate(KRoute.Profile(7))
      r.h.settle()
      assertEquals(listOf("content shell", "content Profile(id=7)"), r.probe.log.distinct())
    } finally {
      r.close()
    }
  }

  @Test
  fun anEqualKindRebindKeepsTheCompositionAndTheEntrysId() = runTest {
    val r = rig()
    try {
      r.prepare()
      val entry = r.nav.kindController.prepared.single()
      val composition = entry.compositions.single()
      val id = entry.nav.id
      r.nav.navigate(KRoute.Profile(7))
      r.h.settle()
      r.nav.pop()
      r.h.settle()
      r.nav.navigate(KRoute.Profile(8))
      r.h.settle()
      val again = r.nav.entries.last().kindEntry
      assertSame(entry, again)
      assertSame(composition, again!!.compositions.single(), "the composition was kept")
      assertEquals(id, r.nav.entries.last().id, "so is the saved-state key")
    } finally {
      r.close()
    }
  }

  @Test
  fun aKindMatchesByItsExtractor() {
    val kind = KeliverNavKind.simple<KRoute, KRoute.Profile>("profile", { it as? KRoute.Profile }) { }
    val kinds = KeliverNavKinds(kind)
    assertSame(kind, kinds.kindOf(KRoute.Profile(1)))
    assertNull(kinds.kindOf(KRoute.Home))
  }

  @Test
  fun kindIdsMustBeUnique() {
    val a = KeliverNavKind.simple<KRoute, KRoute.Profile>("same", { it as? KRoute.Profile }) { }
    val b = KeliverNavKind.simple<KRoute, KRoute.Order>("same", { it as? KRoute.Order }) { }
    assertFailsWith<IllegalArgumentException> { KeliverNavKinds(a, b) }
  }

  @Test
  fun theDeclaredPropertiesAreKept() {
    val kind = KeliverNavKind.simple<KRoute, KRoute.Profile>(
      id = "profile",
      match = { it as? KRoute.Profile },
      paneTitle = { "Profile" },
      dataArrives = KeliverNavDataArrives.Fetch,
      samples = listOf(KRoute.Profile(1)),
      revealable = false,
    ) { }
    assertEquals("profile", kind.id)
    assertEquals("Profile", kind.paneTitle?.invoke())
    assertEquals(KeliverNavDataArrives.Fetch, kind.dataArrives)
    assertEquals(listOf(KRoute.Profile(1)), kind.samples)
    assertEquals(false, kind.revealable)
  }
}
