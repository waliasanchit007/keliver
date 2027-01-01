/*
 * The host feature this line declares for the recorded draw modifiers (MS4-22), in this line's own
 * test file: the behaviour (the replay of a recorded drawing, the skip-and-report of a command it
 * does not know) is checked against Keliver's libraries by keliver-compose-core-composeui's
 * RecordedDrawTest and keliver-compose-calls-composeui's RecordedScopeTest; the host only declares it.
 */
package @@PACKAGE@@

import dev.keliver.compose.ExperimentalKeliverHostFeaturesApi
import dev.keliver.compose.KeliverHostFeatures
import kotlin.test.Test
import kotlin.test.assertEquals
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

  /** `keliver.recordedDraw@2` (a drawing follows an animation) is the library's work: declared from 0.5.1 on, never on 0.5.0. */
  @OptIn(ExperimentalKeliverHostFeaturesApi::class)
  @Test
  fun aDrawingFollowsAnAnimationWhereTheLibraryMovesIt() {
    val name = "keliver.recordedDraw@2"
    assertEquals(name in KeliverHostFeatures.all, name in HostFeatures.implemented, "${HostFeatures.implemented}")
  }

  /** `keliver.drawnText@1` (a drawn text's font) is the library's work: declared from 0.5.1 on, never on 0.5.0. */
  @OptIn(ExperimentalKeliverHostFeaturesApi::class)
  @Test
  fun aDrawnTextsFontIsDeclaredWhereTheLibraryReadsIt() {
    val name = "keliver.drawnText@1"
    assertEquals(name in KeliverHostFeatures.all, name in HostFeatures.implemented, "${HostFeatures.implemented}")
  }
}
