/*
 * The host feature this line declares for the host's signals (NF5 B3b), in this line's own test file: what the signals do (one
 * message for a fling, two for a tap, nothing unless the guest asked, memory on both Android paths, background and back) is
 * checked against Keliver's libraries by keliver-treehouse-host's `HostSignalsTest` and keliver-treehouse-host-composeui's
 * `HostInputTest`; the host feeds them (KeliverLine.kt's KeliverHostSignals, the platform file) and declares the feature.
 */
package @@PACKAGE@@

import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * `keliver.hostSignals@1`: this host declares it (HostFeatures.kt) because it feeds all three kinds to the app's `HostSignals`:
 * the touch (TreehouseContent observes the content's pointers), the memory warning (the platform file) and front or background
 * (the lifecycle). A guest listens only on a host that declares it.
 */
class HostSignalsFeatureTest {
  @Test
  fun thisLineDeclaresTheHostSignals() {
    assertTrue("keliver.hostSignals@1" in HostFeatures.implemented, "${HostFeatures.implemented}")
  }
}
