/*
 * Copyright (C) 2022 Square, Inc.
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
package dev.keliver.treehouse

import app.cash.zipline.EventListener as ZiplineEventListener
import app.cash.zipline.Zipline
import app.cash.zipline.loader.LoadResult
import app.cash.zipline.loader.LoaderEventListener
import app.cash.zipline.loader.ManifestVerifier
import app.cash.zipline.loader.ZiplineHttpClient
import app.cash.zipline.loader.ZiplineLoader
import dev.keliver.RedwoodCodegenApi
import dev.keliver.compose.ExperimentalKeliverHostFeaturesApi
import dev.keliver.compose.KeliverHostFeatures
import dev.keliver.leaks.LeakDetector
import dev.keliver.protocol.host.HostProtocol
import kotlin.concurrent.Volatile
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.mapNotNull
import kotlinx.coroutines.flow.onCompletion
import kotlinx.coroutines.flow.onEach
import okio.FileSystem
import okio.Path

@OptIn(KeliverFrameFoldApi::class)
internal class RealTreehouseApp<A : AppService> private constructor(
  private val factory: Factory,
  private val appScope: CoroutineScope,
  spec: Spec<A>,
  platformDispatchers: TreehouseDispatchers,
  eventListenerFactory: EventListener.Factory,
  private val leakDetector: LeakDetector,
  private val hostProtocolFactory: HostProtocol.Factory,
) : TreehouseApp<A>() {
  private val guestLimits = GuestLimits(turnMillis = spec.guestTurnLimitMillis, memoryBytes = spec.guestMemoryLimitBytes)

  init {
    // Read once: the process's one limit (TreeWeightLimit), refused here when it is not positive; another value than the one in
    // use is logged and the one in use stays.
    spec.maxTreeWeight?.let { value -> TreeWeightLimit.setFromSpec(value, spec.name)?.let(factory.platform::logDebug) }
  }

  private val turns = GuestTurns()

  private val guestFiles = GuestFiles()

  private val ziplineThread: CoroutineDispatcher = platformDispatchers.zipline

  override val dispatchers: TreehouseDispatchers = object : TreehouseDispatchers by platformDispatchers {
    override val zipline = ziplineThread.countingTurns(turns)
  }

  /** Non-null until this app is closed. This property is confined to [TreehouseDispatchers.ui]. */
  private var eventListenerFactory: EventListener.Factory? = eventListenerFactory

  /** The newest load's Ziplines that no code session has taken over. For tests. */
  internal var unclaimedZiplines: List<Zipline> = emptyList()
    private set

  private val codeHost = object : CodeHost<A>(
    dispatchers = dispatchers,
    appScope = appScope,
    stateStore = factory.stateStore,
    eventListenerFactory = eventListenerFactory,
  ) {
    override fun codeUpdatesFlow(
      eventListenerFactory: EventListener.Factory,
    ): Flow<CodeSession<A>> {
      // Ziplines the loader made that no code session has taken over. A collector that is cancelled
      // (stop, restart, close) never sees what the loader had already sent it, so nothing else
      // closes those. A Zipline that is closed anyway, as after a failed load, leaves the list.
      // Confined to the Zipline dispatcher.
      val unclaimed = mutableListOf<Zipline>()
      unclaimedZiplines = unclaimed
      val loadResults = ziplineFlow(eventListenerFactory, unclaimed)
        .onEach { if (it is LoadResult.Success) unclaimed -= it.zipline }
        // A copy: closing a Zipline removes it from the list.
        .onCompletion { unclaimed.toList().forEach { it.close() } }

      return loadResults.mapNotNull { loadResult ->
        when (loadResult) {
          is LoadResult.Failure -> {
            null // EventListener already notified.
          }

          is LoadResult.Success -> {
            createCodeSession(loadResult.zipline)
          }
        }
      }
    }
  }

  /**
   * Null once this app is closed. Written on [TreehouseDispatchers.ui] and read on the Zipline
   * dispatcher, so it is volatile, and each reader reads it once into a local.
   */
  @Volatile
  private var spec: Spec<A>? = spec

  override val name: String = spec.name

  override val zipline: StateFlow<Zipline?>
    get() = codeHost.zipline

  @RedwoodCodegenApi
  override suspend fun bundledFile(sha256: String): String? = guestFiles.read(sha256)

  private var loggedContentAfterClose = false

  override fun createContent(source: TreehouseContentSource<A>): Content {
    start()
    if (spec == null && !loggedContentAfterClose) {
      loggedContentAfterClose = true
      factory.platform.logDebug("createContent on the closed app $name: it will never show code")
    }

    return TreehouseAppContent(
      codeHost = codeHost,
      dispatchers = dispatchers,
      source = source,
      leakDetector = leakDetector,
    )
  }

  override fun start() {
    codeHost.start()
  }

  override fun stop() {
    codeHost.stop()
  }

  override fun restart() {
    codeHost.restart()
  }

  /**
   * Continuously polls for updated code, and emits a new [LoadResult] instance when new code is
   * found.
   */
  private fun ziplineFlow(
    eventListenerFactory: EventListener.Factory,
    unclaimed: MutableList<Zipline>,
  ): Flow<LoadResult> {
    val spec = spec ?: return emptyFlow() // Closed before the load began.
    val scopeFailures = ScopeFailures()
    var loader = ZiplineLoader(
      dispatcher = ziplineThread.countingTurns(turns, scopeFailures),
      manifestVerifier = factory.manifestVerifier,
      httpClient = factory.httpClient,
    )

    loader.concurrentDownloads = factory.concurrentDownloads

    // Adapt [EventListener.Factory] to a [ZiplineEventListener.Factory]
    val ziplineEventListenerFactory = ZiplineEventListener.Factory { _, manifestUrl ->
      val eventListener = eventListenerFactory.create(this@RealTreehouseApp, manifestUrl)
      RealEventPublisher(
        listener = eventListener,
        onZiplineClosed = { unclaimed -= it },
        guard = GuestGuard(guestLimits, turns),
        scopeFailures = scopeFailures,
      ).ziplineEventListener
    }
    loader = loader.withEventListenerFactory(ziplineEventListenerFactory)

    if (!spec.loadCodeFromNetworkOnly) {
      loader = loader.withCache(
        cache = factory.cache.value,
        cacheDispatcher = factory.ziplineLoaderDispatcher.limitedParallelism(1),
      )

      if (factory.embeddedFileSystem != null && factory.embeddedDir != null) {
        loader = loader.withEmbedded(
          embeddedFileSystem = factory.embeddedFileSystem,
          embeddedDir = factory.embeddedDir,
        )
      }
    }

    return loader.load(
      applicationName = spec.name,
      manifestUrlFlow = spec.manifestUrl,
      serializersModule = spec.serializersModule,
      freshnessChecker = spec.freshnessChecker,
    ) { zipline ->
      unclaimed += zipline
      spec.bindServices(this, zipline)
    }
  }

  /**
   * Returns null if this app was closed while the code was loading: the code is dropped and its
   * [zipline] closed here, on the Zipline dispatcher. That is not a failure of the code.
   *
   * Null too when the app's own [Spec.create] (or another of its callbacks here) throws. No code session
   * has the [zipline] yet and the scope this runs in has no handler, so the exception would leak the one
   * and end the process: the Zipline is closed, and the exception told as a failed load.
   */
  internal fun createCodeSession(zipline: Zipline): ZiplineCodeSession<A>? {
    val spec = spec ?: run {
      zipline.close()
      return null
    }
    // Extract the RealEventPublisher() created in ziplineFlow().
    val eventPublisher = (zipline.eventListener as RealEventPublisher.ZiplineEventListener).eventPublisher

    try {
      return createCodeSession(spec, zipline, eventPublisher)
    } catch (e: Throwable) {
      zipline.close()
      if (e !is Exception) throw e // An Error is no failed load: it ends the process, as anywhere in the host.
      if (this.spec != null) eventPublisher.onCreateFailed(e) // Closed meanwhile: dropped.
      return null
    }
  }

  @OptIn(ExperimentalKeliverHostFeaturesApi::class)
  private fun createCodeSession(spec: Spec<A>, zipline: Zipline, eventPublisher: RealEventPublisher): ZiplineCodeSession<A> {
    val appService = spec.create(zipline)

    val hostProtocol = hostProtocolFactory.create(
      json = zipline.json,
      mismatchHandler = eventPublisher.widgetProtocolMismatchHandler,
    )

    return ZiplineCodeSession(
      dispatchers = dispatchers,
      eventPublisher = eventPublisher,
      frameClockFactory = factory.frameClockFactory,
      appService = appService,
      zipline = zipline,
      appScope = appScope,
      leakDetector = leakDetector,
      hostProtocol = hostProtocol,
      hostFeatures =
      @OptIn(ExperimentalKeliverHostFeaturesApi::class)
      spec.hostFeatures
        +
        libraryFeatures,
      hostSignals = @OptIn(ExperimentalKeliverHostFeaturesApi::class) hostSignals,
      guestFiles = guestFiles,
    )
  }

  override fun close() {
    dispatchers.checkUi()
    // Already closed: the first call releases the Zipline thread, when its loads have ended.
    if (spec == null) return

    spec = null
    codeHost.close()
    eventListenerFactory?.close()
    eventListenerFactory = null
    stop()
    // Not yet: a load that is still finishing needs the Zipline thread to close what it made.
    codeHost.whenLoadsEnd(dispatchers::close)
  }

  private companion object {
    /**
     * What every host built on this library does without a line of its own, so an app that only raises its Keliver version has it
     * too: `TreehouseContent` and the core renderers draw the guest's own pictures (docs/COMPOSE_GENERATOR_DESIGN.md §61).
     */
    @OptIn(ExperimentalKeliverHostFeaturesApi::class)
    val libraryFeatures: Set<String> = setOf(KeliverHostFeatures.OWN_PICTURES_1)
  }

  class Factory internal constructor(
    internal val platform: TreehousePlatform,
    internal val httpClient: ZiplineHttpClient,
    internal val frameClockFactory: FrameClock.Factory,
    internal val manifestVerifier: ManifestVerifier,
    internal val embeddedFileSystem: FileSystem?,
    internal val embeddedDir: Path?,
    private val cacheName: String,
    private val cacheMaxSizeInBytes: Long,
    internal val ziplineLoaderDispatcher: CoroutineDispatcher,
    private val loaderEventListener: LoaderEventListener,
    internal val concurrentDownloads: Int,
    internal val stateStore: StateStore,
    private val leakDetector: LeakDetector,
    private val hostProtocolFactory: HostProtocol.Factory,
  ) : TreehouseApp.Factory {
    init {
      platform.logDebug(HOST_BUILD_LINE)
    }

    /** This is lazy to avoid initializing the cache on the thread that creates this launcher. */
    internal val cache = lazy {
      platform.newCache(
        name = cacheName,
        maxSizeInBytes = cacheMaxSizeInBytes,
        loaderEventListener = loaderEventListener,
      )
    }

    override fun <A : AppService> create(
      appScope: CoroutineScope,
      spec: Spec<A>,
      eventListenerFactory: EventListener.Factory,
    ): TreehouseApp<A> = RealTreehouseApp(
      factory = this,
      appScope = appScope,
      spec = spec,
      platformDispatchers = platform.newDispatchers(spec.name),
      eventListenerFactory = eventListenerFactory,
      leakDetector = leakDetector,
      hostProtocolFactory = hostProtocolFactory,
    )

    override fun close() {
      if (cache.isInitialized()) {
        cache.value.close()
      }
    }
  }
}
