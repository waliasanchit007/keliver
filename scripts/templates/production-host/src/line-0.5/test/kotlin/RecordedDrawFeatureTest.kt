/*
 * The host feature this line declares for the recorded draw modifiers (MS4-22), in this line's own
 * test file: the behaviour (the replay of a recorded drawing, the skip-and-report of a command it
 * does not know) is checked against Keliver's libraries by keliver-compose-core-composeui's
 * RecordedDrawTest and keliver-compose-calls-composeui's RecordedScopeTest; the host only declares it.
 */
package @@PACKAGE@@

import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * `keliver.recordedDraw@1`: this host declares it (HostFeatures.kt), because it renders the
 * `drawBehind`, `drawWithContent` and `graphicsLayer` modifiers (tags 502 to 504) from Keliver's
 * core composeui library. A guest sends them only to a host that declares it.
 */
class RecordedDrawFeatureTest {
  @Test
  fun thisLineDeclaresRecordedDraw() {
    assertTrue("keliver.recordedDraw@1" in HostFeatures.implemented, "${HostFeatures.implemented}")
  }
}
