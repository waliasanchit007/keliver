package @@PACKAGE@@

import app.cash.zipline.Zipline
import dev.keliver.treehouse.EventListener
import java.util.logging.Handler
import java.util.logging.Level
import java.util.logging.LogRecord
import java.util.logging.Logger
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals

/** What a guest prints reaches the platform's log only from a host that keeps it ([LoggingEventListener]). */
class GuestLogTest {
  private val logged = mutableListOf<String>()

  /** Held here: java.util.logging keeps only a weak reference. */
  private val logger = Logger.getLogger(Zipline::class.java.name)
  private val handler = object : Handler() {
    override fun publish(record: LogRecord) {
      logged += record.message
    }

    override fun flush() {
    }

    override fun close() {
    }
  }

  @BeforeTest fun setUp() {
    logger.level = Level.FINEST
    logger.addHandler(handler)
  }

  @AfterTest fun tearDown() {
    logger.removeHandler(handler)
  }

  @Test fun aHostThatKeepsItWritesItToTheLog() {
    listener(guestPrints = true).guestLog("info", "one", null)
    assertEquals(listOf("one"), logged)
  }

  @Test fun aHostThatDoesNotDropsIt() {
    listener(guestPrints = false).apply {
      guestLog("info", "one", null)
      guestLog("error", "two", IllegalStateException("three"))
    }
    assertEquals(listOf(), logged)
  }

  @Test fun aReleaseBuildDropsItUnlessTheAppAsks() {
    assertEquals(false, KeliverConfig("https://b.example", publicKeyHex = null).guestLogInRelease)
  }

  private fun listener(guestPrints: Boolean) = LoggingEventListener(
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
  ).also(::connect)

  /**
   * Gives [listener] the platform's log, as Treehouse does before each print. Its own way there needs an engine, which a unit test of
   * an Android app does not have; the log only asks that there is one.
   */
  private fun connect(listener: EventListener) {
    val log = Class.forName("dev.keliver.treehouse.PlatformLog").getDeclaredConstructor().apply { isAccessible = true }.newInstance()
    val unsafe = Class.forName("sun.misc.Unsafe")
    val zipline = unsafe.getMethod("allocateInstance", Class::class.java)
      .invoke(unsafe.getDeclaredField("theUnsafe").apply { isAccessible = true }.get(null), Zipline::class.java)
    log.javaClass.getDeclaredField("zipline").apply { isAccessible = true }.set(log, zipline)
    EventListener::class.java.getDeclaredField("platformLog").apply { isAccessible = true }.set(listener, log)
  }

  private object NoStore : CrashStore {
    override fun read(key: String): String? = null

    override fun write(values: Map<String, String?>): Boolean = true

    override fun <T> locked(block: () -> T): T = block()
  }
}
