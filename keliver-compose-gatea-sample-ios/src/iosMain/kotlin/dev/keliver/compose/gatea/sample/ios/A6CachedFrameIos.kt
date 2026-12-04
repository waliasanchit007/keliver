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
@file:OptIn(
  ExperimentalForeignApi::class,
  KeliverFrameFoldApi::class,
  ExperimentalKeliverBackApi::class,
)

package dev.keliver.compose.gatea.sample.ios

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asSkiaBitmap
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import app.cash.zipline.ZiplineManifest
import dev.keliver.compose.ExperimentalKeliverBackApi
import dev.keliver.compose.gatea.protocol.host.KeliverComposeGateAFrameRules as Rules
import dev.keliver.compose.gatea.protocol.host.KeliverComposeGateAHostProtocol
import dev.keliver.protocol.RedwoodVersion
import dev.keliver.treehouse.CompositeFrameTap
import dev.keliver.treehouse.FrameKey
import dev.keliver.treehouse.FrameObserver
import dev.keliver.treehouse.FrameRead
import dev.keliver.treehouse.FrameRecorder
import dev.keliver.treehouse.FrameRecorderListener
import dev.keliver.treehouse.FrameRelease
import dev.keliver.treehouse.FrameTap
import dev.keliver.treehouse.FrameWriteExecutor
import dev.keliver.treehouse.HiddenEntryPolicy
import dev.keliver.treehouse.KeliverFrameFoldApi
import dev.keliver.treehouse.LateHostedWidgets
import dev.keliver.treehouse.RecordingFrameTap
import dev.keliver.treehouse.RecordingRules
import dev.keliver.treehouse.RetainedNavigation
import dev.keliver.treehouse.StateSnapshot
import dev.keliver.treehouse.StoredFrame
import dev.keliver.treehouse.composeui.CachedFrameContent
import dev.keliver.treehouse.composeui.FrameHandOff
import dev.keliver.treehouse.composeui.HandOffReason
import dev.keliver.treehouse.composeui.readCachedFrameResult
import dev.keliver.treehouse.iosFrameStore
import dev.keliver.widget.WidgetSystem
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.toKString
import kotlinx.cinterop.useContents
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import okio.ByteString.Companion.encodeUtf8
import okio.FileSystem
import okio.Path.Companion.toPath
import org.jetbrains.skia.EncodedImageFormat
import org.jetbrains.skia.Image
import platform.Foundation.NSDocumentDirectory
import platform.Foundation.NSLocale
import platform.Foundation.NSSearchPathForDirectoriesInDomains
import platform.Foundation.NSTimeZone
import platform.Foundation.NSUserDefaults
import platform.Foundation.NSUserDomainMask
import platform.Foundation.currentLocale
import platform.Foundation.localTimeZone
import platform.Foundation.localeIdentifier
import platform.QuartzCore.CACurrentMediaTime
import platform.UIKit.UIApplication
import platform.UIKit.UIApplicationState
import platform.UIKit.UIScreen
import platform.UIKit.UIUserInterfaceStyle
import platform.posix.getenv

/**
 * NF5 A6's iOS simulator arm (gate A-8; docs/nf5-a6/README.md): launch mode `cachedframe`
 * (`simctl launch <udid> dev.keliver.gateb cachedframe <sample> <manifest URL> [session]`). The
 * same pieces as the Android bench's arm (sample/host-android's A6CachedFrame.kt), on iOS: the frame
 * read from [iosFrameStore] before the first composition, [FrameHandOff] drawing it with
 * [CachedFrameContent] over the live guest (composed beneath, hidden), and the live content's
 * [FrameRecorder] storing the next launch's frame. The app declares `keliver.cachedFrame@1`, so the
 * sample guest puts its sample under the marker, ready at once. Start mode `cache-first` (2.8).
 *
 * The session is the fourth argument (default `bench-user`; `-` signed out; a new one each launch
 * makes every launch frameless: gate A-4's arm). One line per launch when it has settled (1.5 s
 * after the swap, or after the first content without a frame; 8 s at most), all times in ms from
 * main() as the app's `first-frame` line, each the start of the second frame after the composition
 * that showed it (so that frame was drawn):
 *
 * `GATEB a6 result frame=hit|miss:<reason> frameDrawn=<ms|-> tookOver=<ms|-> handOff=<reason|->
 *  rec=<written:N|skipped:reason|-> readMs=<x> openMs=<y> draws=<runs> px=<...|->`
 *
 * `draws` classes every frame from the first composition (`N` nothing, `F` the frame, `D` the
 * guest's tree after a `Ready` swap, `L` after any other) as the Android arm's, run-length encoded
 * (`<state>@<ms>x<count>`). With `GATEB_A5PX=1` (SIMCTL_CHILD_GATEB_A5PX) the content is recorded
 * into a layer and the frame's and the live tree's images two frames after each are compared
 * (`px=differing=<n>`), both kept as PNGs in Documents.
 */
internal class A6CachedFrameIos(private val launch: LaunchArguments) {
  private val store = iosFrameStore()
  private val defaults = NSUserDefaults.standardUserDefaults
  private val session: String? = (launch.session ?: "bench-user").takeUnless { it == "-" }
  private val configuration: String = configurationOf()
  private val pixels: Boolean = getenv("GATEB_A5PX")?.toKString() == "1"
  private val writerScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
  private val mainScope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

  private var frame: StoredFrame? = null
  private var frameRelease: FrameRelease? = null
  private var loadedRelease: FrameRelease? = null
  private var handOff: FrameHandOff? = null
  private val notes = LinkedHashMap<String, String>()

  private var frameComposed by mutableStateOf(false)
  private var tookOverComposed by mutableStateOf(false)
  private var frameDrawnMs: Long? = null
  private var tookOverMs: Long? = null
  private var tookOverAt = 0.0
  private var firstContentAt = 0.0
  private var reported = false
  private val draws = StringBuilder()
  private var lastState = ' '
  private var runStart = 0L
  private var runCount = 0

  private val late = LateHostedWidgets()

  private val recorder = FrameRecorder(
    rules = rules(),
    store = store,
    cacheName = CACHE,
    key = { key(loadedRelease ?: recordedRelease() ?: FrameRelease(0, "", "")) },
    widgets = late,
    entryPolicy = HiddenEntryPolicy.NothingHidden,
    navigation = RetainedNavigation.NeverNavigated,
    contentVisible = { UIApplication.sharedApplication.applicationState != UIApplicationState.UIApplicationStateBackground },
    writer = FrameWriteExecutor { task -> writerScope.launch { task() } },
    // Called from the writer's thread or the main one: the note is made on the main thread.
    listener = object : FrameRecorderListener {
      override fun written(bytes: Int) {
        mainScope.launch { note("rec", "written:$bytes") }
      }

      override fun writeSkipped(reason: String) {
        mainScope.launch { note("rec", "skipped:$reason") }
      }
    },
  )

  private val recordingTap = RecordingFrameTap(recorder, late)

  /** Before the first composition, on the main thread: opens the store and reads the frame (A-6). */
  fun start() {
    val opened = CACurrentMediaTime()
    store.session(session)
    note("openMs", millis(CACurrentMediaTime() - opened))
    val release = recordedRelease()
    if (release == null) {
      note("frame", "miss:NoRelease")
      return
    }
    val began = CACurrentMediaTime()
    val read = readCachedFrameResult(store, CACHE, key(release), StateSnapshot.Id(null))
    note("readMs", millis(CACurrentMediaTime() - began))
    when (read) {
      is FrameRead.Hit -> {
        frame = read.frame
        frameRelease = release
        note("frame", "hit")
      }
      is FrameRead.Miss -> note("frame", "miss:${read.reason}")
      null -> note("frame", "miss:Restored")
    }
  }

  /** codeLoadSuccess (any thread): the loaded release, recorded for the next launch; a mismatch ends the frame (2.8). */
  fun codeLoaded(manifest: ZiplineManifest) {
    val release = releaseOf(manifest)
    mainScope.launch {
      loadedRelease = release
      defaults.setObject(release.manifestSha256, forKey = "a6.release.manifest")
      defaults.setObject(release.moduleDigest, forKey = "a6.release.modules")
      defaults.synchronize()
      val expected = frameRelease ?: return@launch
      if (release != expected) {
        note("codeLoad", "releaseMismatch")
        handOff?.releaseMismatch()
      }
    }
  }

  // The app's whole screen, not a reusable component: it fills the window as the screen it replaces.
  // `live` is composed in either branch: only one is ever composed in a process, no slot state is lost.
  @Suppress("ktlint:compose:modifier-missing-check", "ktlint:compose:content-slot-reused")
  @Composable
  fun Host(
    frameWidgets: WidgetSystem<@Composable (Modifier) -> Unit>,
    live: @Composable (backEnabled: Boolean, observer: FrameObserver, tap: FrameTap) -> Unit,
  ) {
    Probe()
    val stored = frame
    if (stored == null) {
      live(true, recorder, recordingTap)
      return
    }
    val state = remember {
      FrameHandOff(
        nowMillis = { (CACurrentMediaTime() * 1000).toLong() },
        onHandOff = { reason ->
          note("handOff", reason.name)
          if (reason == HandOffReason.NoMarker || reason == HandOffReason.ReleaseMismatch) {
            writerScope.launch { store.clearRoute(CACHE, launch.sample) }
          }
        },
      ).also { handOff = it }
    }
    val tap = remember(state) { CompositeFrameTap(recordingTap, state) }
    val layer = if (pixels) rememberGraphicsLayer() else null
    val recording = if (layer != null) {
      Modifier.drawWithContent {
        layer.record { this@drawWithContent.drawContent() }
        drawLayer(layer)
      }
    } else {
      Modifier
    }
    FrameHandOff(
      state = state,
      frame = {
        CachedFrameContent(
          frame = stored,
          widgetSystem = frameWidgets,
          hostProtocolFactory = KeliverComposeGateAHostProtocol.Factory,
          guestVersion = GUEST_VERSION,
          modifier = Modifier.fillMaxSize(),
          handOff = state,
        )
        SideEffect { frameComposed = true }
      },
      live = { backEnabled -> live(backEnabled, recorder, tap) },
      modifier = Modifier.fillMaxSize().then(recording),
    )
    if (!state.isFrameUp) SideEffect { tookOverComposed = true }
    LaunchedEffect(frameComposed) {
      if (!frameComposed) return@LaunchedEffect
      withFrameNanos {}
      withFrameNanos {}
      frameDrawnMs = elapsedMs()
    }
    LaunchedEffect(tookOverComposed) {
      if (!tookOverComposed) return@LaunchedEffect
      withFrameNanos {}
      withFrameNanos {}
      tookOverMs = elapsedMs()
      tookOverAt = CACurrentMediaTime()
    }
    if (layer != null) SwapPixels(layer, state)
  }

  /** Classes every frame until the launch settles, then logs the result line. */
  @Composable
  private fun Probe() {
    LaunchedEffect(Unit) {
      while (!reported) {
        withFrameNanos {}
        // The live guest's first content composed (the app's probe on its root Column).
        if (contentArrived && firstContentAt == 0.0) firstContentAt = CACurrentMediaTime()
        add(drawState(), elapsedMs())
        val now = CACurrentMediaTime()
        val settledAfter = if (frame != null) tookOverAt else firstContentAt
        val waitingForPixels = pixels && frame != null && "px" !in notes
        if ((settledAfter != 0.0 && now - settledAfter >= 1.5 && !waitingForPixels) || now - startedAt >= 8.0) report()
      }
    }
  }

  private fun drawState(): Char {
    val state = handOff ?: return if (firstContentAt != 0.0) 'D' else 'L'
    return when {
      state.isFrameUp -> if (frameComposed) 'F' else 'N'
      state.reason == HandOffReason.Ready -> 'D'
      else -> 'L'
    }
  }

  private fun add(state: Char, atMs: Long) {
    if (state == lastState) {
      runCount++
      return
    }
    flushRun()
    lastState = state
    runStart = atMs
    runCount = 1
  }

  private fun flushRun() {
    if (runCount == 0) return
    if (draws.isNotEmpty()) draws.append(',')
    draws.append(lastState).append('@').append(runStart).append('x').append(runCount)
  }

  private fun report() {
    reported = true
    flushRun()
    runCount = 0
    val line = buildString {
      append("a6 result frame=").append(notes["frame"] ?: "-")
      append(" frameDrawn=").append(frameDrawnMs ?: "-")
      append(" tookOver=").append(tookOverMs ?: "-")
      append(" handOff=").append(notes["handOff"] ?: "-")
      append(" rec=").append(notes["rec"] ?: "-")
      append(" readMs=").append(notes["readMs"] ?: "-")
      append(" openMs=").append(notes["openMs"] ?: "-")
      append(" draws=").append(draws.ifEmpty { "-" })
      append(" px=").append(notes["px"] ?: "-")
      notes["codeLoad"]?.let { append(" codeLoad=").append(it) }
    }
    log(line)
  }

  @Composable
  private fun SwapPixels(layer: GraphicsLayer, state: FrameHandOff) {
    var before by remember { mutableStateOf<ImageBitmap?>(null) }
    LaunchedEffect(frameComposed) {
      if (!frameComposed) return@LaunchedEffect
      withFrameNanos {}
      withFrameNanos {}
      if (state.isFrameUp) before = layer.toImageBitmap()
    }
    LaunchedEffect(tookOverComposed) {
      if (!tookOverComposed) return@LaunchedEffect
      withFrameNanos {}
      withFrameNanos {}
      val after = layer.toImageBitmap()
      val first = before
      if (first == null) {
        note("px", "missed:frame")
        return@LaunchedEffect
      }
      // Give the main thread back before the comparison (a few million pixels).
      delay(1)
      note("px", comparePixels(first, after))
    }
  }

  private fun comparePixels(a: ImageBitmap, b: ImageBitmap): String {
    save(a, "a5-frame.png")
    save(b, "a5-live.png")
    if (a.width != b.width || a.height != b.height) return "size:${a.width}x${a.height}/${b.width}x${b.height}"
    val pa = a.asSkiaBitmap().readPixels() ?: return "unreadable"
    val pb = b.asSkiaBitmap().readPixels() ?: return "unreadable"
    var differing = 0
    var i = 0
    while (i + 3 < pa.size && i + 3 < pb.size) {
      if (pa[i] != pb[i] || pa[i + 1] != pb[i + 1] || pa[i + 2] != pb[i + 2] || pa[i + 3] != pb[i + 3]) differing++
      i += 4
    }
    return "differing=$differing;of=${a.width}x${a.height}"
  }

  private fun save(image: ImageBitmap, name: String) {
    val png = Image.makeFromBitmap(image.asSkiaBitmap()).encodeToData(EncodedImageFormat.PNG)?.bytes ?: return
    val documents = NSSearchPathForDirectoriesInDomains(NSDocumentDirectory, NSUserDomainMask, true).first() as String
    FileSystem.SYSTEM.write("$documents/$name".toPath()) { write(png) }
  }

  private fun note(name: String, value: String) {
    notes[name] = value
  }

  private fun recordedRelease(): FrameRelease? {
    val manifest = defaults.stringForKey("a6.release.manifest") ?: return null
    val modules = defaults.stringForKey("a6.release.modules") ?: return null
    return FrameRelease(1, manifest, modules)
  }

  private fun key(release: FrameRelease) = FrameKey(release, ENGINE, WIDGET_VERSION, SCHEMA_HASH, launch.sample, configuration, VARIANT)

  private companion object {
    const val CACHE = "gateb"

    // Bench constants for the key's engine, widget version and schema, as the Android arm's.
    const val ENGINE = "quickjs-keliver.2"
    const val WIDGET_VERSION = "1"
    const val SCHEMA_HASH = "gatea"
    const val VARIANT = "default"

    /** HostProtocolAdapter does not read it. */
    val GUEST_VERSION = RedwoodVersion("0.5.0")

    fun millis(seconds: Double): String = ((seconds * 10_000).toLong() / 10.0).toString()

    fun releaseOf(manifest: ZiplineManifest): FrameRelease {
      val modules = manifest.modules.entries.sortedBy { it.key }.joinToString("\n") { (id, module) -> "$id=${module.sha256.hex()}" }
      return FrameRelease(
        sequence = 1,
        manifestSha256 = manifest.encodeJson().encodeUtf8().sha256().hex(),
        moduleDigest = modules.encodeUtf8().sha256().hex(),
      )
    }

    /** The key's configuration on iOS (5.1): the screen in points, its scale, text size, locale, appearance, time zone. */
    fun configurationOf(): String {
      val screen = UIScreen.mainScreen
      val (w, h) = screen.bounds.useContents { size.width to size.height }
      val dark = screen.traitCollection.userInterfaceStyle == UIUserInterfaceStyle.UIUserInterfaceStyleDark
      return listOf(
        "w" to w.toInt().toString(),
        "h" to h.toInt().toString(),
        "scale" to screen.scale.toString(),
        "text" to UIApplication.sharedApplication.preferredContentSizeCategory.toString(),
        "locale" to NSLocale.currentLocale.localeIdentifier,
        "night" to if (dark) "yes" else "no",
        "timeZone" to NSTimeZone.localTimeZone.name,
      ).joinToString(";") { (k, v) -> "$k=$v" }
    }

    fun rules() = RecordingRules(
      replayableWidgets = Rules.replayableWidgets,
      replayableModifiers = Rules.replayableModifiers,
      scrollingWidgets = Rules.scrollingWidgets,
      scrollingModifiers = Rules.scrollingModifiers,
      blockingWidgetProperties = Rules.blockingWidgetProperties,
      blockingModifierProperties = Rules.blockingModifierProperties,
      textWidgetProperties = Rules.textWidgetProperties,
      textModifierProperties = Rules.textModifierProperties,
      neverCachedWidgetProperties = Rules.neverCachedWidgetProperties,
      neverCachedModifierProperties = Rules.neverCachedModifierProperties,
      urlWidgetProperties = Rules.urlWidgetProperties,
      urlModifierProperties = Rules.urlModifierProperties,
      positionKeyWidgetProperties = Rules.positionKeyWidgetProperties,
      positionKeyModifierProperties = Rules.positionKeyModifierProperties,
      knownWidgetProperties = Rules.knownWidgetProperties,
      knownModifierProperties = Rules.knownModifierProperties,
      textPathWidgetProperties = Rules.textPathWidgetProperties,
      textPathModifierProperties = Rules.textPathModifierProperties,
      reportEvents = Rules.reportEvents,
    )
  }
}
