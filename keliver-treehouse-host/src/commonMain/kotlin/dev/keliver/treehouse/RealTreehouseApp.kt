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
import dev.keliver.compose.ExperimentalKeliverHostFeaturesApi
import dev.keliver.leaks.LeakDetector
import dev.keliver.protocol.host.HostProtocol
import kotlin.concurrent.Volatile
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.filterNot
import kotlinx.coroutines.flow.mapNotNull
import kotlinx.coroutines.flow.onCompletion
import kotlinx.coroutines.flow.onEach
import okio.FileSystem
import okio.Path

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

  /** Read once: [Spec.maxTreeWeight]. */
  private val maxTreeWeight: Int = spec.maxTreeWeight

  private val turns = GuestTurns()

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
        .onCompletion { unclaimed.toList().forEach { it.closeUnlessLost() } }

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
      maxTreeWeight = maxTreeWeight,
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
    // Remove once the fork can close such an engine safely (1.28.0-keliver.3).
    if (refuses(manifestUrl = null, eventListenerFactory)) return emptyFlow()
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
        guard = GuestGuard(guestLimits, turns, abandoned = factory.abandonedEngines),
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
      manifestUrlFlow = spec.manifestUrl.filterNot { refuses(it, eventListenerFactory) },
      serializersModule = spec.serializersModule,
      freshnessChecker = spec.freshnessChecker,
    ) { zipline ->
      unclaimed += zipline
      spec.bindServices(this, zipline)
    }
  }

  // Remove once the fork can close such an engine safely (1.28.0-keliver.3).
  /**
   * Whether this process loads no more code (see [AbandonedEngines]), told as a load that failed. Before Zipline starts one: after a failure
   * it no longer keeps that bundle's files in its cache, and the next start may need them. A load that is under way ends in
   * [RealEventPublisher], once it has its manifest.
   */
  private fun refuses(manifestUrl: String?, eventListenerFactory: EventListener.Factory): Boolean {
    if (!factory.abandonedEngines.any) return false
    factory.platform.logDebug("$name: ${AbandonedEngines.REFUSAL}")
    val listener = eventListenerFactory.create(this, manifestUrl)
    listener.codeLoadFailed(GuestLimitException(AbandonedEngines.REFUSAL, cause = null), listener.codeLoadStart())
    return true
  }

  /**
   * Returns null if this app was closed while the code was loading: the code is dropped and its
   * [zipline] closed here, on the Zipline dispatcher. That is not a failure of the code.
   */
  @OptIn(ExperimentalKeliverHostFeaturesApi::class)
  internal fun createCodeSession(zipline: Zipline): ZiplineCodeSession<A>? {
    val spec = spec ?: run {
      zipline.closeUnlessLost()
      return null
    }
    val appService = spec.create(zipline)

    // Extract the RealEventPublisher() created in ziplineFlow().
    val eventListener = zipline.eventListener as RealEventPublisher.ZiplineEventListener
    val eventPublisher = eventListener.eventPublisher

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
      hostFeatures = @OptIn(ExperimentalKeliverHostFeaturesApi::class) spec.hostFeatures,
      hostSignals = @OptIn(ExperimentalKeliverHostFeaturesApi::class) hostSignals,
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
    internal val abandonedEngines: AbandonedEngines = AbandonedEngines.process,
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

// Remove once the fork can close such an engine safely (1.28.0-keliver.3).
/**
 * Closes this Zipline, unless its engine may not be closed (see [GuestGuard.engineIsLost]). Then it is only told as closed; nothing calls the
 * guest any more. The host services bound to it are not closed: only Zipline itself can do that, and it closes the engine with them.
 */
internal fun Zipline.closeUnlessLost() {
  val listener = eventListener as? RealEventPublisher.ZiplineEventListener
  if (listener?.eventPublisher?.engineIsLost == true) listener.ziplineClosed(this) else close()
}
