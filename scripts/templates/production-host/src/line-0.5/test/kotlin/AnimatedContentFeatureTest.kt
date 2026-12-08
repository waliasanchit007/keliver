/*
 * The host feature this line declares for AnimatedContent and Crossfade (MS4-20c), in this line's own test
 * file: the behaviour (the real AnimatedContent fed by the guest's target content) is checked against Keliver's
 * libraries by keliver-compose-core-composeui's same-source `AnimatedContentSameSourceTest` (frame by frame against native
 * Compose, JVM and iOS simulator) and its `ContentTransformDecodeTest`; the host only declares it.
 */
package @@PACKAGE@@

import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * `keliver.animatedContent@1`: this host declares it (HostFeatures.kt), because it renders the `ExtraAnimatedContent`
 * and `ExtraCrossfade` widgets (tags 505 and 506) from Keliver's core composeui library. A guest sends them only to
 * a host that declares it.
 */
class AnimatedContentFeatureTest {
  @Test
  fun thisLineDeclaresAnimatedContent() {
    assertTrue("keliver.animatedContent@1" in HostFeatures.implemented, "${HostFeatures.implemented}")
  }
}
