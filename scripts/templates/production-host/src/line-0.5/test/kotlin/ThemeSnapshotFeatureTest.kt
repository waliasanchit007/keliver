/*
 * The host feature this line declares for the theme snapshot (MS4-14): the snapshot's content and its recomposition
 * behaviour are checked against Keliver's libraries (keliver-compose-core-composeui's ThemeSnapshotTest, keliver-treehouse-host's
 * ThemeOnceStateFlowTest and keliver-runtime's ThemeSnapshotJsonTest); the host only provides `themeSnapshot()` (KeliverLine.kt).
 */
package @@PACKAGE@@

import kotlin.test.Test
import kotlin.test.assertTrue

class ThemeSnapshotFeatureTest {
  @Test
  fun thisLineDeclaresTheThemeSnapshot() {
    assertTrue("keliver.themeSnapshot@1" in HostFeatures.implemented, "${HostFeatures.implemented}")
  }
}
