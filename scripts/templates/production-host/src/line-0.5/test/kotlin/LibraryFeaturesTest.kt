/*
 * The host features a later 0.5.x library brought with nothing to do in the host's own files, in this
 * line's own test file: the behaviour is checked against Keliver's libraries by
 * keliver-compose-core-composeui's TextSizeTest; the host only declares it.
 */
package @@PACKAGE@@

import dev.keliver.compose.ExperimentalKeliverHostFeaturesApi
import dev.keliver.compose.KeliverHostFeatures
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * `keliver.densityScope@1` and `keliver.textAutoSize@1` (0.5.1): this host declares each exactly when the library it is built on has it.
 * Declared on 0.5.0, a guest would send a density, or a text's `autoSize`, that nothing reads, and say nothing.
 */
@OptIn(ExperimentalKeliverHostFeaturesApi::class)
class LibraryFeaturesTest {
  @Test
  fun aFeatureOfTheLibraryIsDeclaredWhereTheLibraryHasIt() {
    for (name in listOf("keliver.densityScope@1", "keliver.textAutoSize@1")) {
      assertEquals(name in KeliverHostFeatures.all, name in HostFeatures.implemented, "$name: ${HostFeatures.implemented}")
    }
  }
}
