package @@PACKAGE@@

import kotlin.test.Test
import kotlin.test.assertEquals

/** What a guest prints reaches the platform's log only from a host that keeps it ([LoggingEventListener]). */
class GuestLogTest {
  private val written = mutableListOf<String>()

  @Test fun aHostThatKeepsItWritesItToTheLog() {
    listener(guestPrints = true).guestLog("info", "one", null)
    assertEquals(listOf("one"), written)
  }

  @Test fun aHostThatDoesNotDropsIt() {
    listener(guestPrints = false).apply {
      guestLog("info", "one", null)
      guestLog("error", "two", IllegalStateException("three"))
    }
    assertEquals(listOf(), written)
  }

  @Test fun aReleaseBuildDropsItUnlessTheAppAsks() {
    assertEquals(false, KeliverConfig("https://b.example", publicKeyHex = null).guestLogInRelease)
  }

  private fun listener(guestPrints: Boolean) = object : LoggingEventListener(
    manifestUrl = null,
    onReady = {},
    onSuccess = { _, _ -> },
    onSkipped = {},
    onLoaded = { _, _ -> },
    onSequence = {},
    onFailed = { _, _ -> },
    onUncaught = {},
    crash = CrashGuard(NoStore, "keliver-production-abcd"),
    bridgeBinds = BridgeBindRecorder(),
    fence = LoadFence(held = false, post = { it() }),
    reportMismatch = { _, _, _ -> },
    guestPrints = guestPrints,
  ) {
    override fun writeGuestLog(level: String, message: String, throwable: Throwable?) {
      written += message
    }
  }

  private object NoStore : CrashStore {
    override fun read(key: String): String? = null

    override fun write(values: Map<String, String?>): Boolean = true

    override fun <T> locked(block: () -> T): T = block()
  }
}
