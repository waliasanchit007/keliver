/*
 * NF5 A5: the cached first frame's switch and start table on this line (HostFeatures.kt, KeliverLine.kt). The behaviour around them
 * (recording, replay at 0 differing pixels, the hand-off, the session) is checked against Keliver's libraries and this file's template code
 * in keliver-compose-core-composeui's TemplateCachedFrameHostTest; here the host only checks what it ships: the switch is off, the one name it
 * declares when on, and the table.
 */
@file:OptIn(dev.keliver.treehouse.KeliverFrameFoldApi::class)

package @@PACKAGE@@

import dev.keliver.treehouse.FrameRelease
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class CachedFramesFeatureTest {
  @Test
  fun theCachedFirstFrameIsOffAsShipped() {
    assertFalse(HostFeatures.cachedFrames, "the owner reads gates A-1 to A-8 before it is on by default")
    assertFalse("keliver.cachedFrame@1" in HostFeatures.implemented, "${HostFeatures.implemented}")
  }

  @Test
  fun onItIsOneNameMore() {
    assertEquals(HostFeatures.implemented + "keliver.cachedFrame@1", HostFeatures.implementedWith(true))
    assertEquals(HostFeatures.implemented, HostFeatures.implementedWith(false))
  }

  @Test
  fun theStartTableFollowsThisStartsMode() {
    val frame = FrameRelease(1, "manifest", "modules")
    val other = FrameRelease(2, "other", "other")
    // cache-first: the identity; no recorded identity is no frame.
    assertTrue(frameMayShow(FrameStartMode.CacheFirst, FrameLookup.Pending, frame, frame))
    assertFalse(frameMayShow(FrameStartMode.CacheFirst, FrameLookup.Pending, frame, other))
    assertFalse(frameMayShow(FrameStartMode.CacheFirst, FrameLookup.Pending, frame, null))
    // parallel (decision 8, option (c)): at once, and not once the lookup names another release.
    assertTrue(frameMayShow(FrameStartMode.Parallel, FrameLookup.Pending, frame, frame))
    assertFalse(frameMayShow(FrameStartMode.Parallel, FrameLookup.Named("other"), frame, frame))
    // network-first: only after the lookup names the frame's own manifest.
    assertFalse(frameMayShow(FrameStartMode.NetworkFirst, FrameLookup.Pending, frame, frame))
    assertFalse(frameMayShow(FrameStartMode.NetworkFirst, FrameLookup.Named("other"), frame, frame))
    assertTrue(frameMayShow(FrameStartMode.NetworkFirst, FrameLookup.Named("manifest"), frame, frame))
  }
}
