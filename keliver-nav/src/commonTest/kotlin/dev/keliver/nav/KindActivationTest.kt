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
import androidx.compose.runtime.CompositionLocalProvider
import dev.keliver.compose.ExperimentalKeliverHostFeaturesApi
import dev.keliver.compose.KeliverHostFeatures
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest

/** A frame with no kind hooks: an ordinary host frame. */
@OptIn(ExperimentalKeliverNavRetentionApi::class)
internal object PlainHostFrame : KeliverNavHostFrame by KFrame

/**
 * NF5 B2 S10, the library half of "app code stays ordinary Compose":
 * - [KeliverNavDefaults] picks the host feature itself for a kind frame (`@2`, or `@1` as before), and an ordinary frame is
 *   exactly as it was;
 * - kinds that are declared and can never be active are said once, in debug, with the reason and the fix, and never where
 *   inline is right (a composition with no host features: the editor).
 */
@OptIn(ExperimentalKeliverNavKindApi::class, ExperimentalKeliverNavRetentionApi::class, ExperimentalKeliverHostFeaturesApi::class)
class KindActivationTest {
  private val c1 = KeliverHostFeatures.NAV_RETAINED_CONTAINER_1
  private val c2 = KeliverHostFeatures.NAV_RETAINED_CONTAINER_2

  // The feature choice.

  @Test
  fun aKindFrameIsChosenOnAHostWithContainer2Only() {
    val r = KeliverNavDefaults(hostFrame = KFrame).retentionFor(setOf(c2))
    assertNotNull(r)
    assertSame(KFrame, r.frame)
  }

  @Test
  fun aKindFrameIsStillChosenOnAHostWithContainer1Only() {
    assertSame(KFrame, KeliverNavDefaults(hostFrame = KFrame).retentionFor(setOf(c1))?.frame)
  }

  @Test
  fun aKindFrameIsNotChosenOnAHostWithNeither() {
    assertNull(KeliverNavDefaults(hostFrame = KFrame).retentionFor(emptySet()))
    assertNull(KeliverNavDefaults(hostFrame = KFrame).retentionFor(setOf("keliver.press@1")))
  }

  @Test
  fun anOrdinaryFrameIsExactlyAsBefore() {
    val d = KeliverNavDefaults(hostFrame = PlainHostFrame)
    assertNull(d.retentionFor(setOf(c2)), "@2 alone does not choose an ordinary frame")
    assertSame(PlainHostFrame, d.retentionFor(setOf(c1))?.frame)
    assertSame(PlainHostFrame, d.retentionFor(setOf(c1, c2))?.frame)
  }

  @Test
  fun aFeatureTheAppNamedIsNotWidened() {
    val d = KeliverNavDefaults(hostFrame = KFrame, hostFrameFeature = "app.own@1")
    assertNull(d.retentionFor(setOf(c2)))
    assertSame(KFrame, d.retentionFor(setOf("app.own@1"))?.frame)
  }

  @Test
  fun theDefaultsOnAContainer2OnlyHostMakeKindsActive() = runTest {
    val r = Host(this, setOf(c2), KeliverNavDefaults(hostFrame = KFrame))
    try {
      assertTrue(r.nav.kindController.active)
      assertEquals(emptyList(), r.nav.kindController.debugErrors)
    } finally {
      r.close()
    }
  }

  // The report: once, with the reason and the fix, a test per reason.

  @Test
  fun aHostWithoutContainer2SaysSoOnce() = runTest {
    val r = Host(this, setOf(c1), KeliverNavDefaults(hostFrame = KFrame))
    try {
      val errors = r.nav.kindController.debugErrors
      assertEquals(1, errors.size, "$errors")
      assertTrue("retainedContainer@2" in errors.single() && "Fix:" in errors.single(), errors.single())
      r.recompose()
      assertEquals(1, r.nav.kindController.debugErrors.size, "once, however often the host recomposes")
    } finally {
      r.close()
    }
  }

  @Test
  fun aHostWithOtherFeaturesButNoContainerSaysSo() = runTest {
    val r = Host(this, setOf("keliver.press@1"), KeliverNavDefaults(hostFrame = KFrame))
    try {
      assertEquals(1, r.nav.kindController.debugErrors.count { "retainedContainer@2" in it }, "${r.nav.kindController.debugErrors}")
    } finally {
      r.close()
    }
  }

  @Test
  fun aFrameThatIsNotAKindFrameSaysSo() = runTest {
    val r = Host(this, setOf(c1, c2), KeliverNavDefaults(hostFrame = PlainHostFrame))
    try {
      val errors = r.nav.kindController.debugErrors
      assertEquals(1, errors.size, "$errors")
      assertTrue("not a KeliverNavKindFrame" in errors.single() && "CoreKeliverNavFrame" in errors.single(), errors.single())
    } finally {
      r.close()
    }
  }

  @Test
  fun aDepthOfZeroSaysSo() = runTest {
    val r = Host(this, setOf(c1, c2), KeliverNavDefaults(hostFrame = KFrame, depth = 0))
    try {
      val errors = r.nav.kindController.debugErrors
      assertEquals(1, errors.size, "$errors")
      assertTrue("depth is 0" in errors.single() && "Fix:" in errors.single(), errors.single())
    } finally {
      r.close()
    }
  }

  @Test
  fun noFrameAtAllIsSaidWhenTheAppPreparesAndNotBefore() = runTest {
    val quiet = Host(this, setOf(c1, c2), defaults = null)
    try {
      assertEquals(emptyList(), quiet.nav.kindController.debugErrors, "an app with preparation off provides no frame, on purpose")
    } finally {
      quiet.close()
    }
    val r = Host(this, setOf(c1, c2), defaults = null, prepare = true)
    try {
      val errors = r.nav.kindController.debugErrors
      assertEquals(1, errors.size, "$errors")
      assertTrue("no frame" in errors.single() && "CoreKeliverNavFrame" in errors.single(), errors.single())
    } finally {
      r.close()
    }
  }

  @Test
  fun neverWhereInlineIsRightNoHostFeaturesAtAll() = runTest {
    // The editor's route (a composition bound to no host) and a host older than features declare nothing.
    for (defaults in listOf(null, KeliverNavDefaults(hostFrame = KFrame), KeliverNavDefaults(hostFrame = PlainHostFrame), KeliverNavDefaults(hostFrame = KFrame, depth = 0))) {
      val r = Host(this, emptySet(), defaults, prepare = true)
      try {
        assertEquals(emptyList(), r.nav.kindController.debugErrors, "defaults: $defaults")
        r.nav.navigate(KRoute.Profile(7))
        r.h.settle()
        assertTrue(r.h.root.all("profile:7").isNotEmpty(), "inline: ${r.h.root.dump()}")
      } finally {
        r.close()
      }
    }
  }

  @Test
  fun anAppWithoutKindsIsNeverTold() = runTest {
    val r = Host(this, setOf(c1), KeliverNavDefaults(hostFrame = KFrame), declareKinds = false)
    try {
      assertEquals(emptyList(), r.nav.kindController.debugErrors)
    } finally {
      r.close()
    }
  }

  /** A host with the defaults provided the way an app provides them, and one kind. */
  private class Host(
    scope: TestScope,
    features: Set<String>,
    defaults: KeliverNavDefaults?,
    prepare: Boolean = false,
    declareKinds: Boolean = true,
  ) {
    val h = KHarness(scope)
    val nav = KeliverNavController<KRoute>(KRoute.Home)
    private val kind: KeliverNavKind<KRoute, KRoute.Profile> =
      KeliverNavKind.simple("profile", { it as? KRoute.Profile }) { Leaf("profile:${it?.id}") }
    private var tick = androidx.compose.runtime.mutableIntStateOf(0)

    init {
      h.setContent {
        FeaturesProvided(features) {
          CompositionLocalProvider(LocalKeliverNavDefaults provides defaults) {
            tick.intValue
            val screen: @Composable (KRoute) -> Unit = { route ->
              when (route) {
                is KRoute.Profile -> kind.Destination(route)
                else -> Leaf("home")
              }
            }
            if (declareKinds) KeliverNavHost(nav, kinds = KeliverNavKinds(kind), content = screen) else KeliverNavHost(nav, content = screen)
            if (prepare) KeliverNavPrepare(nav, kind)
          }
        }
      }
      h.settle()
    }

    fun recompose() {
      tick.intValue++
      h.settle()
    }

    fun close() = h.close()
  }
}
