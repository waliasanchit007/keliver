/*
 * Copyright (C) 2026 Keliver contributors.
 * Licensed under the Apache License, Version 2.0.
 */
@file:OptIn(KeliverFrameFoldApi::class, ExperimentalKeliverBackApi::class)

package dev.keliver.sample.host.threeway

import android.content.Context
import android.content.SharedPreferences
import android.content.res.Configuration
import android.graphics.Bitmap
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.os.Trace
import android.text.format.DateFormat
import android.view.View
import android.view.ViewTreeObserver
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.unit.IntSize
import androidx.lifecycle.Lifecycle
import app.cash.zipline.ZiplineManifest
import dev.keliver.compose.ExperimentalKeliverBackApi
import dev.keliver.compose.root.protocol.host.KeliverComposeFrameRules as Rules
import dev.keliver.compose.root.protocol.host.KeliverComposeHostProtocol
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
import dev.keliver.treehouse.androidFrameStore
import dev.keliver.treehouse.composeui.CachedFrameContent
import dev.keliver.treehouse.composeui.FrameHandOff
import dev.keliver.treehouse.composeui.HandOffReason
import dev.keliver.treehouse.composeui.readCachedFrameResult
import dev.keliver.widget.WidgetSystem
import java.io.File
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.Executors
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Request
import okio.ByteString.Companion.encodeUtf8

/**
 * NF5 A6 (docs/nf5-a6/README.md; docs/SHOW_BEFORE_COMPUTE.md section 7, "(A) Cold start"): the
 * three-way bench's cached-first-frame arm, `-e form guest -e x cachedframe`. Benchmark only.
 *
 * It wires what A3 to A5 built the way a production host would: the list's frame is read from
 * [androidFrameStore] in onCreate, on the main thread (gate A-6 times it); [FrameHandOff] draws it with
 * [CachedFrameContent] over the live guest, which is composed beneath, hidden; the live content's
 * [FrameRecorder] (the generated rules of the product groups) stores the next start's frame at its `ready`
 * edge. The guest's list carries `Modifier.cachedFrame` (`ready` once its first data is in) because
 * the app declares `keliver.cachedFrame@1` (ThreewayPrestart.kt). The list has no images, so the frame
 * is replayed through the activity's own widget system (a production host gives it one whose image
 * loader reads only the disk cache).
 *
 * **The two marks** (the cold line, ms from the process start, as every mark there):
 * - `frameDrawn`: the start of the window draw that drew the stored frame (an `OnDrawListener`, read
 *   as the bench's `drawn` is), and `frameFrameEnd`, that frame's main-thread end (as `dataFrameEnd`);
 * - `tookOver`: the start of the window draw of the swap (the guest's tree shown, the frame gone),
 *   and `tookOverFrameEnd`.
 * Without a frame the first content is the guest's own (`dataDrawn`, as today).
 *
 * **When the frame may show** (2.8): `cachedframe` alone is `cache-first`: at once. With `parallel`,
 * after the lookup: a GET to the fixture's `/lookup` (LocalFixture), sent in onCreate while the code
 * loads; a 200 confirms the cached release (SHOW_CACHED), a failure shows it too. `throttle` gives
 * that lookup the 3G model ([A6Keys.lookupDelayMillis]: 300 ms RTT, 1.6 Mbit/s, three setup round
 * trips, a 2,048-byte index; `--ei a6rtt`, `a6kbps`, `a6setup`, `a6bytes` change them), and
 * `--es a6lookupUrl <url>` sends the lookup to a real server instead.
 *
 * **The key** (5.1): the release recorded at the last `codeLoadSuccess` (with `commit()`, as H0's
 * lastGood), bench constants for the engine, widget version and schema, `--es a6route` (default
 * `list`), the configuration ([A6Keys.configuration]), and the session `--es a6session` (default
 * `bench-user`; `-` is signed out). `--es a6release <tag>` stands for a new release (the loaded and
 * the recorded identity both change). A miss logs which key fields differ from the last frame this
 * app wrote (`keyDiff`; gate A-7). The configuration override for A-7 is [A6Config].
 *
 * **A-5.** Every window draw from onCreate is classed `N` (nothing of the screen), `F` (the frame),
 * `D` (the guest's tree with its data) or `L` (the guest's tree without it, or, in a launch without a
 * frame, the window before the guest's data), logged as the cold line's `draws` until 1.5 s after the
 * swap. THAT TRACE IS FROM THE HAND-OFF'S STATE, NOT FROM WHAT WAS DRAWN: it cannot fail on a `Ready`
 * swap and is only reported. A-5 is judged on `a5px` ([FrameCapture]): every frame's pixels from the
 * frame's first draw to the settled screen, which must all be the settled screen's; the first, the
 * settled and the first bad image are kept (`a5-<launch>-frame.png`, `-live.png`, `-bad.png`).
 */
internal class A6CachedFrame(
  private val activity: ComponentActivity,
  private val experiments: Set<String>,
  private val trace: Boolean,
) {
  private val intent = activity.intent
  private val main = Handler(Looper.getMainLooper())
  private val prefs: SharedPreferences = activity.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
  private val io = Executors.newSingleThreadExecutor { r -> Thread(r, "a6-io").apply { isDaemon = true } }

  private val parallel: Boolean = "parallel" in experiments || "throttle" in experiments
  private val throttle: Boolean = "throttle" in experiments
  private val pixels: Boolean = "a5px" in experiments

  /**
   * A6b's ordering arms. `loadfirst`: the activity starts the guest's code load BEFORE this class's
   * `start()` (ThreewayActivity.onCreate), and the frame's composition waits for `codeLoadStart` (as
   * `parallel` waits for the lookup). `ioread`: the store's open and read run on `a6-io`, and the frame
   * composes when the read lands. `prestart` (NF4) needs nothing here: the load starts in bindApplication.
   */
  private val loadFirst: Boolean = "loadfirst" in experiments
  private val ioRead: Boolean = "ioread" in experiments
  private val prestart: Boolean = "prestart" in experiments

  /** Main-thread time of [block] as `n_<name>Ms` (A-6 accounts for every main-thread cost of the arm). */
  private inline fun <T> timedMain(name: String, block: () -> T): T {
    val began = SystemClock.elapsedRealtimeNanos()
    return block().also { ColdStart.mainThreadNanos(name, SystemClock.elapsedRealtimeNanos() - began) }
  }

  /**
   * A-5's self-check (`--es a6fault emptyswap`, with `a5px`): the swap's frames after the first are
   * drawn empty for 60 ms, as a broken swap would. A-5 must then say NOT MET. Off in every arm.
   */
  private val fault: Boolean = pixels && intent.getStringExtra("a6fault") == "emptyswap"
  private val sessionId: String? = intent.getStringExtra("a6session").let { if (it == "-") null else it ?: "bench-user" }
  private val route: String = intent.getStringExtra("a6route") ?: "list"
  private val releaseTag: String = intent.getStringExtra("a6release").orEmpty()

  /** Part of A-6 (a production host pays it too): the store's construction, on the main thread. */
  private val store = SystemClock.elapsedRealtimeNanos().let { began ->
    androidFrameStore(activity.applicationContext).also {
      ColdStart.mainThreadNanos("frameStoreInit", SystemClock.elapsedRealtimeNanos() - began)
    }
  }

  /** Only for the key-diff log (a miss, A-7) and the recorder's record of it; the store has its own. Not on a hit's path. */
  private val hostBuild: String by lazy { hostBuild(activity) }
  private val configuration: String = timedMain("a6Config") { configurationOf(activity) }

  /** The stored frame, read in [start] (or, `ioread`, when the read lands); null for none. */
  private var frame by mutableStateOf<StoredFrame?>(null)
  private var frameRelease: FrameRelease? = null

  /** `ioread`: the read has landed on the main thread (a miss then discards the hand-off). */
  private var readDone by mutableStateOf(false)

  /** The release the guest's code loaded (codeLoadSuccess), with [releaseTag]; the recorder writes under it. */
  @Volatile private var loadedRelease: FrameRelease? = null

  /** Under `parallel`: false until the lookup confirmed the cached release (or failed). */
  private var frameAllowed by mutableStateOf(true)

  private var handOff: FrameHandOff? = null
  private var frameComposed by mutableStateOf(false)
  private var tookOverComposed by mutableStateOf(false)
  private var dataInTree = false
  private var startedAt = 0L
  private var tookOverEndAt = 0L

  /** When the window's first draw of the frame (`F`) started (0 = none yet): where the pixel capture begins. */
  @Volatile private var firstFDrawAt = 0L
  @Volatile private var pixelsDone = false
  private val draws = A6Keys.DrawSequence()
  private var drawListener: ViewTreeObserver.OnDrawListener? = null
  private var pending: (() -> Unit)? = null

  /** The key fields the recorder last asked for (main thread), saved when that frame is written. */
  @Volatile private var askedFields: Map<String, String> = emptyMap()

  private val late = LateHostedWidgets()

  private val recorder: FrameRecorder = timedMain("a6Recorder") { FrameRecorder(
    rules = rules(),
    store = store,
    cacheName = CACHE,
    key = { recordingKey() },
    widgets = late,
    entryPolicy = HiddenEntryPolicy.NothingHidden,
    navigation = RetainedNavigation.NeverNavigated,
    // On screen to the user, not "not under the frame": the live tree beneath records too (2.3).
    contentVisible = { activity.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED) },
    writer = FrameWriteExecutor { task -> io.execute { task() } },
    listener = object : FrameRecorderListener {
      override fun written(bytes: Int) {
        ColdStart.note("rec", "written:$bytes")
        // The writer's thread: what the next start compares a miss with (A-7).
        prefs.edit().putString("lastKey", A6Keys.encode(askedFields)).commit()
      }

      override fun writeSkipped(reason: String) {
        ColdStart.note("rec", "skipped:$reason")
      }
    },
  ) }

  private val recordingTap = RecordingFrameTap(recorder, late)

  /** onCreate, main thread, before the content is set: opens the store and reads the frame (A-6). */
  fun start() {
    val startedNanos = SystemClock.elapsedRealtimeNanos()
    startedAt = SystemClock.uptimeMillis()
    ColdStart.mark("a6Start")
    val base = if (throttle) "parallel-throttled" else if (parallel) "parallel" else "cache-first"
    ColdStart.note("startMode", base + (if (prestart) "+prestart" else "") + (if (loadFirst) "+loadfirst" else "") + (if (ioRead) "+ioread" else ""))
    ColdStart.note("cfg", configuration)
    intent.getStringExtra("a6case")?.let { ColdStart.note("case", it) }
    frameAllowed = !(parallel || loadFirst)
    if (loadFirst) {
      // The frame's composition waits for the code load to have started (the load itself was started by
      // the activity before this); the callback is on the Zipline thread or the main one.
      ThreewayListener.onCodeLoadStart = { main.post { frameAllowed = true } }
      if (ThreewayListener.codeLoadStarted) frameAllowed = true
    }
    if (fault) ColdStart.note("fault", "emptyswap")
    // The bench's second `getPackageInfo` (the key-diff's host build) off the main thread, before a miss needs it.
    io.execute { hostBuild }
    // The 3G model for the guest's own data (`throttleitems`): reported, not judged (A-2b's M5 variant).
    if ("throttleitems" in experiments) {
      val items = A6Keys.lookupDelayMillis(300, 1_600, 3, ITEMS_BYTES)
      LocalFixture.itemsDelayMillis = items
      ColdStart.note("itemsDelayMs", items.toString())
    }

    if (ioRead) {
      // The store's open and read off the main thread: the frame composes when the read lands.
      io.execute {
        val result = openAndRead(onMain = false)
        main.post { land(result) }
        keyDiff(result)
      }
    } else {
      val result = openAndRead(onMain = true)
      land(result)
      // Bench-only diagnostics (A-7's key diff), off the critical path: after the read, on the io thread.
      io.execute { keyDiff(result) }
    }
    if (parallel) startLookup()
    watchDraws()
    ColdStart.mainThreadNanos("a6Start", SystemClock.elapsedRealtimeNanos() - startedNanos)
  }

  /** What a read found: the frame (a hit), and the release its key used; [note] is the cold line's `frame`. */
  private class ReadResult(val frame: StoredFrame?, val release: FrameRelease?, val note: String)

  /**
   * The store's open (the session) and read (A-6). On the main thread (the default) the times are
   * `n_frameOpenMs`, `n_a6PrefsMs` and `n_frameReadMs`; on `a6-io` (`ioread`) they are `…IoMs`, off the
   * critical path, and the main thread pays only [land].
   */
  private fun openAndRead(onMain: Boolean): ReadResult {
    val s = if (onMain) "" else "Io"
    var began = SystemClock.elapsedRealtimeNanos()
    store.session(sessionId)
    ColdStart.mainThreadNanos("frameOpen$s", SystemClock.elapsedRealtimeNanos() - began)
    began = SystemClock.elapsedRealtimeNanos()
    val release = recordedRelease()
    ColdStart.mainThreadNanos("a6Prefs$s", SystemClock.elapsedRealtimeNanos() - began)
    if (release == null) return ReadResult(null, null, "miss:NoRelease")
    began = SystemClock.elapsedRealtimeNanos()
    val read = readCachedFrameResult(store, CACHE, key(release), StateSnapshot.Id(null))
    ColdStart.mainThreadNanos("frameRead$s", SystemClock.elapsedRealtimeNanos() - began)
    return when (read) {
      is FrameRead.Hit -> ReadResult(read.frame, release, "hit")
      is FrameRead.Miss -> ReadResult(null, release, "miss:${read.reason}")
      null -> ReadResult(null, release, "miss:Restored")
    }
  }

  /** Main thread: the read's outcome becomes the launch's (the frame composes from here). */
  private fun land(result: ReadResult) {
    ColdStart.note("frame", result.note)
    result.frame?.let {
      frameRelease = result.release
      ColdStart.note("frameContent", it.content.name.lowercase(Locale.US))
      ColdStart.note("frameChanges", it.snapshot.changes.size.toString())
    }
    frame = result.frame
    readDone = true
  }

  /** A-7's diagnostics: on a miss, which key fields differ from the last frame this app wrote. */
  private fun keyDiff(result: ReadResult) {
    if (result.frame != null) return
    val last = A6Keys.decode(prefs.getString("lastKey", null))
    val now = fields(result.release ?: FrameRelease(0, "", ""))
    ColdStart.note("keyDiff", if (last.isEmpty()) "noEarlierFrame" else A6Keys.diff(last, now).joinToString("|").ifEmpty { "none" })
  }

  /** The guest's list data is in its tree (the activity's `onContentInTree("data")`). */
  fun dataInTree() {
    dataInTree = true
  }

  /** From the Zipline thread: the loaded release is the frame's, or the frame goes (2.8). */
  fun codeLoaded(manifest: ZiplineManifest) {
    val raw = releaseOf(manifest)
    io.execute {
      // H0's lastGood: written with commit(), the next start's recorded identity.
      prefs.edit()
        .putLong("release.sequence", raw.sequence)
        .putString("release.manifest", raw.manifestSha256)
        .putString("release.modules", raw.moduleDigest)
        .commit()
    }
    val loaded = tagged(raw)
    loadedRelease = loaded
    main.post {
      // Under `ioread` frameRelease is set by `land`; a load that finished BEFORE the read landed would
      // skip this check. No arm can reach that (there is no `prestart,ioread`, and a cold code load
      // takes far longer than the read), so it is left unhandled on purpose.
      val expected = frameRelease ?: return@post
      if (loaded != expected) {
        ColdStart.note("codeLoad", "releaseMismatch")
        handOff?.releaseMismatch()
      }
    }
  }

  /**
   * The content: the frame over the live guest when there is one, else the live guest alone (A4b's 2c:
   * no hand-off without a frame). [live] composes `TreehouseContent` with the given back gate, observer
   * and tap.
   */
  @Composable
  fun Host(
    widgetSystem: WidgetSystem<@Composable (Modifier) -> Unit>,
    live: @Composable (backEnabled: Boolean, observer: FrameObserver, tap: FrameTap) -> Unit,
  ) {
    // Without `ioread` the read has landed: no frame, no hand-off (A4b's 2c). With it the structure is
    // the hand-off's from the first composition (the live tree beneath, so it is not rebuilt when the
    // read lands), and a miss ends the hand-off at once (`discarded`).
    if (frame == null && !ioRead) {
      live(true, recorder, recordingTap)
      return
    }
    val state = remember {
      FrameHandOff(nowMillis = { SystemClock.uptimeMillis() }, onHandOff = ::onHandOff).also { handOff = it }
    }
    val tap = remember(state) { CompositeFrameTap(recordingTap, state) }
    val layer = if (pixels) rememberGraphicsLayer() else null
    var faultOn by remember { mutableStateOf(false) }
    val recording = if (layer != null) {
      Modifier.drawWithContent {
        layer.record { if (faultOn) drawRect(Color.White) else this@drawWithContent.drawContent() }
        drawLayer(layer)
      }
    } else {
      Modifier
    }
    FrameHandOff(
      state = state,
      frame = {
        val stored = frame
        if (stored != null && frameAllowed) {
          // A-6: from here to the frame's composition applied: the frame's prepare (decode and apply) and its first composition.
          val composeBegan = remember { SystemClock.elapsedRealtimeNanos() }
          CachedFrameContent(
            frame = stored,
            widgetSystem = widgetSystem,
            hostProtocolFactory = KeliverComposeHostProtocol.Factory,
            guestVersion = GUEST_VERSION,
            modifier = Modifier.fillMaxSize(),
            handOff = state,
          )
          SideEffect {
            if (!frameComposed) {
              frameComposed = true
              ColdStart.mainThreadNanos("frameCompose", SystemClock.elapsedRealtimeNanos() - composeBegan)
              markNextDraw("frameDrawn", "frameFrameEnd")
            }
          }
        }
      },
      live = { backEnabled -> live(backEnabled, recorder, tap) },
      modifier = Modifier.fillMaxSize().then(recording),
    )
    // `ioread`: a miss (no frame) ends the hand-off at once, so the live tree shows as it does without one.
    if (ioRead) LaunchedEffect(readDone) { if (readDone && frame == null) state.discarded() }
    if (!state.isFrameUp && frame != null) {
      SideEffect {
        if (!tookOverComposed) {
          tookOverComposed = true
          markNextDraw("tookOver", "tookOverFrameEnd")
        }
      }
    }
    if (layer != null) FrameCapture(layer)
    if (fault) {
      LaunchedEffect(state) {
        snapshotFlow { state.isFrameUp }.first { !it }
        withFrameNanos { } // the swap's own first draw stays real; the ones after it are the fault
        faultOn = true
        delay(60)
        faultOn = false
      }
    }
  }

  /**
   * Runs [block] (the activity's cold line) once this launch has settled: 1.5 s after it is called
   * (the draw trace's tail, and the recorder's write), and, with a frame, not before 1.5 s after the
   * swap (and `a5px`'s images); never later than 8 s after onCreate.
   */
  fun whenSettled(block: () -> Unit) {
    pending = block
    main.postDelayed(::trySettle, DRAW_TRACE_TAIL_MILLIS)
  }

  private fun trySettle() {
    if (pending == null) return
    val now = SystemClock.uptimeMillis()
    val capped = now - startedAt >= SETTLE_LIMIT_MILLIS
    val waiting = when {
      capped -> false
      handOff?.isFrameUp == true -> true
      tookOverEndAt != 0L && now - tookOverEndAt < DRAW_TRACE_TAIL_MILLIS -> true
      pixels && frame != null && !pixelsDone -> true
      else -> false
    }
    if (waiting) {
      main.postDelayed(::trySettle, 100)
      return
    }
    val block = pending ?: return
    pending = null
    stopWatchingDraws()
    ColdStart.note("draws", draws.encode(ColdStart.processStartEpochMillis()))
    if (capped) ColdStart.note("settle", "capped")
    block()
  }

  private fun onHandOff(reason: HandOffReason) {
    ColdStart.note("handOff", reason.name)
    ColdStart.mark("handOffAt")
    if (reason == HandOffReason.NoMarker || reason == HandOffReason.ReleaseMismatch) {
      // 2.7: the frame is deleted.
      io.execute { store.clearRoute(CACHE, route) }
    }
  }

  private fun markNextDraw(name: String, endName: String) {
    val decor = activity.window.decorView
    val listener = object : ViewTreeObserver.OnDrawListener {
      var fired = false
      override fun onDraw() {
        if (fired) return
        fired = true
        ColdStart.mark(name)
        if (trace) {
          Trace.beginSection("a6:$name")
          Trace.endSection()
        }
        main.postAtFrontOfQueue {
          ColdStart.mark(endName)
          if (endName == "tookOverFrameEnd") tookOverEndAt = SystemClock.uptimeMillis()
        }
        // A draw listener cannot remove itself during onDraw.
        main.post { decor.viewTreeObserver.removeOnDrawListener(this) }
      }
    }
    decor.viewTreeObserver.addOnDrawListener(listener)
    decor.invalidate()
  }

  /** A-5: classes every window draw (main thread, in the draw) until the launch settles. */
  private fun watchDraws() {
    val decor: View = activity.window.decorView
    val listener = ViewTreeObserver.OnDrawListener {
      val state = drawState()
      // The pixel capture starts at the first draw of the FRAME (not when `frameComposed` flips: a frame
      // composed in a later recomposition draws after an earlier, empty draw, and the layer's size and
      // content then differ from the frame's own).
      if (state == 'F' && firstFDrawAt == 0L) firstFDrawAt = SystemClock.uptimeMillis()
      draws.add(state, System.currentTimeMillis())
    }
    drawListener = listener
    decor.viewTreeObserver.addOnDrawListener(listener)
  }

  private fun drawState(): Char {
    val state = handOff
    return when {
      // No frame this launch: the guest's tree, with or without its data.
      state == null -> if (dataInTree) 'D' else 'L'
      // The frame is on top: it is drawn, or (parallel, before the lookup) nothing is.
      state.isFrameUp -> if (frameComposed && frameAllowed) 'F' else 'N'
      // Swapped. A `Ready` swap came with the list's data (its marker is ready once the data is in);
      // the main-thread message that reports the data in the tree can come one message later.
      state.reason == HandOffReason.Ready || dataInTree -> 'D'
      else -> 'L'
    }
  }

  private fun stopWatchingDraws() {
    val listener = drawListener ?: return
    drawListener = null
    activity.window.decorView.viewTreeObserver.removeOnDrawListener(listener)
  }

  /**
   * A-5's pixels (`a5px`), every frame: from the frame's first draw until the launch settles, the
   * screen as the window's content drew it (the layer the content records into), once per frame, each
   * reduced to a hash. The LAST image is the settled live screen; a frame that is not that image is
   * `bad`: the frame is the live list's pixels, so the first frame, every frame of the swap and every
   * frame after must be identical to it. (The layer's image lags the draw by one frame, and no frame
   * is skipped: each iteration waits for the next frame.) The cost is on the main thread, in this arm
   * only: its timings are not read. The first, the settled and the first bad image are kept as PNG.
   */
  @Composable
  private fun FrameCapture(layer: GraphicsLayer) {
    LaunchedEffect(Unit) {
      val hashes = ArrayList<Int>()
      val postSwap = ArrayList<Boolean>()
      var firstPixels: IntArray? = null
      var lastPixels: IntArray? = null
      var firstBad: Bitmap? = null
      var first: Bitmap? = null
      var last: Bitmap? = null
      var size0 = ""
      var ink0 = 0
      var state0 = ' '
      var sizeChanged = false
      var sizeChangeAt = -1
      var sizeChangePost = false
      // The image read in this iteration is the PREVIOUS frame's draw, so it is labelled with the
      // hand-off state sampled one iteration ago.
      var postOfThisImage = false
      var sampledPost = false
      while (true) {
        withFrameNanos { }
        postOfThisImage = sampledPost
        sampledPost = handOff?.isFrameUp == false
        val now = SystemClock.uptimeMillis()
        if (now - startedAt >= SETTLE_LIMIT_MILLIS) break
        if (tookOverEndAt != 0L && now - tookOverEndAt >= DRAW_TRACE_TAIL_MILLIS) break
        // From the first draw of the frame (the draw listener), and only once the layer has content.
        if (firstFDrawAt == 0L || layer.size == IntSize.Zero) continue
        // A hardware bitmap cannot be read; a software copy can.
        val bitmap = layer.toImageBitmap().asAndroidBitmap().copy(Bitmap.Config.ARGB_8888, false) ?: continue
        val px = IntArray(bitmap.width * bitmap.height).also { bitmap.getPixels(it, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height) }
        val size = "${bitmap.width}x${bitmap.height}"
        if (firstPixels == null) {
          firstPixels = px
          first = bitmap
          // Evidence for a result that cannot be compared: the first image's size, ink and the draw state.
          size0 = size
          ink0 = px.count { it != WHITE }
          state0 = drawState()
        }
        // A size change after the first draw of the frame is a BAD frame, never a missed launch.
        if (size != size0 && !sizeChanged) {
          sizeChanged = true
          // Where it happened: the frame index and whether the swap had happened (the `post` flag).
          sizeChangeAt = hashes.size
          sizeChangePost = postOfThisImage
          // The evidence image, whether the change came before or after the swap.
          if (firstBad == null) firstBad = bitmap
        }
        hashes.add(java.util.Arrays.hashCode(px))
        postSwap.add(postOfThisImage)
        lastPixels = px
        last = bitmap
        // Keep the first image that is not the first image's own: a candidate for the first bad one.
        if (firstBad == null && hashes.size > 1 && hashes.last() != hashes.first() && postSwap.last()) firstBad = bitmap
      }
      val a = firstPixels
      val b = lastPixels
      val lastImage = last
      if (a == null || b == null || lastImage == null) {
        // No image at all (the frame was never drawn, or the layer stayed empty): nothing to compare.
        ColdStart.note("a5px", "missed:frames=${hashes.size};firstF=${if (firstFDrawAt == 0L) "never" else "drawn"}")
        pixelsDone = true
        return@LaunchedEffect
      }
      val settled = hashes.last()
      // Images of another size hash differently, so a size change counts here already; it is also forced
      // to at least 1 bad frame, and `differing=size` (first and last cannot be compared pixel by pixel).
      val bad = maxOf(hashes.indices.count { hashes[it] != settled }, if (sizeChanged) 1 else 0)
      val firstBadIndex = hashes.indices.firstOrNull { hashes[it] != settled } ?: -1
      val post = postSwap.count { it }
      val ink = "$ink0/${b.count { it != WHITE }}"
      val sizeN = "${lastImage.width}x${lastImage.height}"
      val diff = if (a.size != b.size) "differing=size" else A6Keys.pixelDiff(a, b, lastImage.width)
      val result = "$diff;frames=${hashes.size};post=$post;bad=$bad;firstBad=$firstBadIndex;ink=$ink;of=$sizeN;" +
        "size0=$size0;state0=$state0;firstFms=${firstFDrawAt - startedAt};sizeChanged=$sizeChanged;" +
        "sizeChangeAt=$sizeChangeAt;sizeChangePost=$sizeChangePost"
      // The fault launch's images have their own prefix: they never mix with cf-a5's.
      // A6b's a5b stage passes `--es a6arm <arm>`: its images are named per arm (a5-<arm>-<uptime>).
      val armTag = intent.getStringExtra("a6arm")?.let { "-$it" }.orEmpty()
      val name = "${if (fault) "a5f" else "a5"}$armTag-${SystemClock.uptimeMillis()}"
      val dir = activity.getExternalFilesDir(null)
      val frameImage = first
      val badImage = firstBad
      io.execute {
        if (dir != null) {
          for ((suffix, image) in listOf("frame" to frameImage, "live" to lastImage, "bad" to badImage)) {
            if (image != null) File(dir, "$name-$suffix.png").outputStream().use { image.compress(Bitmap.CompressFormat.PNG, 100, it) }
          }
        }
        ColdStart.note("a5px", "$result;png=$name")
        pixelsDone = true
      }
    }
  }

  private fun startLookup() {
    ColdStart.mark("lookupStart")
    val custom = intent.getStringExtra("a6lookupUrl")
    val bytes = intent.getIntExtra("a6bytes", 2_048)
    val url = custom ?: ThreewayHttp.apiBase.toHttpUrl().newBuilder().addPathSegment("lookup").apply {
      addQueryParameter("bytes", bytes.toString())
      if (throttle) {
        val rtt = intent.getIntExtra("a6rtt", 300)
        val kbps = intent.getIntExtra("a6kbps", 1_600)
        val setup = intent.getIntExtra("a6setup", 3)
        val delayMs = A6Keys.lookupDelayMillis(rtt, kbps, setup, bytes)
        addQueryParameter("delay", delayMs.toString())
        // A-2b's validity (analyse.sh): lookupDone - lookupStart must be at least this, or the model did not apply.
        ColdStart.note("lookupDelayMs", delayMs.toString())
        ColdStart.note("lookupModel", "rtt=$rtt;kbps=$kbps;setup=$setup;bytes=$bytes")
      }
    }.build().toString()
    if (custom != null) ColdStart.note("lookupModel", "url")
    io.execute {
      val ok = runCatching {
        ThreewayHttp.okHttp.newCall(Request.Builder().url(url).build()).execute().use { response ->
          response.body.bytes()
          response.code == 200
        }
      }.getOrDefault(false)
      main.post {
        ColdStart.mark("lookupDone")
        // 2.8 under `parallel`: SHOW_CACHED (the cached release confirmed) shows the frame. The bench's
        // lookup always confirms; LOAD_NAMED (decision 8's option (c)) is not covered by A6. A failed
        // lookup still releases the frame (so the launch ends), but analyse.sh drops the launch as invalid.
        ColdStart.note("lookup", if (ok) "showCached" else "failed")
        frameAllowed = true
      }
    }
  }

  private fun recordedRelease(): FrameRelease? {
    val manifest = prefs.getString("release.manifest", null) ?: return null
    val modules = prefs.getString("release.modules", null) ?: return null
    return tagged(FrameRelease(prefs.getLong("release.sequence", 0), manifest, modules))
  }

  private fun tagged(release: FrameRelease): FrameRelease =
    if (releaseTag.isEmpty()) release else release.copy(moduleDigest = "${release.moduleDigest}:$releaseTag".encodeUtf8().sha256().hex())

  private fun key(release: FrameRelease) = FrameKey(release, ENGINE, WIDGET_VERSION, SCHEMA_HASH, route, configuration, VARIANT)

  /** The recorder's key: the release of the code that drew the frame (2.8), else the recorded one. */
  private fun recordingKey(): FrameKey {
    val release = loadedRelease ?: recordedRelease() ?: FrameRelease(0, "", "")
    askedFields = fields(release)
    return key(release)
  }

  private fun fields(release: FrameRelease): Map<String, String> = A6Keys.fields(
    release = "${release.sequence}/${release.manifestSha256.take(12)}/${release.moduleDigest.take(12)}",
    engine = ENGINE,
    widgetVersion = WIDGET_VERSION,
    schemaHash = SCHEMA_HASH,
    route = route,
    configuration = configuration,
    variant = VARIANT,
    session = sessionId?.let { "h:" + it.encodeUtf8().sha256().hex().take(12) } ?: "signedOut",
    hostBuild = hostBuild,
  )

  companion object {
    const val CACHE = "threeway"
    private const val PREFS = "threeway-a6"

    // Bench constants for the key's engine, widget version and schema (a production host passes its
    // engine, the guest's widget version and the schema's tag-lock hash): none changes in a run.
    private const val ENGINE = "quickjs-keliver.3"
    private const val WIDGET_VERSION = "1"
    private const val SCHEMA_HASH = "core"
    private const val VARIANT = "default"

    /** HostProtocolAdapter does not read it. */
    private val GUEST_VERSION = RedwoodVersion("0.5.0")
    private const val WHITE = -1 // 0xFFFFFFFF: the list's background, so "ink" counts the rest

    /** The small `/items` payload's size (LocalFixture), for the `throttleitems` model. */
    private const val ITEMS_BYTES = 4_473
    private const val DRAW_TRACE_TAIL_MILLIS = 1_500L
    private const val SETTLE_LIMIT_MILLIS = 8_000L

    /** The identity of a loaded release (2.8): the manifest's sha256 and a digest of its modules'. */
    fun releaseOf(manifest: ZiplineManifest): FrameRelease {
      val modules = manifest.modules.entries.sortedBy { it.key }.joinToString("\n") { (id, module) -> "$id=${module.sha256.hex()}" }
      return FrameRelease(
        sequence = 1,
        manifestSha256 = manifest.encodeJson().encodeUtf8().sha256().hex(),
        moduleDigest = modules.encodeUtf8().sha256().hex(),
      )
    }

    private fun rules() = RecordingRules(
      replayableWidgets = Rules.replayableWidgets,
      replayableModifiers = Rules.replayableModifiers,
      atOriginWidgets = Rules.atOriginWidgets,
      atOriginModifiers = Rules.atOriginModifiers,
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
      reportModifierHandles = Rules.reportModifierHandles,
      widgetLayers = Rules.widgetLayers,
      modifierLayers = Rules.modifierLayers,
    )

    /** As the store's own (androidFrameStore): the version code with the package's `lastUpdateTime`. */
    @Suppress("DEPRECATION")
    private fun hostBuild(context: Context): String {
      val info = context.packageManager.getPackageInfo(context.packageName, 0)
      val code = if (android.os.Build.VERSION.SDK_INT >= 28) info.longVersionCode else info.versionCode.toLong()
      return "android:$code:${info.lastUpdateTime}"
    }

    private fun configurationOf(context: Context): String {
      val configuration = context.resources.configuration
      val metrics = context.resources.displayMetrics
      return A6Keys.configuration(
        widthDp = metrics.widthPixels / metrics.density,
        heightDp = metrics.heightPixels / metrics.density,
        density = metrics.density,
        landscape = configuration.orientation == Configuration.ORIENTATION_LANDSCAPE,
        fontScale = configuration.fontScale,
        locale = configuration.locales[0].toLanguageTag(),
        rtl = configuration.layoutDirection == View.LAYOUT_DIRECTION_RTL,
        night = (configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES,
        timeZone = TimeZone.getDefault().id,
        is24Hour = DateFormat.is24HourFormat(context),
      )
    }
  }
}

/**
 * Gate A-7's configuration cases without changing a phone setting: `--es a6cfg "fontScale=1.3"`,
 * `"locale=hi-IN"` or `"night=yes"` (several joined by `;`; `--es a6cfg -` clears it) is stored by
 * the launch that carries it and applied, from the NEXT process on, to the activity's base context
 * (`attachBaseContext`), so the activity's resources, Compose and the frame key all see it (as the
 * prestart acts on the previous launch's wish, ThreewayPrestart.kt). Benchmark only.
 */
internal object A6Config {
  private const val PREFS = "threeway-a6-cfg"

  /** The override this process applied, or null. */
  @Volatile var current: String? = null
    private set

  fun wrap(base: Context): Context {
    val wish = base.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString("cfg", null)
    if (wish.isNullOrEmpty()) return base
    val configuration = Configuration(base.resources.configuration)
    for (part in wish.split(';')) {
      val value = part.substringAfter('=', "")
      when (part.substringBefore('=')) {
        "fontScale" -> value.toFloatOrNull()?.let { configuration.fontScale = it }
        "locale" -> configuration.setLocale(Locale.forLanguageTag(value))
        "night" -> {
          // `flip`: the opposite of the phone's own mode (`yes` is a no-op on a phone already in dark mode).
          val yes = if (value == "flip") {
            (base.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) != Configuration.UI_MODE_NIGHT_YES
          } else {
            value == "yes"
          }
          configuration.uiMode = (configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK.inv()) or
            if (yes) Configuration.UI_MODE_NIGHT_YES else Configuration.UI_MODE_NIGHT_NO
        }
      }
    }
    current = wish
    return base.createConfigurationContext(configuration)
  }

  /** Stores the launch's `a6cfg` wish (if it has one) for the next process; `-` (or empty) clears it. */
  fun remember(context: Context, wish: String?) {
    if (wish == null) return
    val edit = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
    if (wish == "-" || wish.isEmpty()) edit.remove("cfg") else edit.putString("cfg", wish)
    edit.commit()
  }
}
