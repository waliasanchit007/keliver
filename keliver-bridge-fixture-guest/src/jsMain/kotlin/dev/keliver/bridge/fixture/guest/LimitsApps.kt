/*
 * Copyright (C) 2026 Keliver contributors.
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package dev.keliver.bridge.fixture.guest

import app.cash.zipline.Zipline
import dev.keliver.Modifier
import dev.keliver.RedwoodCodegenApi
import dev.keliver.bridge.fixture.RoundTripDriver
import dev.keliver.protocol.ModifierTag
import dev.keliver.protocol.RedwoodVersion
import dev.keliver.protocol.guest.GuestProtocolAdapter
import dev.keliver.protocol.guest.ProtocolMismatchHandler
import dev.keliver.protocol.guest.ProtocolWidgetSystemFactory
import dev.keliver.treehouse.AppLifecycle
import dev.keliver.treehouse.AppService
import dev.keliver.treehouse.StandardAppLifecycle
import dev.keliver.widget.WidgetSystem
import kotlinx.coroutines.DelicateCoroutinesApi
import kotlinx.coroutines.GlobalScope
import kotlinx.coroutines.launch
import kotlinx.serialization.SerializationStrategy
import kotlinx.serialization.json.Json

private external fun setTimeout(block: () -> Unit, millis: Int): Int

private external object JSON {
  fun parse(text: String): dynamic
}

/** What the growing apps keep, so that nothing is freed. */
private val kept = js("[]")

private fun loopForEver() {
  js("while (true) {}")
}

private fun growForEver() {
  while (true) kept.push(js("({ a: 1, b: [1, 2, 3] })"))
}

private fun growUntilNothingFits() {
  val kept = kept
  js("for (var size = 1048576; size >= 1; size = size / 2) { try { while (true) kept.push(new Uint8Array(size)); } catch (e) {} }")
}

/** What Zipline calls the host with, without Zipline's own code around it. */
private fun callHost(text: String) {
  js("globalThis.app_cash_zipline_outboundChannel.call(text)")
}

private fun workFor(millis: Int) {
  js("var end = Date.now() + millis; while (Date.now() < end) {}")
}

/**
 * Apps for keliver-treehouse-host's GuestLimitsAppTest, one per name: each asks for a frame when it starts and for another after
 * each frame, and does what its name says. They draw nothing.
 */
@OptIn(DelicateCoroutinesApi::class)
internal fun bindLimitsApps(zipline: Zipline) {
  // Set by a test's host in the new engine: main() runs while this module loads.
  if (js("typeof globalThis.loopsWhileItLoads !== 'undefined'")) loopForEver()
  if (js("typeof globalThis.printsWhileItLoads !== 'undefined'")) js("console.warn('loading')")
  val host = zipline.take<RoundTripDriver>("limitsHost")
  fun app(name: String, onFrame: (Int) -> Unit) = zipline.bind<AppService>("limits.$name", FramesApp(onFrame))

  app("wellBehaved") {}
  // The first frame is an honest one: the host has something to show, and may count the bundle as healthy.
  app("loopsAfterItsFirstFrame") { if (it == 2) loopForEver() }
  app("fiveSecondFirstFrame") { if (it == 1) workFor(5_000) }
  app("loopsInATimer") { if (it == 1) setTimeout({ loopForEver() }, 1) }
  app("failsInATimer") { if (it == 1) setTimeout({ js("throw new Error('the timer failed')") }, 1) }
  app("growsAfterItsFirstFrame") { if (it == 2) growForEver() }
  app("growsInATimer") { if (it == 1) setTimeout({ growForEver() }, 1) }
  // The answer arrives after the call has suspended: its size alone, or what the guest makes of it, is too much.
  app("parsesALargeAnswer") {
    if (it == 1) GlobalScope.launch { kept.push(JSON.parse(host.run("objects"))) }
  }
  // The guest catches the engine's error, keeps what it has, and calls the host with nearly nothing left.
  app("callsTheHostWithNoMemoryLeft") {
    if (it == 1) {
      GlobalScope.launch {
        val text = "é".repeat(500_000)
        for (free in 0..12) {
          try {
            while (true) kept.push(js("new Uint8Array(262144)"))
          } catch (_: Throwable) {
          }
          repeat(free) { kept.pop() }
          try {
            host.run(text)
          } catch (_: Throwable) {
          }
        }
        kept.length = 0
        host.run("survived")
      }
    }
  }
  // With nothing left, not even for an error's message. The host cannot read the call, and nothing in the guest catches what that throws.
  app("failsWithNoMemoryLeft") {
    if (it == 2) {
      val text = "é".repeat(500_000)
      growUntilNothingFits()
      callHost(text)
    }
  }
  app("sendsWhatIsNoCall") { if (it == 2) callHost("not a call") }
  app("prints") {
    if (it == 1) {
      js("console.info('one')")
      js("console.error('two', new Error('boom'))")
    }
  }
  app("printsForEver") { if (it == 2) js("while (true) console.log('more')") }
  app("keepsLargeAnswers") {
    if (it == 1) GlobalScope.launch { while (true) kept.push(host.run("objects")) }
  }
  zipline.bind<AppService>("limits.hasFiles", FilesApp)
}

/** The library's own lifecycle, which answers for the files of the bundle. It draws nothing. */
private object FilesApp : AppService {
  override val appLifecycle: AppLifecycle = StandardAppLifecycle(NoWidgets, Json, widgetVersion = 0U)
}

@OptIn(RedwoodCodegenApi::class)
private object NoWidgets : ProtocolWidgetSystemFactory {
  override fun create(guestAdapter: GuestProtocolAdapter, mismatchHandler: ProtocolMismatchHandler): WidgetSystem<Unit> = error("not used")

  override fun <T : Modifier.Element> modifierTagAndSerializationStrategy(element: T): Pair<ModifierTag, SerializationStrategy<T>?> = error("not used")
}

private class FramesApp(private val onFrame: (Int) -> Unit) : AppService {
  override val appLifecycle: AppLifecycle = object : AppLifecycle {
    private lateinit var host: AppLifecycle.Host
    private var frames = 0

    override val guestProtocolVersion = RedwoodVersion("0.0.0")

    override fun start(host: AppLifecycle.Host) {
      this.host = host
      host.requestFrame()
    }

    override fun sendFrame(timeNanos: Long) {
      onFrame(++frames)
      host.requestFrame()
    }
  }
}
