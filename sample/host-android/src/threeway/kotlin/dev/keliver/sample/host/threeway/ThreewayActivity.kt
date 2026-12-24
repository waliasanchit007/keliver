/*
 * Copyright (C) 2026 Keliver contributors.
 * Licensed under the Apache License, Version 2.0.
 */
@file:OptIn(
  dev.keliver.leaks.RedwoodLeakApi::class,
  dev.keliver.compose.ExperimentalKeliverBackApi::class,
  dev.keliver.compose.ExperimentalKeliverHostFeaturesApi::class,
  dev.keliver.treehouse.KeliverFrameFoldApi::class,
  dev.keliver.compose.core.composeui.KeliverWidgetDecoratorApi::class,
)

package dev.keliver.sample.host.threeway

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.res.AssetManager
import android.os.BatteryManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.Process
import android.os.SystemClock
import android.os.Trace
import android.util.Log
import android.view.InputDevice
import android.view.MotionEvent
import android.view.View
import android.view.ViewTreeObserver
import android.view.WindowManager
import android.webkit.JavascriptInterface
import android.webkit.WebView
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.unit.Velocity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.lifecycleScope
import app.cash.zipline.Call
import app.cash.zipline.CallResult
import app.cash.zipline.EngineApi
import app.cash.zipline.Zipline
import app.cash.zipline.ZiplineManifest
import app.cash.zipline.loader.ZiplineHttpClient
import coil3.ImageLoader
import dev.keliver.compose.gatea.composeui.LocalHostBackDispatcher
import dev.keliver.compose.gatea.composeui.LocalRetainedReveal
import dev.keliver.compose.gatea.composeui.keliverComposeGateAWidgetSystem
import dev.keliver.compose.core.composeui.LocalRevealReports
import dev.keliver.compose.core.composeui.LocalWidgetDecorator
import dev.keliver.compose.core.composeui.WidgetDecorator
import dev.keliver.compose.root.composeui.keliverComposeWidgetSystem
import dev.keliver.http.HostHttpProvider
import dev.keliver.http.HttpRequest
import dev.keliver.http.HttpResponse
import dev.keliver.material.composeui.ComposeUiKeliverMaterialWidgetSystem
import dev.keliver.sample.threeway.ThreewayAppService
import dev.keliver.sample.threeway.ThreewayGuestStats
import dev.keliver.sample.threeway.data.Item
import dev.keliver.sample.threeway.data.ItemsPage
import dev.keliver.sample.threeway.data.ThreewayApi
import dev.keliver.sample.threeway.data.ThreewayMarks
import dev.keliver.sample.threeway.data.parseItems
import dev.keliver.sample.threeway.nativecopy.ThreewayApp as NativeThreewayApp
import dev.keliver.treehouse.EventListener
import dev.keliver.treehouse.TreehouseApp
import dev.keliver.treehouse.TreehouseContentSource
import dev.keliver.treehouse.composeui.TreehouseContent
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import java.io.IOException
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Proxy
import java.util.concurrent.atomic.AtomicBoolean
import okhttp3.Call as OkCall
import okhttp3.EventListener as OkEventListener
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okio.ByteString
import okio.ByteString.Companion.toByteString
import org.json.JSONObject

/**
 * The three-way benchmark's route (prototype builds only; docs/THREE_WAY_BENCHMARK.md): the same
 * list and detail screens, the same API, in one of three forms chosen by the `form` extra:
 *
 * - `native`: ThreewayScreens.kt compiled into this app (imports rewritten), OkHttp on an IO thread,
 *   kotlinx.serialization on a Default thread;
 * - `guest`: the same file in the guest (QuickJS), its code from the APK's assets and Zipline's
 *   cache, fetching through the host's `HostHttp` (this app's OkHttp client) and parsing in QuickJS;
 * - `web`: index.html from the APK's assets in a WebView, fetch() and JSON.parse.
 *
 * Timing: every form reports when its content for a request or a navigation is in its tree (native:
 * composition applied; guest: the change batch after its composition, handed to the host; web: the
 * page painted after the DOM change); the route then takes the next draw of this window as "drawn".
 * The `bench` extra (`nav`, `api-small`, `api-large`, comma-separated) runs a series of synthetic
 * taps after the first content and logs one JSON line per iteration (tag `Threeway`, and
 * `threeway-results.txt` in the app's external files). The first content also reports fully drawn,
 * for the startup benchmark.
 */
class ThreewayActivity : ComponentActivity() {
  private val main = Handler(Looper.getMainLooper())
  private lateinit var form: String

  /**
   * Benchmark experiments (the `x` extra, comma-separated; empty = as shipped). Guest: see
   * ThreewayHost.experiments. Web: `webcv` (the rows get `content-visibility: auto`, so the page
   * lays out and paints only rows near the viewport). docs/THREE_WAY_BENCHMARK.md, "Experiments".
   */
  private var experiments = ""
  private val experimentSet: Set<String> get() = experiments.split(',').map { it.trim() }.filter { it.isNotEmpty() }.toSet()

  /** The process's (ThreewayGuest's): a guest prestarted before this activity reports into it too. */
  private val recorder = ThreewayGuest.recorder

  /** The guest form's app (for reading QuickJS's memory on its thread); null in the other forms. */
  private var guestApp: TreehouseApp<ThreewayAppService>? = null

  /** NF5 R1 (`r1prep`): the host's reveal policy for the guest's retained container; null otherwise. */
  private var r1Reveal: R1Reveal? = null

  /**
   * `x=trace`: the driver's own trace sections, so a Perfetto trace names its steps: `bench:down
   * <step> <i>` and `bench:up <step> <i>` around each synthetic DOWN and UP (the UP's start is the
   * tap's time), and `bench:drawn <screen> <seq>` in the window draw that the bench takes as `drawn`.
   */
  private val traceMarks: Boolean get() = "trace" in experimentSet

  /** NF5 R1 `noripple`: the form's content gets no press indication (R1Reveal.kt's NoIndication). */
  private val noRipple: Boolean get() = "noripple" in experimentSet

  /** NF5 B5 `x=core`: the guest form on the production groups (the core guest's bundle, the root's protocol, core's renderers). */
  private val core: Boolean get() = "core" in experimentSet

  /**
   * Guest only: QuickJS's memory is read before each tap and after each drawn result, and at the
   * end of each series (`mem`, or any GC threshold experiment). The reads run on the Zipline thread
   * outside the measured intervals.
   */
  private val memoryReads: Boolean get() = form == "guest" && ("mem" in experimentSet || gcThresholdBytes() != null)

  /**
   * The GC threshold experiment, set when Zipline is created: `gc<MiB>` (`gc4`, `gc16`, `gc64`) or
   * `gcoff` (threshold -1, QuickJS's "never collect on allocation"; its reference counting still
   * frees acyclic objects). Bytes; null = QuickJS's default (run that arm as `x=mem`, so it pays the
   * same memory reads as the others).
   */
  private fun gcThresholdBytes(): Long? = ThreewayListener.gcThresholdBytes(experiments)

  private var scroll: ScrollTracker? = null

  /**
   * The scrolling series, Compose forms: a nested-scroll connection around the content, so the list
   * reports every scroll it consumed (drag and fling alike) and what it left (nonzero at an end), and
   * the velocity its fling starts with. Consumes nothing. Added only in the scrolling series, so the
   * other series' trees are unchanged.
   */
  private val scrollProbe = object : NestedScrollConnection {
    override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
      scroll?.onScrolled(consumed.y, available.y)
      return Offset.Zero
    }

    override suspend fun onPreFling(available: Velocity): Velocity {
      scroll?.onFlingStart(available.y)
      return Velocity.Zero
    }
  }

  private val scrollSeries: Boolean get() = intent.getStringExtra("bench").orEmpty().contains("scroll")

  private fun Modifier.scrollProbe(): Modifier = if (scrollSeries) nestedScroll(scrollProbe) else this

  /** Each step's results in the running series (for its summary), and the scrolling series' flings. */
  private val stepResults = LinkedHashMap<String, MutableList<JSONObject>>()
  private val flings = ArrayList<JSONObject>()
  private var webView: WebView? = null

  /** NF5 A6 (`x=cachedframe`, guest only): the cached first frame's arm (A6CachedFrame.kt); null otherwise. */
  private var a6: A6CachedFrame? = null

  /** NF5 A6's A-7: the configuration a previous launch asked for (`a6cfg`), applied to this activity. */
  override fun attachBaseContext(newBase: Context) {
    super.attachBaseContext(A6Config.wrap(newBase))
  }

  override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
    scroll?.onTouch(ev)
    return super.dispatchTouchEvent(ev)
  }

  override fun onCreate(savedInstanceState: Bundle?) {
    ColdStart.mark("activityCreate")
    super.onCreate(savedInstanceState)
    form = intent.getStringExtra("form") ?: "native"
    experiments = intent.getStringExtra("x").orEmpty()
    Log.i(TAG, "form=$form x=$experiments")
    // NF4 `prestart`: what the next process's ThreewayPrestartProvider acts on (ThreewayPrestart.kt).
    ThreewayGuest.remember(this, form, experiments, intent.getBooleanExtra("localApi", false))
    // `x=trace` (NF0's system trace): trace sections for the guest's calls on the Zipline thread (set
    // with the GC threshold experiment here) and for every main-thread message, so a Perfetto trace
    // shows when the guest's changes are applied.
    ThreewayListener.applyExperiments(experiments)
    ThreewayHttp.applyExperiments(experiments)
    if ("trace" in experimentSet) {
      Looper.getMainLooper().setMessageLogging { line ->
        if (line.startsWith(">>>>> ")) {
          // ">>>>> Dispatching to Handler (h) {id} callback: what" -> "msg callback"
          val callback = line.substringAfter("} ", "").substringBefore('@').substringBefore(": ")
          Trace.beginSection("msg " + callback.takeLast(100))
        } else if (line.startsWith("<<<<< ")) {
          Trace.endSection()
        }
      }
    }
    // The fixture API served by this app instead of the Mac (LocalFixture), before any form starts.
    if (intent.getBooleanExtra("localApi", false)) LocalFixture.start()
    // NF5 R1 (`r1prep`, guest only): the reveal policy, and every window draw's start for its marks.
    if (form == "guest") {
      R1Reveal.forExperiments(experimentSet)?.let { reveal ->
        r1Reveal = reveal
        window.decorView.viewTreeObserver.addOnDrawListener { reveal.onWindowDraw(System.currentTimeMillis()) }
      }
    }
    // NF5 A6's A-7: the configuration the NEXT process applies (`--es a6cfg`; `-` clears it).
    A6Config.remember(this, intent.getStringExtra("a6cfg"))
    // On every arm's cold line (analyse.sh drops a measured launch outside A-7 that carries one).
    ColdStart.note("cfgOverride", A6Config.current ?: "-")
    // NF5 A6b `loadfirst`: the guest app is created and its code load started in onCreate, before
    // setContent. With `cachedframe` that is also BEFORE the frame's store work below, and the frame's
    // composition waits for `codeLoadStart` (A6CachedFrame). WITHOUT `cachedframe` it is the plain guest
    // started the same way: the reference (guest-cl, guest-dl) of the `cf-loadfirst*` arms, so that
    // their comparison measures the frame's cost and not the earlier load start itself.
    var preparedApp: TreehouseApp<ThreewayAppService>? = null
    if (form == "guest" && "loadfirst" in experimentSet) {
      preparedApp = prepareGuest().also { it.start() }
    }
    // NF5 A6 (`cachedframe`, guest only): the store opened and the frame read here, on the main thread
    // (`ioread`: on a6-io). `n_a6TotalMs` is this block's whole main-thread cost.
    if (form == "guest" && "cachedframe" in experimentSet) {
      val a6Began = SystemClock.elapsedRealtimeNanos()
      a6 = A6CachedFrame(this, experimentSet, traceMarks).also {
        it.start()
        ThreewayListener.onCodeLoaded = it::codeLoaded
        // A code load that finished before this (a prestart) is reported now.
        ThreewayListener.lastManifest?.let(it::codeLoaded)
      }
      ColdStart.mainThreadNanos("a6Total", SystemClock.elapsedRealtimeNanos() - a6Began)
    }
    // WARNING: benchmark-only (as GatebActivity): keep the screen on and draw over a locked phone's
    // lock screen (it does not unlock it), only when the caller asks with `--ez overLockScreen true`.
    if (intent.getBooleanExtra("overLockScreen", false)) {
      window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
      if (Build.VERSION.SDK_INT >= 27) {
        setShowWhenLocked(true)
        setTurnScreenOn(true)
      }
    }
    when (form) {
      "web" -> startWeb()
      "guest" -> startGuest(preparedApp)
      else -> startNative()
    }
    ColdStart.mark("contentSet")
    // The activity's first frame (Macrobenchmark's time to initial display ends at it).
    val decor = window.decorView
    decor.viewTreeObserver.addOnDrawListener(
      object : ViewTreeObserver.OnDrawListener {
        override fun onDraw() {
          if (ColdStart.mark("firstDraw")) main.post { decor.viewTreeObserver.removeOnDrawListener(this) }
        }
      },
    )
  }

  // ---------------------------------------------------------------------------------------------
  // The three forms.

  private fun startNative() {
    val marks = object : ThreewayMarks {
      override val frameMarks = "split" in experimentSet
      override val heavyDetail = "heavy" in experimentSet
      override val detailFetch = "detailfetch" in experimentSet
      override fun now() = System.currentTimeMillis()
      override fun mark(seq: Int, name: String, atMillis: Long) = recorder.mark(seq, name, atMillis)
      override fun composed(screen: String, seq: Int) {
        // On the main thread, in the frame's composition: this frame draws it.
        recorder.mark(seq, "composed", now())
        onContentInTree(screen, seq)
      }
    }
    val api = object : ThreewayApi {
      override suspend fun items(size: String, seq: Int): ItemsPage {
        val body = withContext(Dispatchers.IO) {
          val url = ThreewayHttp.apiBase.toHttpUrl().newBuilder().addPathSegment("items")
            .addQueryParameter("size", size).addQueryParameter("seq", seq.toString()).build()
          okHttp.newCall(Request.Builder().url(url).build()).execute().use { response ->
            check(response.code == 200) { "HTTP ${response.code}" }
            response.body!!.string()
          }
        }
        marks.mark(seq, "response")
        val page = withContext(Dispatchers.Default) { parseItems(body) }
        marks.mark(seq, "parsed")
        return page
      }

      // NF5 B5 `detailfetch` (native): the same request the core guest makes through HostHttp, on an IO thread.
      override suspend fun item(id: Int): Item {
        val body = withContext(Dispatchers.IO) {
          val url = ThreewayHttp.apiBase.toHttpUrl().newBuilder().addPathSegment("item").addQueryParameter("id", id.toString()).build()
          okHttp.newCall(Request.Builder().url(url).build()).execute().use { response ->
            check(response.code == 200) { "HTTP ${response.code}" }
            response.body!!.string()
          }
        }
        return withContext(Dispatchers.Default) { Json { ignoreUnknownKeys = true }.decodeFromString(Item.serializer(), body) }
      }
    }
    setContent {
      MaterialTheme {
        Surface(Modifier.fillMaxSize().scrollProbe()) {
          // NF5 R1 `noripple`: no press indication (NoIndication), as in the guest form's arm.
          CompositionLocalProvider(LocalIndication provides if (noRipple) NoIndication else LocalIndication.current) {
            NativeThreewayApp(api, marks)
          }
        }
      }
    }
  }

  /** The guest app and its host services (the process's), set up before any content binds; not started unless prestarted. */
  private fun prepareGuest(): TreehouseApp<ThreewayAppService> {
    // The guest's host services are the process's (ThreewayGuest), so that a guest prestarted
    // before this activity (NF4 `prestart`) reports here too; set before any content binds.
    ThreewayGuest.experiments = experiments
    val awaiting = AtomicReference<Pair<String, Int>?>(null)
    ThreewayGuest.onComposed = { screen, seq, marksJson ->
      recorder.addJson(marksJson)
      awaiting.set(screen to seq)
    }
    // The guest calls `composed` in its apply phase, then sends that frame's change batch: when the
    // host's sendChanges returns, the batch is queued on the main thread, and a message posted then
    // runs after it.
    ThreewayListener.onSendChangesEnd = {
      val done = awaiting.getAndSet(null)
      if (done != null) {
        recorder.mark(done.second, "batchSent", System.currentTimeMillis())
        main.post {
          // Hand the applied changes to the host's composition now, so the next frame recomposes.
          Snapshot.sendApplyNotifications()
          onContentInTree(done.first, done.second)
        }
      }
    }
    // NF4 `prefetch`: the list's first request goes out now unless the prestart already sent it.
    if ("prefetch" in experimentSet) ThreewayGuest.prefetch.start()
    // NF4 `prestart`: the code load this process started in bindApplication, if it did; otherwise
    // created here and started by the first content, as before.
    val app = ThreewayGuest.takePrestarted(experiments) ?: run {
      // The same main-thread work as the prestart's (`n_prestartMainMs`), here in onCreate.
      val began = SystemClock.elapsedRealtimeNanos()
      ThreewayGuest.create(applicationContext, lifecycleScope, core)
        .also { ColdStart.mainThreadNanos("guestCreateMain", SystemClock.elapsedRealtimeNanos() - began) }
    }
    guestApp = app
    return app
  }

  private fun startGuest(prepared: TreehouseApp<ThreewayAppService>?) {
    val app = prepared ?: prepareGuest()
    setContent {
      MaterialTheme {
        Surface(Modifier.fillMaxSize().scrollProbe()) {
          // NF5 B5 `x=core`: the production host's widget system (the generated root's, core's renderers).
          val widgetSystem = remember {
            if (core) {
              keliverComposeWidgetSystem()
            } else {
              keliverComposeGateAWidgetSystem(ComposeUiKeliverMaterialWidgetSystem(ImageLoader.Builder(applicationContext).build()))
            }
          }
          val contentSource = remember {
            object : TreehouseContentSource<ThreewayAppService> {
              override fun get(app: ThreewayAppService) = app.launch()
            }
          }
          // NF1 `retainhost`: the guest's retained container goes back on the host, through the
          // activity's dispatcher (where the guest's BackHandlers are too). Unused by other forms.
          val hostBack = remember { AndroidHostBackDispatcher(onBackPressedDispatcher) }
          // NF5 R1 `r1prep`: the reveal policy (R1Reveal); null, the container's default, otherwise.
          // `noripple`: no press indication over the guest's content (NoIndication).
          // NF5 B5 `x=idle`: this host feeds the guest's idle gate as the production host does (KeliverLine.kt's KeliverHostSignals):
          // the app in front or not; the touch is observed by TreehouseContent itself. Its feature is declared in ThreewayPrestart.
          if ("idle" in experimentSet) {
            DisposableEffect(app) {
              val observer = LifecycleEventObserver { _, event ->
                if (event == Lifecycle.Event.ON_START) app.hostSignals.appInFront(true) else if (event == Lifecycle.Event.ON_STOP) app.hostSignals.appInFront(false)
              }
              lifecycle.addObserver(observer)
              onDispose { lifecycle.removeObserver(observer) }
            }
          }
          CompositionLocalProvider(
            LocalHostBackDispatcher provides hostBack,
            // NF5 B5: the container's reveal reports (live, declined, skipped, timeouts) are tallied per open (RevealTally).
            LocalRevealReports provides if (core) tally::record else null,
            // NF5 B5: the destination's first draw (README section 4): the core guest tags its detail's root, this decorator turns the
            // tag into a probe that runs in the layout and the draw of a SHOWN entry (a hidden one is neither laid out nor drawn).
            LocalWidgetDecorator provides if (core) destinationDecorator else null,
            LocalRetainedReveal provides r1Reveal,
            LocalIndication provides if (noRipple) NoIndication else LocalIndication.current,
          ) {
            val cached = a6
            if (cached == null) {
              TreehouseContent(treehouseApp = app, widgetSystem = widgetSystem, contentSource = contentSource, modifier = Modifier.fillMaxSize())
            } else {
              // NF5 A6: the stored frame over the live content when there is one; the recorder always.
              cached.Host(widgetSystem) { backEnabled, observer, tap ->
                TreehouseContent(
                  treehouseApp = app,
                  widgetSystem = widgetSystem,
                  contentSource = contentSource,
                  backEnabled = backEnabled,
                  frameObserver = observer,
                  frameTap = tap,
                  modifier = Modifier.fillMaxSize(),
                )
              }
            }
          }
        }
      }
    }
  }

  @SuppressLint("SetJavaScriptEnabled")
  private fun startWeb() {
    val webView = WebView(this)
    webView.settings.javaScriptEnabled = true
    webView.addJavascriptInterface(
      object {
        @JavascriptInterface
        fun composed(screen: String, seq: Int, marksJson: String, paintedJson: String) {
          recorder.addJson(marksJson)
          recorder.addJson(paintedJson)
          main.post { onContentInTree(screen, seq) }
        }

        /** The run's experiments (the `x` extra); the page reads it once, before its first render. */
        @JavascriptInterface
        fun experiments(): String = experiments

        @JavascriptInterface
        fun error(message: String) {
          Log.e(TAG, "web: $message")
        }
      },
      "Threeway",
    )
    // Scrolling series: no scrollbar (the Compose lists have none; its fade-out would add frames).
    // The probe as the Compose forms' nestedScroll: the page's scroll in px per change (the WebView
    // scrolls the document itself; no leftover, the ends come from canScrollVertically).
    if (scrollSeries) {
      webView.isVerticalScrollBarEnabled = false
      webView.setOnScrollChangeListener { _, _, y, _, oldY -> scroll?.onScrolled((y - oldY).toFloat(), 0f) }
    }
    this.webView = webView
    setContentView(webView)
    webView.loadUrl("file:///android_asset/threeway-web/index.html")
  }

  // ---------------------------------------------------------------------------------------------
  // "Drawn": the first draw of this window after a form's content is in its tree.

  private var firstContent = true
  private var waiter: ((String, Int) -> Unit)? = null

  /** Main thread. */
  private fun onContentInTree(screen: String, seq: Int) {
    recorder.mark(seq, "inTree", System.currentTimeMillis())
    if (screen == "data") a6?.dataInTree()
    val decor = window.decorView
    val listener = object : ViewTreeObserver.OnDrawListener {
      var fired = false
      override fun onDraw() {
        if (fired) return
        fired = true
        recorder.mark(seq, "drawn", System.currentTimeMillis())
        // NF5 B5: the same draw on the kit's one clock (microseconds, monotonic: README section 4), and its frame's END.
        recorder.mark(seq, "u_drawnUs", B5Clock.nowUs())
        // The destination's content is in this frame's tree (the detail's data, or a fetch detail's loading look): this draw is a
        // destination draw too. A core arm that revealed its shell has had an earlier one (the decoration's), which stays first.
        if (screen == "detail" || screen == "shell") destination.hit()
        // NF5 B5: the END of this frame's main-thread work (the message after the draw's), as `dataFrameEnd` below: `drawn` is the
        // draw's start, which the gates' "frame end" is not. Not the frame presented (that needs a trace).
        main.postAtFrontOfQueue {
          recorder.mark(seq, "drawnEnd", System.currentTimeMillis())
          recorder.mark(seq, "u_drawnEndUs", B5Clock.nowUs())
        }
        if (traceMarks) {
          Trace.beginSection("bench:drawn $screen $seq")
          Trace.endSection()
        }
        // A draw listener cannot remove itself during onDraw.
        main.post { decor.viewTreeObserver.removeOnDrawListener(this) }
        if (firstContent && screen == "data") {
          firstContent = false
          // Inside this frame's draw: the startup benchmark's timeToFullDisplay ends at this frame.
          reportFullyDrawn()
          // Once per process: a recreated activity (rotation) must not log a second "cold" line.
          if (ColdStart.mark("dataDrawn")) {
            val requestMarks = recorder.peek(seq)
            // onDraw runs at the start of the frame's draw, before the views record it (Compose
            // measures and lays out inside Record View#draw()): `dataFrameEnd` is the end of this
            // frame's main-thread work, the message after it (NF4 composed-to-drawn).
            main.postAtFrontOfQueue {
              ColdStart.mark("dataFrameEnd")
              // NF5 A6: the line waits for the swap's draw trace and the recorder's outcome.
              val cached = a6
              if (cached == null) log(ColdStart.line(form, requestMarks)) else cached.whenSettled { log(ColdStart.line(form, requestMarks)) }
            }
          }
          decor.postInvalidate()
          main.postDelayed(::runBench, SETTLE_MILLIS)
        }
        val w = waiter
        if (w != null) main.post { w(screen, seq) }
      }
    }
    decor.viewTreeObserver.addOnDrawListener(listener)
    decor.invalidate()
  }

  // ---------------------------------------------------------------------------------------------
  // The benchmark driver: synthetic taps at the screens' fixed positions.

  private fun runBench() {
    val benches = intent.getStringExtra("bench")?.split(',')?.filter { it.isNotBlank() } ?: return
    val n = intent.getIntExtra("n", 12)
    // `--ei hold <ms>` (NF3's press series): taps hold the finger down that long without blocking the
    // main thread, and every time in the series is measured from the DOWN instead of the UP.
    val hold = intent.getIntExtra("hold", 0).toLong()
    // NF5 B5: the wait after a back (`--ei backpause <ms>`, 700): the `fresh` arms need the preparation to finish before the next tap.
    val backPause = intent.getIntExtra("backpause", 700).toLong()
    val steps = ArrayDeque<() -> Unit>()
    var lastData = 1
    // The last navigation result's number: a screen counts only with a newer one. A detail composed
    // ahead of its tap (`prepared` with `press`) reports the number of the navigation before it. The
    // forms number navigations from NAV_BASE + 1 (ThreewayScreens.kt, index.html), so the first
    // open's prepared detail reports NAV_BASE itself.
    var lastNav = NAV_BASE
    fun next() = steps.removeFirstOrNull()?.invoke() ?: log("""{"form":"$form","done":true}""")

    fun iteration(
      bench: String,
      i: Int,
      xDp: Float,
      yDp: Float,
      accept: (String, Int) -> Boolean,
      pause: Long,
      press: (() -> Long)? = null,
      // NF5 B5, B-3: the tap is aimed from the guest's frames (aimedTap) instead of made at once; `aimLong` false: the baseline arm.
      aim: Boolean = false,
      aimLong: Boolean = true,
    ) {
      fun run(before: LongArray?) {
        val timeout = Runnable {
          waiter = null
          aimer.disarm()
          ThreewayListener.onFrameStart = null
          ThreewayListener.onFrameEnd = null
          log("""{"form":"$form","bench":"$bench","i":$i,"timeout":true}""")
          main.postDelayed({ next() }, pause)
        }
        // NF5 R1: the reveal's marks belong to the step whose tap follows (any earlier ones are dropped).
        r1Reveal?.takeMarks()
        val label = "$bench $i"
        // The time the UP was dispatched (epoch ms); an aimed tap sets it when the finger lifts, which is before any content arrives.
        var tapAt = 0L
        if (aim) aimedTap(bench, xDp, yDp, label, aimLong) { tapAt = it } else tapAt = press?.invoke() ?: if (hold > 0) heldTap(xDp, yDp, hold, label) else tap(xDp, yDp, label)
        // A system back (`sysback`): the press's first draw is kept only by the older series (the kit's back rows have none: a
        // back's "first draw" is any draw of the window, README section 4).
        fun pressExtra(): Map<String, Long> =
          if (press != null && firstDrawAfterPress > 0 && !b5Probes) mapOf("firstDraw" to firstDrawAfterPress - tapAt) else tapProbeValues(tapAt, bench, i)
        // The step's marks: the recorder's for its navigation, and the host reveal's (NF5 R1), if any.
        fun stepMarks(seq: Int): Map<String, Long> = recorder.take(seq) + r1Reveal?.takeMarks().orEmpty()
        waiter = { screen, seq ->
          if (accept(screen, seq) && (screen == "data" || seq > lastNav)) {
            waiter = null
            main.removeCallbacks(timeout)
            if (screen == "data") lastData = seq else lastNav = seq
            // NF5 B5: the window of the guest's frames the NEXT open reads starts here, when a back's list or a reload's data was drawn
            // (the preparation that follows is in it), on the kit's one clock.
            if (bench == "back" || bench == "reload") windowStartUs = B5Clock.nowUs()
            // The container's reveal report for this open comes in the frame that ends it, which may be after the data's draw: on the
            // core form the line is written REPORT_SETTLE_MILLIS later (every time in it is already stamped), and the tally read then.
            // A core back with a normal pause is logged near the END of its pause (the pause itself is as long as ever), so that the
            // line can say what the guest still did after the back's own frame (BackFrames).
            val lateBack = core && b5Probes && before == null && bench == "back" && pause > AFTER_BACK_MARGIN_MILLIS
            val left = if (lateBack) AFTER_BACK_MARGIN_MILLIS else pause
            fun finish() {
              if (before == null) {
                val after = if (lateBack) BackFrames.fields(ThreewayListener.frameLog.between(upUs, B5Clock.nowUs()), upUs) else emptyMap<String, Long>()
                log(result(bench, i, tapAt, seq, marks = stepMarks(seq), extra = pressExtra() + after))
                main.postDelayed({ next() }, left)
              } else {
                val marks = stepMarks(seq)
                readQuickJsMemory { after ->
                  log(result(bench, i, tapAt, seq, marks, memory(before, after) + pressExtra()))
                  main.postDelayed({ next() }, left)
                }
              }
            }
            // Only an open has a reveal report to wait for: a reload, or a back with no pause, is logged at once (so the next step's
            // aimed tap, which follows a reload's data, is armed while the preparation it aims at is still ahead).
            when {
              core && isOpenStep(bench) -> main.postDelayed(::finish, REPORT_SETTLE_MILLIS)
              lateBack -> main.postDelayed(::finish, pause - AFTER_BACK_MARGIN_MILLIS)
              else -> finish()
            }
          }
        }
        main.postDelayed(timeout, 20_000)
      }
      steps.addLast {
        // The read walks QuickJS's whole heap on the Zipline thread: the tap waits MEMORY_PAUSE_MILLIS
        // after it, so the walk is not in the measured interval nor queued ahead of the guest's work.
        if (memoryReads) {
          readQuickJsMemory { m -> main.postDelayed({ run(m ?: LongArray(3) { -1 }) }, MEMORY_PAUSE_MILLIS) }
        } else {
          run(null)
        }
      }
    }

    fun endOfSeries(bench: String) {
      // The series' summary per step (the first `warmup` iterations dropped).
      val labels = when (bench) {
        "nav", "sysback", "browse" -> listOf("open", "back")
        "navprep" -> listOf("reload", "open-prep", "back")
        "sysretap" -> listOf("open", "back", "open-re")
        "scroll", "b1" -> emptyList()
        else -> listOf(bench)
      }
      steps.addLast {
        val warmup = intent.getIntExtra("warmup", 0)
        for (label in labels) {
          val all = stepResults[label].orEmpty()
          // The navigation series' opens after the warm-up are repeat visits in a warm process (host
          // code compiled, text caches warm): "open (warm)". Its first open is the screen's first
          // composition in this process, logged apart as "open (cold, i=1)" when the series is the
          // process's first (launch with `am start -S` per series).
          val name = if (label == "open") "open (warm)" else label
          if (label == "open" && warmup > 0 && all.isNotEmpty() && bench == benches.first()) {
            log(summarizeSteps("open (cold, i=1)", all.take(1)).put("form", form).put("x", experiments).put("api", apiRoute).toString())
          }
          log(summarizeSteps(name, all.drop(warmup)).put("form", form).put("x", experiments).put("warmup", warmup).put("api", apiRoute).toString())
          stepResults.remove(label)
        }
        next()
      }
      if (!memoryReads) return
      steps.addLast {
        readQuickJsMemory { m ->
          log("""{"form":"$form","bench":"$bench","x":${JSONObject.quote(experiments)},"api":"$apiRoute","memEnd":true,"qjsUsed":${m?.get(0)},"qjsObjects":${m?.get(1)},"gcThreshold":${m?.get(2)}}""")
          next()
        }
      }
    }

    for (bench in benches) {
      steps.addLast {
        log("""{"form":"$form","bench":"$bench","x":${JSONObject.quote(experiments)},"state":${JSONObject.quote(phoneState())}}""")
        next()
      }
      when (bench) {
        "nav" -> for (i in 1..n) {
          iteration("open", i, widthDp() / 2, ROWS_TOP_DP + ROW_DP * ((i - 1) % 5) + ROW_DP / 2, { s, _ -> s == "detail" }, 700)
          iteration("back", i, 36f, 28f, { s, _ -> s == "list" }, backPause)
        }
        // NF5 B5, B-3: a tap while a preparation call runs. 'Load 20' drops the prepared detail (the core guest's `load`
        // discards it) and the new page prepares it again, one call per frame. The tap is AIMED from the host's own view of the
        // guest's frames (aimedTap, TapAimer): the finger goes down at the start of the guest frame after the first long one
        // (a preparation call), and lifts after the usual hold; the baseline (`ret`, no preparation) is aimed at the first frame
        // of the same rule. Each open says whether it landed (`n_landed`, from the host's frame log, the container's `notPrepared`
        // and the entry's state), and laps go on past `--ei n` until `--ei landtarget` of them landed or `--ei lapcap` laps ran.
        "navprep" -> {
          val kindArm = "prepkind" in experimentSet
          val landTarget = intent.getIntExtra("landtarget", 0)
          val lapCap = intent.getIntExtra("lapcap", n)
          val warmup = intent.getIntExtra("warmup", 0)
          fun landed() = stepResults["open-prep"].orEmpty().count { it.optInt("i") > warmup && it.optLong("n_landed") == 1L }
          fun lap(i: Int) {
            iteration("reload", i, widthDp() / 4, 80f, { s, seq -> s == "data" && seq > lastData }, 0)
            iteration("open-prep", i, widthDp() / 2, ROWS_TOP_DP + ROW_DP * ((i - 1) % 5) + ROW_DP / 2, { s, _ -> s == "detail" }, 700, aim = true, aimLong = kindArm)
            iteration("back", i, 36f, 28f, { s, _ -> s == "list" }, backPause)
            steps.addLast {
              if (i < n || (landTarget > 0 && landed() < landTarget && i < lapCap)) lap(i + 1) else endOfSeries("navprep")
              next()
            }
          }
          // The laps are queued one at a time (this series runs alone): its summary is queued by the last one.
          lap(1)
        }
        // NF5 B5, B-9 and B-10: a browsing script. Each lap opens another row than the last, goes back, and every
        // fourth lap reloads the page first (which drops the prepared detail and prepares it again). One last open without
        // a back, so the counters its click carries include the last pop's park. The cumulative `n_parked`, `n_disposed`,
        // `n_leaked` and `n_dropped` ride on every open's result (the core guest's listener).
        "browse" -> {
          for (i in 1..n) {
            if (i % 4 == 0) iteration("reload", i, widthDp() / 4, 80f, { s, seq -> s == "data" && seq > lastData }, 1_500)
            iteration("open", i, widthDp() / 2, ROWS_TOP_DP + ROW_DP * ((i * 3) % 5) + ROW_DP / 2, { s, _ -> s == "detail" }, 700)
            iteration("back", i, 36f, 28f, { s, _ -> s == "list" }, backPause)
          }
          iteration("open", n + 1, widthDp() / 2, ROWS_TOP_DP + ROW_DP / 2, { s, _ -> s == "detail" }, 700)
        }
        // Back by a system back press instead of the header's button (guest `retain` or `retainhost`
        // only: as shipped, the guest has no BackHandler and the press would finish the activity).
        "sysback" -> for (i in 1..n) {
          iteration("open", i, widthDp() / 2, ROWS_TOP_DP + ROW_DP * ((i - 1) % 5) + ROW_DP / 2, { s, _ -> s == "detail" }, 700)
          iteration("back", i, 0f, 0f, { s, _ -> s == "list" }, backPause, press = ::systemBack)
        }
        // NF5 B5, the quick re-tap: a system back, and ANOTHER row tapped as soon as the list is drawn (no pause: the finger is down in
        // the message after the draw and lifts after the usual hold), while the guest may still compose the popped detail's shell.
        // Then an ordinary back, so that the next lap's `open` is an ordinary open of the kept entry: the re-tap's comparison in its own launch.
        "sysretap" -> for (i in 1..n) {
          iteration("open", i, widthDp() / 2, ROWS_TOP_DP + ROW_DP * ((i - 1) % 5) + ROW_DP / 2, { s, _ -> s == "detail" }, 700)
          iteration("back", i, 0f, 0f, { s, _ -> s == "list" }, 0, press = ::systemBack)
          iteration("open-re", i, widthDp() / 2, ROWS_TOP_DP + ROW_DP * (i % 5) + ROW_DP / 2, { s, _ -> s == "detail" }, 700)
          iteration("back", i, 0f, 0f, { s, _ -> s == "list" }, backPause, press = ::systemBack)
        }
        "api-small", "api-large" -> for (i in 1..n) {
          val x = if (bench == "api-small") widthDp() / 4 else widthDp() * 3 / 4
          iteration(bench, i, x, 80f, { s, seq -> s == "data" && seq > lastData }, if (bench == "api-large") 1_500 else 800)
        }
        "scroll" -> {
          // Load the 1,000 items, then wait for flings from outside (adb shell input swipe).
          iteration("load-large", 1, widthDp() * 3 / 4, 80f, { s, seq -> s == "data" && seq > lastData }, 1_500)
          steps.addLast { startScroll() }
        }
        // NF5 B1's A12 kit (guest `x=b1`, B1ShellsKit.kt): the loading shells and the detail composed
        // hidden, unpaused and in slices. `--es b1cases simple,heavy,list,full` (`full` only with
        // `x=b1,heavy`), `--es b1budgets 4,16,64,1000000`, `--ei b1n 20`, `--ei b1warmup 3`. A sectioned
        // case (`heavy-s6`) is prepared one section per call; `--es b1mode anim` runs MS4-20d's arm.
        "b1" -> steps.addLast {
          val app = guestApp
          val zipline = ThreewayListener.zipline
          if (app == null || zipline == null || "b1" !in experimentSet) {
            log("""{"form":"$form","error":"bench b1 needs form guest and x=b1"}""")
            next()
          } else {
            val cases = intent.getStringExtra("b1cases")?.split(',')?.filter { it.isNotBlank() }
              ?: if ("heavy" in experimentSet) listOf("full") else listOf("simple", "heavy", "list", "full")
            val budgets = (intent.getStringExtra("b1budgets") ?: "4,16,64,1000000").split(',').map { it.trim().toInt() }
            // MS4-20d's animated-values arm: `--es b1mode anim` (`--es b1rows 0,2,4,8`, `--ei b1rounds 2`).
            val anim = intent.getStringExtra("b1mode") == "anim"
            val rows = if (anim) (intent.getStringExtra("b1rows") ?: "0,2,4,8").split(',').map { it.trim().toInt() } else emptyList()
            val kit = B1ShellsKit(
              app, zipline, cases, budgets, intent.getIntExtra("b1warmup", 3), intent.getIntExtra("b1n", 20),
              { line -> log(JSONObject(line).put("form", form).put("x", experiments).put("state", phoneState()).toString()) },
              rows, intent.getIntExtra("b1rounds", 2),
            )
            lifecycleScope.launch {
              runCatching { kit.run() }.onFailure { log("""{"form":"$form","b1":"failed","error":${JSONObject.quote(it.toString())}}""") }
              next()
            }
          }
        }
        else -> log("""{"form":"$form","error":"unknown bench $bench"}""")
      }
      if (bench != "navprep") endOfSeries(bench)
    }
    next()
  }

  private var firstDrawAfterPress = 0L

  /** A system back press, as the platform delivers it, and the first draw of the window after it. */
  private fun systemBack(): Long {
    val decor = window.decorView
    firstDrawAfterPress = 0L
    val listener = object : ViewTreeObserver.OnDrawListener {
      var fired = false
      override fun onDraw() {
        if (fired) return
        fired = true
        firstDrawAfterPress = System.currentTimeMillis()
        main.post { decor.viewTreeObserver.removeOnDrawListener(this) }
      }
    }
    decor.viewTreeObserver.addOnDrawListener(listener)
    armTapProbes("back")
    val at = System.currentTimeMillis()
    onBackPressedDispatcher.onBackPressed()
    return at
  }

  private fun startScroll() {
    if (Build.VERSION.SDK_INT < 26) return log("""{"form":"$form","error":"scroll needs API 26"}""")
    val web = webView
    val tracker = ScrollTracker(
      window = window,
      density = resources.displayMetrics.density,
      vsyncPeriodNs = { Math.round(1e9 / refreshHz()) },
      guest = form == "guest",
      blank = "blank" in experimentSet,
      webScrollY = web?.let { w -> { w.scrollY } },
      webAtEnd = web?.let { w -> { direction -> !w.canScrollVertically(direction) } },
      onFrameDetail = { detail -> logFileOnly(detail.put("form", form).put("x", experiments).toString()) },
    ) { line ->
      line.put("form", form).put("bench", "scroll").put("api", apiRoute)
      if (experiments.isNotEmpty()) line.put("x", experiments)
      val app = guestApp
      val zipline = ThreewayListener.zipline
      if (app == null || zipline == null) {
        flingDone(line)
      } else {
        // The guest's counters since the last fling, read after this one settled.
        lifecycleScope.launch {
          val stats = runCatching { takeGuestStats(app, zipline) }.getOrElse { """{"error":${JSONObject.quote(it.toString())}}""" }
          flingDone(line.put("guest", JSONObject(stats)))
        }
      }
    }
    scroll = tracker
    tracker.start()
    // Zero the guest's counters (the load's composition), then accept flings.
    val app = guestApp
    val zipline = ThreewayListener.zipline
    lifecycleScope.launch {
      if (app != null && zipline != null) {
        runCatching { takeGuestStats(app, zipline) }
      }
      tracker.ready = true
      log("""{"form":"$form","scroll":"ready","x":${JSONObject.quote(experiments)},"state":${JSONObject.quote(phoneState())}}""")
    }
  }

  /** Logs a settled fling; after every `group` flings (default 10: one direction), their summary. */
  private fun flingDone(line: JSONObject) {
    log(line.toString())
    flings += line
    val group = intent.getIntExtra("group", 10)
    if (flings.size % group == 0) {
      val last = flings.takeLast(group)
      val label = "flings ${flings.size - group + 1}-${flings.size}"
      // A summary that fails must not end the run (the fling lines above are the raw data).
      val summary = runCatching { summarizeFlings(label, last).put("form", form).put("x", experiments).put("api", apiRoute).toString() }
      log(summary.getOrElse { """{"summary":${JSONObject.quote(label)},"form":"$form","error":${JSONObject.quote(it.toString())}}""" })
    }
  }

  /** The guest's protocol counters since the last read (ThreewayGuestStats), on the Zipline thread. */
  private suspend fun takeGuestStats(app: TreehouseApp<*>, zipline: Zipline): String = withContext(app.dispatchers.zipline) {
    // Taken once: closing a taken service closes the guest's binding.
    val service = guestStats ?: zipline.take<ThreewayGuestStats>("threewayStats").also { guestStats = it }
    service.takeStats()
  }

  /** The guest's stats service, taken on the Zipline thread and kept for the process's life. */
  private var guestStats: ThreewayGuestStats? = null

  /** QuickJS's heap in use (bytes), its object count and its current GC threshold (bytes), read on the Zipline thread; null without a guest. */
  @OptIn(EngineApi::class)
  private fun readQuickJsMemory(then: (LongArray?) -> Unit) {
    val app = guestApp
    val zipline = ThreewayListener.zipline
    if (app == null || zipline == null) return then(null)
    lifecycleScope.launch {
      val m = runCatching {
        withContext(app.dispatchers.zipline) {
          val quickJs = zipline.quickJs
          val usage = quickJs.memoryUsage
          longArrayOf(usage.memoryUsedSize, usage.objectsCount, quickJs.gcThreshold)
        }
      }.getOrNull()
      then(m)
    }
  }

  private fun memory(before: LongArray, after: LongArray?): Map<String, Long> = linkedMapOf(
    "n_qjsUsedBefore" to before[0],
    "n_qjsUsedAfter" to (after?.get(0) ?: -1),
    "n_qjsObjectsBefore" to before[1],
    "n_qjsObjectsAfter" to (after?.get(1) ?: -1),
    "n_gcThresholdBefore" to before[2],
    "n_gcThresholdAfter" to (after?.get(2) ?: -1),
  )

  private fun widthDp(): Float {
    val content = findViewById<View>(android.R.id.content)
    return content.width / resources.displayMetrics.density
  }

  /**
   * Taps at ([xDp], [yDp]) of the content view; returns the time the UP was dispatched (epoch ms).
   * [label] names the step in the trace sections (`x=trace`).
   */
  private fun tap(xDp: Float, yDp: Float, label: String): Long {
    val content = findViewById<View>(android.R.id.content)
    val location = IntArray(2)
    content.getLocationInWindow(location)
    val density = resources.displayMetrics.density
    val x = location[0] + xDp * density
    val y = location[1] + yDp * density
    val downTime = SystemClock.uptimeMillis()
    dispatch(MotionEvent.obtain(downTime, downTime, MotionEvent.ACTION_DOWN, x, y, 0), "bench:down $label")
    SystemClock.sleep(TAP_HOLD_MILLIS)
    armTapProbes(label.substringBefore(' '))
    val upAt = System.currentTimeMillis()
    dispatch(MotionEvent.obtain(downTime, SystemClock.uptimeMillis(), MotionEvent.ACTION_UP, x, y, 0), "bench:up $label")
    return upAt
  }

  /**
   * NF5 B5, B-3: a tap AIMED at a preparation. The finger goes DOWN at the start of the guest frame after the first long one (a
   * preparation's call: [TapAimer]), judged from the frames the host sees at `sendFrame`, and lifts [TAP_HOLD_MILLIS] later without
   * blocking the main thread; [onUp] gets the UP's epoch ms. No delay is guessed: if no frame qualifies in 3 s the finger goes down anyway
   * and the open says so (`n_aimMissed`). [requireLong] false is the baseline arm (no preparation: the first frame will do).
   */
  private fun aimedTap(bench: String, xDp: Float, yDp: Float, label: String, requireLong: Boolean, onUp: (Long) -> Unit) {
    val content = findViewById<View>(android.R.id.content)
    val location = IntArray(2)
    content.getLocationInWindow(location)
    val density = resources.displayMetrics.density
    val x = location[0] + xDp * density
    val y = location[1] + yDp * density
    var down = false
    val cap = object : Runnable {
      override fun run() {
        if (aimer.tick(B5Clock.nowUs())) release()
        else if (!down) main.postDelayed(this, 250)
      }
    }
    fun lift(downTime: Long) {
      armTapProbes(bench)
      val upAt = System.currentTimeMillis()
      dispatch(MotionEvent.obtain(downTime, SystemClock.uptimeMillis(), MotionEvent.ACTION_UP, x, y, 0), "bench:up $label")
      onUp(upAt)
    }
    releaseDown = {
      if (!down) {
        down = true
        ThreewayListener.onFrameStart = null
        ThreewayListener.onFrameEnd = null
        main.removeCallbacks(cap)
        aimMissed = aimer.missed
        downFrameStartUs = ThreewayListener.frameLog.inFlightSinceUs()
        val downTime = SystemClock.uptimeMillis()
        dispatch(MotionEvent.obtain(downTime, downTime, MotionEvent.ACTION_DOWN, x, y, 0), "bench:down $label")
        main.postDelayed({ lift(downTime) }, TAP_HOLD_MILLIS)
      }
    }
    aimer.arm(B5Clock.nowUs(), requireLong)
    ThreewayListener.onFrameEnd = { startUs, endUs -> aimer.frameEnd(startUs, endUs) }
    ThreewayListener.onFrameStart = { us -> if (aimer.frameStart(us)) main.post { release() } }
    aimed = true
    main.postDelayed(cap, 250)
  }

  private var releaseDown: () -> Unit = {}
  private fun release() = releaseDown()
  private val aimer = TapAimer()
  private var aimed = false
  private var aimMissed = false
  private var downFrameStartUs = 0L

  /**
   * A tap whose finger stays down [holdMillis] (`--ei hold`) without blocking the main thread, so the
   * host's press signal and the guest's work during the press run as under a real finger. Returns the
   * time the DOWN was dispatched (epoch ms): the series' times are from the touch-down.
   */
  private fun heldTap(xDp: Float, yDp: Float, holdMillis: Long, label: String): Long {
    val content = findViewById<View>(android.R.id.content)
    val location = IntArray(2)
    content.getLocationInWindow(location)
    val density = resources.displayMetrics.density
    val x = location[0] + xDp * density
    val y = location[1] + yDp * density
    val downTime = SystemClock.uptimeMillis()
    val downAt = System.currentTimeMillis()
    dispatch(MotionEvent.obtain(downTime, downTime, MotionEvent.ACTION_DOWN, x, y, 0), "bench:down $label")
    main.postDelayed({
      dispatch(MotionEvent.obtain(downTime, SystemClock.uptimeMillis(), MotionEvent.ACTION_UP, x, y, 0), "bench:up $label")
    }, holdMillis)
    return downAt
  }

  /**
   * NF5 B5 (README section 4): what the kit reads of a tap, on [B5Clock]. For an OPEN, `destUs` and `destEndUs`: the first frame in
   * which a node of the DESTINATION is drawn (start of the draw, END of that frame's message), by the same kind of draw probe as the
   * data's (`drawnUs`, `drawnEndUs`), on every arm: native and a guest's inline open take the draw of the composition that applied the
   * destination's first content, a revealed shell takes the decoration of the shown destination (a hidden one is not laid out or
   * drawn). Any other draw after the UP (a press highlight, a ripple, the list's own frame) is NOT one: the old `firstDraw` took
   * it, and the dry run read 4 ms for an open whose data came at 53. A back or a reload has no destination: no field. With `x=mainlog`,
   * the main thread's messages up to the frame of the destination's first draw. The older series keep their `firstDraw`
   * (`x=firstdraw` outside `core` and native).
   */
  private val b5Probes: Boolean get() = core || form == "native"
  private val tapProbes: Boolean get() = b5Probes || "firstdraw" in experimentSet
  private var firstDrawAfterTap = 0L
  private val mainLog: MainLog? by lazy { if ("mainlog" in experimentSet && !traceMarks) MainLog().also { it.install() } else null }

  private var firstDrawEndAfterTap = 0L

  /** The destination's first draw (README section 4): armed at an open's UP; hit by [destinationDecorator] and by the content's draw. */
  private val destination = DestinationProbe({ B5Clock.nowUs() }, { block -> main.postAtFrontOfQueue { block() } })

  private fun destinationHit() {
    val first = destination.firstUs == 0L
    destination.hit()
    if (first && destination.firstUs != 0L) mainLog?.onFirstDraw()
  }

  private val destinationModifier: Modifier = Modifier.drawBehind { destinationHit() }.onGloballyPositioned { destinationHit() }

  /** The core guest's tagged destination root (CoreThreewayApp's `testTag`, arriving as `ExtraSemantics`) gets [destinationModifier]. */
  private val destinationDecorator = WidgetDecorator { modifier ->
    var tagged = false
    modifier.forEach { if (isDestinationTag(it.javaClass.simpleName, it.toString(), DEST_TAG)) tagged = true }
    if (tagged) destinationModifier else null
  }

  /** NF5 B5: the reveal's reports (the container's `LocalRevealReports`), and what they were at the tap. */
  private val tally = RevealTally()
  private var tallyAtTap: Map<String, Int> = emptyMap()

  /** The UP on [B5Clock], the guest frame in flight at it (0: none), and the window of frames since the last back's or reload's data. */
  private var upUs = 0L
  private var upFrameStartUs = 0L
  private var windowStartUs = 0L
  private var framesWindow: List<FrameLog.Frame> = emptyList()

  private fun armTapProbes(bench: String) {
    if (!tapProbes) return
    firstDrawAfterTap = 0L
    firstDrawEndAfterTap = 0L
    if (b5Probes) {
      upUs = B5Clock.nowUs()
      upFrameStartUs = ThreewayListener.frameLog.inFlightSinceUs()
      if (isOpenStep(bench)) destination.arm() else destination.disarm()
      if (core) {
        tallyAtTap = tally.snapshot()
        framesWindow = ThreewayListener.frameLog.between(windowStartUs, upUs)
      }
      mainLog?.arm()
      return
    }
    mainLog?.arm()
    val decor = window.decorView
    decor.viewTreeObserver.addOnDrawListener(
      object : ViewTreeObserver.OnDrawListener {
        override fun onDraw() {
          if (firstDrawAfterTap != 0L) return
          firstDrawAfterTap = System.currentTimeMillis()
          // The end of the frame's main-thread work, not the draw's start (the gate asks for the frame's end; not presented).
          main.postAtFrontOfQueue { firstDrawEndAfterTap = System.currentTimeMillis() }
          mainLog?.onFirstDraw()
          // A draw listener cannot remove itself during onDraw.
          main.post { decor.viewTreeObserver.removeOnDrawListener(this) }
        }
      },
    )
  }

  /** The probes' values for the step that was just tapped at [tapAt]. */
  private fun tapProbeValues(tapAt: Long, label: String, i: Int): Map<String, Long> {
    if (!tapProbes) return emptyMap()
    val values = LinkedHashMap<String, Long>()
    if (b5Probes) {
      // The display's refresh rate in tenths of Hz (a frame is 10000 / this ms): times are also read in frames.
      values["n_hz10"] = (refreshHz() * 10).toLong()
      if (destination.firstUs != 0L) {
        values["destUs"] = destination.firstUs - upUs
        if (destination.endUs != 0L) values["destEndUs"] = destination.endUs - upUs
      }
      if (core) {
        values += tally.since(tallyAtTap)
        values += FrameWindow.fields(framesWindow)
      }
      if (aimed) {
        aimed = false
        values["n_aimed"] = 1L
        if (aimMissed) values["n_aimMissed"] = 1L
        values["n_downFrameUs"] = downFrameStartUs
        values["n_upFrameUs"] = upFrameStartUs
      }
    } else {
      if (firstDrawAfterTap <= 0) return emptyMap()
      values["firstDraw"] = firstDrawAfterTap - tapAt
      if (firstDrawEndAfterTap > 0) values["firstDrawEnd"] = firstDrawEndAfterTap - tapAt
      values["n_hz10"] = (refreshHz() * 10).toLong()
    }
    val w = mainLog?.window()
    if (w != null) {
      values["n_mainMsgs"] = w.messages.toLong()
      values["n_mainBusyUs"] = (w.busyMs * 1000).toLong()
      values["n_mainMaxUs"] = (w.maxMs * 1000).toLong()
      values["n_mainFrameUs"] = (w.frameMs * 1000).toLong()
      log("""{"form":"$form","bench":"mainlog","step":${JSONObject.quote(label)},"i":$i,"maxName":${JSONObject.quote(w.maxName)},"frameName":${JSONObject.quote(w.frameName)},"top":${JSONObject.quote(w.top)}}""")
    }
    return values
  }

  /** Dispatches [event] to the window; with `x=trace`, inside a trace section named [section]. */
  private fun dispatch(event: MotionEvent, section: String) {
    event.source = InputDevice.SOURCE_TOUCHSCREEN
    if (traceMarks) Trace.beginSection(section)
    try {
      window.decorView.dispatchTouchEvent(event)
    } finally {
      if (traceMarks) Trace.endSection()
    }
    event.recycle()
  }

  private fun result(
    bench: String,
    i: Int,
    tap: Long,
    seq: Int,
    marks: Map<String, Long> = recorder.take(seq),
    extra: Map<String, Long> = emptyMap(),
  ): String {
    val o = JSONObject().put("form", form).put("bench", bench).put("i", i).put("seq", seq)
    if (experiments.isNotEmpty()) o.put("x", experiments)
    // `n_*` are the guest's counters and summed durations (split experiment), not times; [extra]
    // holds values too (QuickJS's memory around the step). `u_*` are host times on the kit's one clock (microseconds, absolute):
    // the line carries them as microseconds from the UP (`drawnUs`, `drawnEndUs`). Every other mark is a guest or host time in
    // wall-clock milliseconds, from the UP in ms.
    val (values, times) = marks.entries.partition { it.key.startsWith("n_") || it.key.startsWith("u_") }
    for ((name, at) in times.sortedBy { it.value }) o.put(name, at - tap)
    for ((name, value) in values) {
      when {
        // Only the kit's forms (core, native) arm `upUs` at the UP; every other series is unchanged.
        name.startsWith("u_") -> if (b5Probes) o.put(name.removePrefix("u_"), value - upUs)
        // The calls' wall-clock ends are the input of the call-to-frame lookup below, not a result.
        name.startsWith("n_pce") -> Unit
        else -> o.put(name, value)
      }
    }
    for ((name, value) in extra) if (name != "n_downFrameUs" && name != "n_upFrameUs") o.put(name, value)
    if (core && b5Probes && isOpenStep(bench)) callEvidence(marks, extra).forEach { (name, value) -> o.put(name, value) }
    stepResults.getOrPut(bench) { mutableListOf() } += o
    return o.toString()
  }

  /**
   * B1's "call + emit" and B-3's landing, per open, from the host's frame log (README section 4): each preparation call the guest's
   * listener reported since the last open's tap is looked up as the frame that held it, and the frame in flight at the finger's
   * DOWN and at its UP is asked whether it was one of them. `n_landed` is 1 when the finger met a preparation: a call in flight at
   * the DOWN or the UP, or the container's `notPrepared` skip, or an entry the guest still had half done at the click.
   */
  private fun callEvidence(marks: Map<String, Long>, extra: Map<String, Long>): Map<String, Long> {
    val calls = (0 until KindCallSlots).mapNotNull { k ->
      val end = marks["n_pce$k"]
      val len = marks["n_pcm$k"]
      if (end != null && len != null) end to len else null
    }
    val log = ThreewayListener.frameLog
    val r = CallFrames.associate(calls, log, B5Clock.wallOffsetUs())
    val out = LinkedHashMap<String, Long>(CallFrames.fields(r))
    val downFrame = extra["n_downFrameUs"] ?: 0L
    val upFrame = extra["n_upFrameUs"] ?: 0L
    val downIn = downFrame != 0L && downFrame in r.callFrameStarts
    val upIn = upFrame != 0L && upFrame in r.callFrameStarts
    if (extra.containsKey("n_aimed")) {
      out["n_downInPrep"] = if (downIn) 1L else 0L
      out["n_upInPrep"] = if (upIn) 1L else 0L
      // How long the guest was still busy after the UP (the wait the tap saw): the frame in flight at the UP ends this long after it.
      if (upFrame != 0L) log.endOf(upFrame)?.let { out["n_upLeftUs"] = it - upUs }
    }
    // `notPrepared` over an entry that did not exist at the click is a fallback open (nothing was prepared), not a landing.
    val skippedNotPrepared = (extra["n_hNotPrepared"] ?: 0L) > 0 && (marks["n_atTap"] ?: 0L) >= 1L
    val halfDone = marks["n_atTap"] == 1L
    out["n_landed"] = if (downIn || upIn || skippedNotPrepared || halfDone) 1L else 0L
    return out
  }

  private fun log(line: String) {
    Log.i(TAG, line)
    logFileOnly(line)
  }

  /** The results file only (lines too long for logcat: the scrolling series' per-frame detail). */
  private fun logFileOnly(line: String) {
    runCatching { File(getExternalFilesDir(null), "threeway-results.txt").appendText("${System.currentTimeMillis()} $line\n") }
  }

  /** Which fixture API this process uses: `app` (LocalFixture, `--ez localApi true`) or `mac` (through adb reverse). */
  private val apiRoute: String get() = if (intent.getBooleanExtra("localApi", false)) "app" else "mac"

  @Suppress("DEPRECATION")
  private fun refreshHz(): Float = (if (Build.VERSION.SDK_INT >= 30) display else null)?.refreshRate ?: windowManager.defaultDisplay.refreshRate

  private fun phoneState(): String {
    val battery = registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
    val level = battery?.let { it.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) * 100 / it.getIntExtra(BatteryManager.EXTRA_SCALE, 100) }
    val plugged = battery?.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) ?: -1
    val temperature = (battery?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0) ?: 0) / 10.0
    val power = getSystemService(Context.POWER_SERVICE) as PowerManager
    val thermal = if (Build.VERSION.SDK_INT >= 29) power.currentThermalStatus else -1
    val metrics = resources.displayMetrics
    return "battery=$level% plugged=$plugged temperature=${temperature}C powerSave=${power.isPowerSaveMode} thermal=$thermal" +
      " refreshHz=${refreshHz()} density=${metrics.density} api=$apiRoute sdk=${Build.VERSION.SDK_INT}"
  }

  private companion object {
    const val TAG = "Threeway"

    // The screens' fixed geometry (ThreewayScreens.kt, index.html).
    const val ROWS_TOP_DP = 56f + 48f + 24f
    const val ROW_DP = 72f
    const val TAP_HOLD_MILLIS = 40L

    /** The forms' first navigation number minus one (NAV_BASE in ThreewayScreens.kt and index.html). */
    const val NAV_BASE = 100_000
    const val SETTLE_MILLIS = 2_000L

    /** NF5 B5: the test tag the core guest puts on its destination's root (CoreThreewayApp.kt), and how many calls an open reports. */
    const val DEST_TAG = "b5.dest"
    const val KindCallSlots = 8

    /** NF5 B5 (core form): the wait between an open's data drawn and its result line, for the container's reveal report. */
    const val REPORT_SETTLE_MILLIS = 150L

    /** NF5 B5 (core form): how long before the end of its pause a back's line is written, with what the guest did since (BackFrames). */
    const val AFTER_BACK_MARGIN_MILLIS = 100L

    /** Between a QuickJS memory read and the tap it precedes (memory reads only). */
    const val MEMORY_PAUSE_MILLIS = 300L

    val okHttp: OkHttpClient get() = ThreewayHttp.okHttp
  }
}

internal object ThreewayHttp {
  /**
   * The fixture API's host: on the Mac through `adb reverse`, or the app's own (LocalFixture, bound to
   * 127.0.0.1). Bench-only `x=ip4` asks for the literal 127.0.0.1 instead of `localhost` (no name lookup).
   */
  @Volatile private var apiHost = "localhost"
  val apiBase: String get() = "http://$apiHost:8491"

  /**
   * Bench-only `x=netlog`: OkHttp's [EventListener] timings for the process's first call (with
   * `prefetch`, the prefetch), and the fixture's bind, first accept and first request line, in the
   * cold line's `netEvents` (ms from the process start).
   */
  @Volatile var netLog = false
    private set
  private val firstCall = AtomicBoolean(false)

  /** From the activity's intent, or from the previous launch's (the prestart); before any request. */
  fun applyExperiments(experiments: String) {
    val set = experiments.split(',').map { it.trim() }.toSet()
    apiHost = if ("ip4" in set) "127.0.0.1" else "localhost"
    netLog = "netlog" in set
  }

  /** The app's one HTTP client, used by the native form directly and by the guest's HostHttp. */
  val okHttp: OkHttpClient by lazy {
    OkHttpClient.Builder().connectTimeout(10, TimeUnit.SECONDS).readTimeout(20, TimeUnit.SECONDS)
      .eventListenerFactory { if (netLog && firstCall.compareAndSet(false, true)) FirstCallEvents else OkEventListener.NONE }
      .build()
  }

  /** The first call's events (`x=netlog`), with the addresses each step used. */
  private object FirstCallEvents : OkEventListener() {
    private fun e(name: String) = ColdStart.netEvent(name)
    override fun callStart(call: OkCall) = e("callStart")
    override fun dnsStart(call: OkCall, domainName: String) = e("dnsStart($domainName)")
    override fun dnsEnd(call: OkCall, domainName: String, inetAddressList: List<InetAddress>) =
      e("dnsEnd(${inetAddressList.joinToString("|") { it.hostAddress.orEmpty() }})")
    override fun connectStart(call: OkCall, inetSocketAddress: InetSocketAddress, proxy: Proxy) = e("connectStart(${inetSocketAddress.address?.hostAddress})")
    override fun connectEnd(call: OkCall, inetSocketAddress: InetSocketAddress, proxy: Proxy, protocol: Protocol?) = e("connectEnd(${inetSocketAddress.address?.hostAddress})")
    override fun connectFailed(call: OkCall, inetSocketAddress: InetSocketAddress, proxy: Proxy, protocol: Protocol?, ioe: IOException) =
      e("connectFailed(${inetSocketAddress.address?.hostAddress},${ioe.javaClass.simpleName})")
    override fun requestHeadersEnd(call: OkCall, request: Request) = e("requestHeadersEnd")
    override fun responseHeadersEnd(call: OkCall, response: Response) = e("responseHeadersEnd(${response.code})")
    override fun callEnd(call: OkCall) = e("callEnd")
    override fun callFailed(call: OkCall, ioe: IOException) = e("callFailed(${ioe.javaClass.simpleName})")
  }
}

/** Marks per request or navigation, epoch ms; filled from the host, the guest and the page. */
internal class Recorder {
  private val marks = ConcurrentHashMap<Int, ConcurrentHashMap<String, Long>>()

  fun mark(seq: Int, name: String, atMillis: Long) {
    marks.getOrPut(seq) { ConcurrentHashMap() }[name] = atMillis
  }

  /** Adds `{"seq":{"name":ms}}` from the guest or the page. */
  fun addJson(json: String) {
    val o = JSONObject(json)
    for (seq in o.keys()) {
      val inner = o.getJSONObject(seq)
      for (name in inner.keys()) mark(seq.toInt(), name, inner.getLong(name))
    }
  }

  fun take(seq: Int): Map<String, Long> = marks.remove(seq) ?: emptyMap()

  fun peek(seq: Int): Map<String, Long> = marks[seq]?.toMap() ?: emptyMap()
}

/**
 * NF0's cold-start split (docs/THREE_WAY_BENCHMARK.md, "Cold start (NF0)"): when each point of the
 * process's start was first reached (epoch ms), logged once per process as a `"cold"` line when the
 * list's data is first drawn, in ms from the app's start (`Process.getStartUptimeMillis`, set at
 * bindApplication on Android 12, about 50 ms after the fork). Always on (a few map writes per process). Guest
 * only: the code load's steps (from the EventListener) and its module loads, summed.
 */
internal object ColdStart {
  private val marks = ConcurrentHashMap<String, Long>()

  /** Module loads (QuickJS loading each module's bytecode): count, summed ms and the slowest. */
  @Volatile var modules = 0
  @Volatile var moduleLoadNanos = 0L
  @Volatile var slowestModule = ""
  @Volatile var slowestModuleNanos = 0L

  /** Main-thread work measured once per process (NF4 `prestart`), logged as `n_<name>Ms` (fractional). */
  private val mainThread = ConcurrentHashMap<String, Long>()

  /** Records [name] once; returns true the first time. */
  fun mark(name: String): Boolean = marks.putIfAbsent(name, System.currentTimeMillis()) == null

  /** `x=netlog`'s events in order (epoch ms), from any thread. */
  private val netEvents = java.util.concurrent.ConcurrentLinkedQueue<Pair<String, Long>>()

  fun netEvent(name: String) {
    if (ThreewayHttp.netLog) netEvents.add(name to System.currentTimeMillis())
  }

  fun mainThreadNanos(name: String, nanos: Long) {
    mainThread.putIfAbsent(name, nanos)
  }

  /** Records [name], replacing an earlier value (the last occurrence). */
  fun markLast(name: String) {
    marks[name] = System.currentTimeMillis()
  }

  /** NF5 A6's facts about the launch (A6CachedFrame.kt): logged as strings; a later value replaces an earlier one. */
  private val notes = ConcurrentHashMap<String, String>()

  fun note(name: String, value: String) {
    notes[name] = value
  }

  /** The process start on the epoch clock: uptime and epoch advance together while the phone is awake. */
  fun processStartEpochMillis(): Long = System.currentTimeMillis() - (SystemClock.uptimeMillis() - Process.getStartUptimeMillis())

  fun line(form: String, requestMarks: Map<String, Long>): String {
    val processStart = processStartEpochMillis()
    val o = JSONObject().put("cold", form)
    val all = HashMap(marks)
    for ((name, at) in requestMarks) all.putIfAbsent(name, at)
    for ((name, at) in all.entries.sortedBy { it.value }) o.put(name, at - processStart)
    for ((name, value) in notes.entries.sortedBy { it.key }) o.put("a6_$name", value)
    if (modules > 0) {
      o.put("n_modules", modules).put("n_moduleLoadMs", moduleLoadNanos / 1_000_000)
        .put("slowestModule", slowestModule).put("n_slowestModuleMs", slowestModuleNanos / 1_000_000)
        .put("n_modulesFromAssets", ThreewayListener.modulesFromAssets)
    }
    for ((name, nanos) in mainThread) o.put("n_${name}Ms", nanos / 100_000 / 10.0)
    if (netEvents.isNotEmpty()) {
      // `x=netlog`: the events in ms from the process start, and the start on the epoch clock (to
      // line up with `dumpsys netpolicy`'s firewall log).
      o.put("netEvents", netEvents.joinToString(" ") { (name, at) -> "$name@${at - processStart}" })
        .put("n_processStartEpochMs", processStart)
    }
    return o.toString()
  }
}

/**
 * The guest's HTTP: the app's OkHttp client behind the `HostHttp` service (a minimal version of
 * the production-host template's OkHttpHostHttp: same base, same thread hop; no request policy).
 * Marks, on the host's clock: `hostIn` (the call arrived from the guest), `hostNet` (the body has
 * been read) and `hostOut` (returning to the guest).
 */
internal class BenchHostHttp(
  private val client: OkHttpClient,
  private val recorder: Recorder,
  private val prefetch: FirstRequestPrefetch? = null,
) : HostHttpProvider {
  override suspend fun execute(request: HttpRequest): HttpResponse {
    val seq = request.query["seq"]?.toIntOrNull() ?: -1
    recorder.mark(seq, "hostIn", System.currentTimeMillis())
    // NF4 `prefetch`: the host already sent this request; a failed or non-200 one is not used.
    val prefetched = prefetch?.take(request)?.let { runCatching { it.await() }.getOrNull() }?.takeIf { it.status == 200 }
    if (prefetched != null) recorder.mark(seq, "prefetched", System.currentTimeMillis())
    val response = prefetched ?: withContext(Dispatchers.IO) {
      send(client, request).also { recorder.mark(seq, "hostNet", System.currentTimeMillis()) }
    }
    return response.also { recorder.mark(seq, "hostOut", System.currentTimeMillis()) }
  }

  companion object {
    /** Blocking: the call and its body. */
    fun send(client: OkHttpClient, request: HttpRequest): HttpResponse {
      val url = ThreewayHttp.apiBase.toHttpUrl().newBuilder().apply {
        request.path.split('/').filter { it.isNotEmpty() }.forEach { addPathSegment(it) }
        request.query.forEach { (k, v) -> addQueryParameter(k, v) }
      }.build()
      return client.newCall(Request.Builder().url(url).method(request.method, null).build()).execute().use { response ->
        HttpResponse(status = response.code, body = response.body?.string().orEmpty(), headers = emptyMap())
      }
    }
  }
}

/** Serves the bundle from the APK's `assets/threeway/` by file name (no network for code). */
internal class AssetsHttpClient(private val assets: AssetManager) : ZiplineHttpClient() {
  override suspend fun download(url: String, requestHeaders: List<Pair<String, String>>): ByteString = withContext(Dispatchers.IO) {
    val name = url.substringAfterLast('/')
    // NF5 B5: the core guest's urls carry `/core/` (ThreewayGuest.CORE_MANIFEST_URL); its bundle is in assets/threewaycore.
    val dir = if ("/core/" in url) "threewaycore" else "threeway"
    assets.open("$dir/$name").use { it.readBytes().toByteString() }
  }
}

/** The guest's code load and bridge: reports `sendChanges` returning, and logs failures. */
internal object ThreewayListener : EventListener.Factory {
  @Volatile var onSendChangesEnd: (() -> Unit)? = null

  /** NF5 A6: the loaded manifest at `codeLoadSuccess` (the release identity, 2.8), on Zipline's thread. */
  @Volatile var onCodeLoaded: ((ZiplineManifest) -> Unit)? = null

  /** NF5 A6b `loadfirst`: the frame's composition waits for the code load to start (this fires, or was set before). */
  @Volatile var onCodeLoadStart: (() -> Unit)? = null
  @Volatile var codeLoadStarted = false

  /** The process's last loaded manifest, for a handler set after a prestarted load (NF4 `prestart`). */
  @Volatile var lastManifest: ZiplineManifest? = null

  /** Whether this process's code load read the modules from assets (an empty cache) or the cache. */
  @Volatile var modulesFromAssets = 0

  /** The `gc<MiB>` experiment: QuickJS's GC threshold, set when the Zipline is created; null = QuickJS's default. */
  @Volatile var gcThresholdBytes: Long? = null

  /** The `gc<MiB>`/`gcoff` experiment in [experiments] (comma-separated), in bytes; null = none. */
  fun gcThresholdBytes(experiments: String): Long? = experiments.split(',').map { it.trim() }.firstNotNullOfOrNull {
    if (it == "gcoff") -1L else Regex("gc(\\d+)").matchEntire(it)?.groupValues?.get(1)?.toLong()?.let { mib -> mib * 1024 * 1024 }
  }

  /** What the listener does for the run's [experiments]; before Zipline starts (the activity, or the prestart). */
  fun applyExperiments(experiments: String) {
    gcThresholdBytes = gcThresholdBytes(experiments)
    traceCalls = "trace" in experiments.split(',').map { it.trim() }
    recordFrameStats = "core" in experiments.split(',').map { it.trim() }
  }

  /** The guest's Zipline (for memory reads and the scrolling series' counters), on its thread only. */
  @Volatile var zipline: Zipline? = null

  /**
   * The scrolling series: the guest's frames while [recordGuestFrames], each `[start ns, duration
   * ns, 1 if the frame sent a change batch]`. `AppLifecycle.sendFrame` is synchronous: the guest
   * composes and sends its batch inside it.
   */
  @Volatile var recordGuestFrames = false

  /**
   * NF5 B5 (`x=core`): every guest frame (call + the batch it sends), with its start and end on [B5Clock], goes into [frameLog]; the
   * bench reads windows of it at each tap, looks up the frame that held each preparation call, and asks what was in flight at a tap
   * (B5Probes.kt). [onFrameStart] and [onFrameEnd] (Zipline thread) are the aimed tap's signals. Costs two clock reads and an add.
   */
  @Volatile var recordFrameStats = false
  val frameLog = FrameLog()
  @Volatile var onFrameStart: ((startUs: Long) -> Unit)? = null
  @Volatile var onFrameEnd: ((startUs: Long, endUs: Long) -> Unit)? = null
  @Volatile private var b5FrameStartUs = 0L

  /**
   * `x=trace`: a trace section around every non-suspending call into or out of the guest (set before
   * Zipline starts). Suspending calls are skipped: they can overlap or end on another thread, which
   * would mis-nest synchronous sections.
   */
  @Volatile var traceCalls = false
  val guestFrames = CopyOnWriteArrayList<LongArray>()
  private var frameChanges = false

  /** While recording: the start of the guest frame in progress (0 = none), and the end of the last one (System.nanoTime). */
  @Volatile var guestFrameStartNs = 0L
  @Volatile var lastGuestFrameEndNs = 0L

  override fun create(app: TreehouseApp<*>, manifestUrl: String?): EventListener = object : EventListener() {
    override fun codeLoadStart(): Any? {
      ColdStart.mark("codeLoadStart")
      codeLoadStarted = true
      onCodeLoadStart?.invoke()
      return null
    }

    override fun manifestReady(manifest: ZiplineManifest) {
      ColdStart.mark("manifestReady")
    }

    override fun moduleLoadStart(moduleId: String): Any? {
      ColdStart.mark("firstModuleLoadStart")
      return System.nanoTime()
    }

    override fun moduleLoadEnd(moduleId: String, startValue: Any?) {
      ColdStart.markLast("lastModuleLoadEnd")
      val took = System.nanoTime() - (startValue as? Long ?: return)
      ColdStart.modules++
      ColdStart.moduleLoadNanos += took
      if (took > ColdStart.slowestModuleNanos) {
        ColdStart.slowestModuleNanos = took
        ColdStart.slowestModule = moduleId
      }
    }

    override fun mainFunctionStart(applicationName: String): Any? {
      ColdStart.mark("mainStart")
      return null
    }

    override fun mainFunctionEnd(applicationName: String, startValue: Any?) {
      ColdStart.mark("mainEnd")
    }

    @OptIn(EngineApi::class)
    override fun ziplineCreated(zipline: Zipline) {
      ColdStart.mark("ziplineCreated")
      ThreewayListener.zipline = zipline
      val quickJs = zipline.quickJs
      val default = quickJs.gcThreshold
      gcThresholdBytes?.let { quickJs.gcThreshold = it }
      Log.i("Threeway", "ziplineCreated gcThreshold default=$default now=${quickJs.gcThreshold} memoryLimit=${quickJs.memoryLimit}")
    }

    override fun callStart(call: Call): Any? {
      if (traceCalls && !call.function.signature.startsWith("suspend ")) {
        val name = call.function.signature.substringAfter("fun ").substringBefore('(')
        val size = (call.args.firstOrNull() as? List<*>)?.size
        Trace.beginSection(if (size != null) "zl:$name n=$size" else "zl:$name")
      }
      if (!(recordGuestFrames || recordFrameStats) || !call.function.signature.startsWith("fun sendFrame(")) return null
      frameChanges = false
      if (recordFrameStats) {
        val us = B5Clock.nowUs()
        b5FrameStartUs = us
        frameLog.begin(us)
        onFrameStart?.invoke(us)
      }
      return System.nanoTime().also { guestFrameStartNs = it }
    }

    override fun downloadStart(url: String): Any? {
      if (!url.endsWith("manifest.zipline.json")) modulesFromAssets++
      return null
    }

    override fun codeLoadSuccess(manifest: ZiplineManifest, zipline: Zipline, startValue: Any?) {
      ColdStart.mark("codeLoadSuccess")
      Log.i("Threeway", "codeLoadSuccess modules=${manifest.modules.size} modulesFromAssets=$modulesFromAssets")
      lastManifest = manifest
      onCodeLoaded?.invoke(manifest)
    }

    override fun codeLoadFailed(exception: Exception, startValue: Any?) {
      Log.e("Threeway", "codeLoadFailed", exception)
    }

    override fun uncaughtException(exception: Throwable) {
      Log.e("Threeway", "uncaughtException", exception)
    }

    override fun callEnd(call: Call, result: CallResult, startValue: Any?) {
      if (traceCalls && !call.function.signature.startsWith("suspend ")) Trace.endSection()
      if ("sendChanges" in call.function.signature) {
        ColdStart.mark("firstBatchSent")
        frameChanges = true
        onSendChangesEnd?.invoke()
      }
      if (startValue is Long) {
        val end = System.nanoTime()
        if (recordGuestFrames) guestFrames += longArrayOf(startValue, end - startValue, if (frameChanges) 1L else 0L)
        if (recordFrameStats) {
          val endUs = B5Clock.nowUs()
          frameLog.end(endUs)
          onFrameEnd?.invoke(b5FrameStartUs, endUs)
        }
        lastGuestFrameEndNs = end
        guestFrameStartNs = 0L
      }
    }
  }

  override fun close() {}
}
