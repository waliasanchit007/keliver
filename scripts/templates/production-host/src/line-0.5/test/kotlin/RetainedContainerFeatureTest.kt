/*
 * The host feature this line declares for the retained container's entry states (NF5 B0), in this line's own test file: the
 * behaviour (explicit Shown/Retained/Prepared states, the epoch rule with Pending, the idle measure of a Prepared entry) is
 * checked against Keliver's libraries by keliver-compose-core-composeui's `RetainedEntryStatesTest`; the host only declares it.
 */
package @@PACKAGE@@

import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * `keliver.nav.retainedContainer@2`: this host declares it (HostFeatures.kt), because it renders the retained container
 * and its entry (core's tags 502 and 503, and `ExtraContentEpoch`, tag 509) from Keliver's core composeui library, with the
 * states and the epoch rule. A guest declares an entry state only to a host that declares it. It does not declare
 * `keliver.nav.retainedContainer@1`, the host-back wiring, which TreehouseContent does not provide yet.
 */
class RetainedContainerFeatureTest {
  @Test
  fun thisLineDeclaresTheEntryStates() {
    assertTrue("keliver.nav.retainedContainer@2" in HostFeatures.implemented, "${HostFeatures.implemented}")
  }
}
