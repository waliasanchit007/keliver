package @@PACKAGE@@

import app.cash.zipline.ZiplineManifest
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * What the host does with each load failure Zipline tells ([LoggingEventListener]), with the events in the order its loader tells
 * them: a stored copy that cannot be used is told first, by a listener of its own with no URL, and the load goes on.
 */
class StoredCopyListenerTest {
  private class MemoryStore : CrashStore {
    val values = mutableMapOf<String, String>()

    override fun read(key: String): String? = values[key]

    override fun write(values: Map<String, String?>): Boolean {
      values.forEach { (k, v) -> if (v == null) this.values.remove(k) else this.values[k] = v }
      return true
    }

    override fun <T> locked(block: () -> T): T = block()
  }

  private val crash = CrashGuard(MemoryStore(), "keliver-production-abcd").apply { screens(true) }
  private val failed = mutableListOf<String>()

  /** The listener Zipline asks for: one per copy it tries, [manifestUrl] null for a stored one. */
  private fun listener(manifestUrl: String?) = LoggingEventListener(
    manifestUrl = manifestUrl,
    onReady = { crash.loadStarting(it) },
    onSuccess = { _, _ -> },
    onSkipped = {},
    onLoaded = { _, _ -> },
    onSequence = {},
    onFailed = { reason, count ->
      failed += reason
      count()
    },
    onUncaught = {},
    crash = crash,
    bridgeBinds = BridgeBindRecorder(),
    fence = LoadFence(held = false, post = { it() }),
    reportMismatch = { _, _, _ -> },
    guestPrints = false,
  )

  private val manifest = ZiplineManifest.decodeJson(
    """{"unsigned":{"signatures":{},"freshAtEpochMs":null,"baseUrl":null},"modules":{"./main.js":{"url":"main.zipline",""" +
      """"sha256":"${"00".repeat(32)}","dependsOnIds":[]}},"mainModuleId":"./main.js","mainFunction":"zipline.ziplineMain",""" +
      """"metadata":{"keliver.sequence":"5"}}""",
  )

  @Test fun aStoredCopyThatCannotBeUsedIsNotTheEndOfTheLoad() {
    listener(null).codeLoadFailed(IllegalStateException("the stored manifest"), null)
    assertEquals(emptyList(), failed)

    // Then the server's answer is the load's.
    listener(MANIFEST_URL).codeLoadFailed(IllegalStateException("the server's manifest"), null)
    assertEquals(listOf("the server's manifest"), failed)
    assertEquals(0, crash.ledger().failures)
  }

  @Test fun storedCodeThatFailsAsItEvaluatesEndsTheLoadAndCounts() {
    listener(null).apply {
      manifestReady(manifest)
      moduleLoadStart("./main.js")
      codeLoadFailed(IllegalStateException("thrown by the code"), null)
    }
    assertEquals(listOf("thrown by the code"), failed)
    assertEquals(5, crash.ledger().trial)
    assertEquals(1, crash.ledger().failures)
  }

  private companion object {
    const val MANIFEST_URL = "https://b.example/manifest.zipline.json"
  }
}
