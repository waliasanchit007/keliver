package @@PACKAGE@@

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Which failures a load's listener is told end that load (CrashRollback.kt, [CodeLoadProgress.endsTheLoad]). */
class StoredCopyFailureTest {
  @Test fun aStoredCopyThatCannotBeUsedDoesNotEndTheLoad() {
    assertFalse(CodeLoadProgress().endsTheLoad(manifestUrl = null))
  }

  @Test fun aFailureFromTheNetworkEndsTheLoad() {
    val progress = CodeLoadProgress()
    assertTrue(progress.endsTheLoad(manifestUrl = "https://b.example/manifest.zipline.json"))
  }

  @Test fun storedCodeThatFailsAsItEvaluatesEndsTheLoadAndIsTheBundles() {
    val progress = CodeLoadProgress()
    progress.manifestReady(2)
    assertTrue(progress.endsTheLoad(manifestUrl = null), "a module that is missing, say")
    progress.moduleLoadStart()
    assertTrue(progress.endsTheLoad(manifestUrl = null))
    assertTrue(progress.failureIsTheBundles(IllegalStateException("it threw")) { false })
  }
}
