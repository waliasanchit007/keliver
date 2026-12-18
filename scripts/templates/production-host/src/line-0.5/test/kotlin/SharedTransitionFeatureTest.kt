/*
 * The host feature this line declares for shared elements within a screen (MS4-48), in this line's own test file: the
 * behaviour (Compose's real SharedTransitionLayout and sharedElement, fed by the guest) is checked against Keliver's
 * libraries by keliver-compose-core-composeui's same-source `SharedTransitionSameSourceTest` (frame by frame against native
 * Compose, JVM and iOS simulator); the host only declares it.
 */
package @@PACKAGE@@

import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * `keliver.sharedTransition@1`: this host declares it (HostFeatures.kt), because it renders the `ExtraSharedTransitionLayout`
 * widget (tag 508) and the `ExtraSharedElement` modifier (tag 518) from Keliver's core composeui library, and it declares the
 * `keliver.animatedContent@1` the feature requires. A guest sends them only to a host that declares it.
 */
class SharedTransitionFeatureTest {
  @Test
  fun thisLineDeclaresSharedTransitionAndWhatItRequires() {
    assertTrue("keliver.sharedTransition@1" in HostFeatures.implemented, "${HostFeatures.implemented}")
    assertTrue("keliver.animatedContent@1" in HostFeatures.implemented, "${HostFeatures.implemented}")
  }
}
