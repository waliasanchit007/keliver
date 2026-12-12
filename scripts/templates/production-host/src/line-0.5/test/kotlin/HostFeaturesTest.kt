package @@PACKAGE@@

import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * NF5 H0: every host feature this host declares (HostFeatures.kt, its line's copy) is a feature at a
 * level, `<feature>@<level>`: one of Keliver's (`keliver.…`) or one of the app's own (any other
 * name); or, from the 0.5 line, a generated API's level `keliver.compose.<key>@<level>` (MS4-23: the
 * key is a dependency tag or `values`). Keliver's own build holds each line's declaration to
 * Keliver's list (`dev.keliver.compose.KeliverHostFeatures`) and to what each feature requires. This
 * file replaces the shared HostFeaturesTest of the 0.4 line, whose names start with a letter.
 */
class HostFeaturesTest {
  @Test
  fun everyNameIsAFeatureAtALevel() {
    for (name in HostFeatures.implemented) {
      assertTrue(
        Regex("""[a-z][A-Za-z0-9]*(\.[a-z][A-Za-z0-9]*)+@[1-9][0-9]*""").matches(name) ||
          Regex("""keliver\.compose\.([1-9][0-9]{0,3}|values)@[1-9][0-9]*""").matches(name),
        name,
      )
    }
  }

  /** The 0.5 line's host renders the generated API only: it declares the core group, and no legacy schema. */
  @Test
  fun theHostRendersTheGeneratedApiOnly() {
    assertTrue(HostFeatures.implemented.any { it.startsWith("keliver.compose.10@") }, "core's level")
    assertTrue(!HostFeatures.servesLegacySchema)
  }
}
