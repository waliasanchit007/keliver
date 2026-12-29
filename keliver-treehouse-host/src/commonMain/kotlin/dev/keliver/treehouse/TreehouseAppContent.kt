/*
 * Copyright (C) 2023 Square, Inc.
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
@file:OptIn(KeliverFrameFoldApi::class, KeliverGuestStateApi::class, dev.keliver.RedwoodCodegenApi::class)

package dev.keliver.treehouse

import app.cash.zipline.ZiplineScope
import dev.keliver.leaks.LeakDetector
import dev.keliver.protocol.Change
import dev.keliver.protocol.EventSink
import dev.keliver.protocol.KeliverFrameMarksApi
import dev.keliver.protocol.host.HostProtocolAdapter
import dev.keliver.protocol.host.UiChange
import dev.keliver.protocol.host.UiEvent
import dev.keliver.protocol.host.UiEventSink
import dev.keliver.treehouse.Content.State
import dev.keliver.ui.BackGestureEvent
import dev.keliver.ui.OnBackPressedCallback
import dev.keliver.ui.OnBackPressedDispatcher
import dev.keliver.ui.UiConfiguration
import dev.keliver.widget.EventBatch
import kotlin.concurrent.Volatile
import kotlin.concurrent.atomics.AtomicReference
import kotlin.concurrent.atomics.ExperimentalAtomicApi
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.DelicateCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine

private class InternalState<A : AppService>(
  val viewState: ViewState,
  val codeState: CodeState<A>,
) {
  init {
    require(viewState != ViewState.None || codeState !is CodeState.Running)
  }
}

private sealed interface ViewState {
  object None : ViewState

  data class Preloading(
    val onBackPressedDispatcher: OnBackPressedDispatcher,
    val uiConfiguration: StateFlow<UiConfiguration>,
  ) : ViewState

  data class Bound(
    val view: TreehouseView<*>,
  ) : ViewState
}

private sealed interface CodeState<A : AppService> {
  val loadCount: Int
  val lastUncaughtException: Throwable?

  class Idle<A : AppService>(
    override val loadCount: Int,
    override val lastUncaughtException: Throwable?,
  ) : CodeState<A>

  class Running<A : AppService>(
    override val loadCount: Int,
    override val lastUncaughtException: Throwable?,
    val viewContentCodeBinding: ViewContentCodeBinding<A>,
    val changesAwaitingInitViewSize: Int = 0,
    val deliveredChangeCount: Int = 0,
  ) : CodeState<A>

  fun asState() = State(
    attached = this is Running,
    loadCount = loadCount,
    deliveredChangeCount = (this as? Running)?.deliveredChangeCount ?: 0,
    uncaughtException = lastUncaughtException,
  )
}

internal class TreehouseAppContent<A : AppService>(
  private val codeHost: CodeHost<A>,
  private val dispatchers: TreehouseDispatchers,
  private val source: TreehouseContentSource<A>,
  private val leakDetector: LeakDetector,
) : Content,
  CodeHost.Listener<A>,
  CodeSession.Listener<A> {
  private val internalStateFlow = MutableStateFlow<InternalState<A>>(
    InternalState(ViewState.None, CodeState.Idle(0, null)),
  )

  private val externalStateFlow = MutableStateFlow(
    State(
      loadCount = 0,
      attached = false,
      deliveredChangeCount = 0,
    ),
  )

  override val state: StateFlow<State>
    get() = externalStateFlow

  /** The view's; null while only preloaded. Only accessed on [TreehouseDispatchers.ui]. */
  private var guestStateKeeper: GuestStateKeeper? = null

  override fun preload(
    onBackPressedDispatcher: OnBackPressedDispatcher,
    uiConfiguration: StateFlow<UiConfiguration>,
  ) {
    dispatchers.checkUi()
    val previousState = internalStateFlow.value

    if (previousState.viewState == ViewState.Preloading(onBackPressedDispatcher, uiConfiguration)) {
      return // Idempotent.
    }

    check(previousState.viewState is ViewState.None)

    val nextViewState = ViewState.Preloading(onBackPressedDispatcher, uiConfiguration)

    // Start the code if necessary.
    val codeSession = codeHost.codeSession
    val nextCodeState = when {
      previousState.codeState is CodeState.Idle && codeSession != null -> {
        val newLoadCount = previousState.codeState.loadCount + 1
        CodeState.Running(
          loadCount = newLoadCount,
          lastUncaughtException = previousState.codeState.lastUncaughtException,
          viewContentCodeBinding = startViewCodeContentBinding(
            codeSession = codeSession,
            onBackPressedDispatcher = onBackPressedDispatcher,
            firstUiConfiguration = uiConfiguration,
          ),
        )
      }

      // The code crashed, perhaps with another content: no code comes, and this one's state says why.
      previousState.codeState is CodeState.Idle -> CodeState.Idle(
        loadCount = previousState.codeState.loadCount,
        lastUncaughtException = codeHost.crash ?: previousState.codeState.lastUncaughtException,
      )

      else -> previousState.codeState
    }

    // Ask to get notified when code is ready.
    codeHost.addListener(this)

    internalStateFlow.value = InternalState(nextViewState, nextCodeState)
    externalStateFlow.value = nextCodeState.asState()
  }

  override fun bind(view: TreehouseView<*>) {
    dispatchers.checkUi()

    if (internalStateFlow.value.viewState == ViewState.Bound(view)) return // Idempotent.

    // Before the code starts, which preload does when it is there already: the guest takes its state as it starts.
    guestStateKeeper = view.guestState
    preload(view.onBackPressedDispatcher, view.uiConfiguration)

    val previousState = internalStateFlow.value
    val previousViewState = previousState.viewState
    val previousCodeState = previousState.codeState

    check(previousViewState is ViewState.Preloading)

    val nextViewState = ViewState.Bound(view)

    // Make sure we're showing something in the view; either loaded code or a spinner to show that
    // code is coming.
    when (previousCodeState) {
      is CodeState.Idle -> {
        // The code may have failed while there was no view to tell, or with another content of the same app.
        val crash = codeHost.crash
        if (crash != null) view.showCrashed(crash, codeHost) else view.showLoading()
      }

      is CodeState.Running -> {
        previousCodeState.viewContentCodeBinding.initView(view, mustUpdateView = true)
      }
    }

    val nextCodeState = internalStateFlow.value.codeState
    internalStateFlow.value = InternalState(nextViewState, nextCodeState)
    externalStateFlow.value = nextCodeState.asState()
  }

  override fun unbind() {
    dispatchers.checkUi()

    val previousState = internalStateFlow.value
    val previousViewState = previousState.viewState
    val previousCodeState = previousState.codeState

    if (previousViewState is ViewState.None) return // Idempotent.

    val nextViewState = ViewState.None
    val nextCodeState = CodeState.Idle<A>(
      loadCount = previousCodeState.loadCount,
      lastUncaughtException = previousCodeState.lastUncaughtException,
    )

    // Cancel the code if necessary.
    codeHost.removeListener(this)
    guestStateKeeper = null
    if (previousCodeState is CodeState.Running) {
      val binding = previousCodeState.viewContentCodeBinding
      binding.cancel(null)
      binding.codeSession.removeListener(this)
    }

    internalStateFlow.value = InternalState(nextViewState, nextCodeState)
    externalStateFlow.value = nextCodeState.asState()
  }

  override fun codeSessionChanged(next: CodeSession<A>) {
    dispatchers.checkUi()

    val previousState = internalStateFlow.value
    val viewState = previousState.viewState
    val previousCodeState = previousState.codeState

    val onBackPressedDispatcher = when (viewState) {
      is ViewState.Preloading -> viewState.onBackPressedDispatcher
      is ViewState.Bound -> viewState.view.onBackPressedDispatcher
      else -> error("unexpected receiveCodeSession with no view bound and no preload")
    }

    val uiConfiguration = when (viewState) {
      is ViewState.Preloading -> viewState.uiConfiguration
      is ViewState.Bound -> viewState.view.uiConfiguration
      else -> error("unexpected receiveCodeSession with no view bound and no preload")
    }

    val newLoadCount = previousCodeState.loadCount + 1
    val nextCodeState = CodeState.Running(
      loadCount = newLoadCount,
      lastUncaughtException = previousState.codeState.lastUncaughtException,
      viewContentCodeBinding = startViewCodeContentBinding(
        codeSession = next,
        onBackPressedDispatcher = onBackPressedDispatcher,
        firstUiConfiguration = uiConfiguration,
      ),
    )

    // If we have a view, tell the new binding about it.
    if (viewState is ViewState.Bound) {
      nextCodeState.viewContentCodeBinding.initView(viewState.view, mustUpdateView = false)
    }

    // If we replaced an old binding, cancel that old binding.
    if (previousCodeState is CodeState.Running) {
      val binding = previousCodeState.viewContentCodeBinding
      binding.cancel(null)
      binding.codeSession.removeListener(this)
    }

    internalStateFlow.value = InternalState(viewState, nextCodeState)
    externalStateFlow.value = nextCodeState.asState()
  }

  override fun onUncaughtException(codeSession: CodeSession<A>, exception: Throwable) {
    codeSessionStopped(exception = exception)
  }

  override fun onStop(codeSession: CodeSession<A>) {
    codeSessionStopped(exception = null)
  }

  /**
   * If the code crashes or is unloaded, show an error on the UI and cancel the UI binding. This
   * sets the code state back to idle.
   */
  private fun codeSessionStopped(exception: Throwable?) {
    dispatchers.checkUi()

    val previousState = internalStateFlow.value
    val viewState = previousState.viewState
    val previousCodeState = previousState.codeState

    // This listener should only fire if we're actively running code.
    require(previousCodeState is CodeState.Running)

    // Cancel the UI binding to the canceled code.
    val binding = previousCodeState.viewContentCodeBinding
    binding.cancel(exception)
    binding.codeSession.removeListener(this)

    val nextCodeState = CodeState.Idle<A>(
      loadCount = previousCodeState.loadCount,
      lastUncaughtException = exception,
    )
    internalStateFlow.value = InternalState(viewState, nextCodeState)
    externalStateFlow.value = nextCodeState.asState()
  }

  /** This function may only be invoked on [TreehouseDispatchers.ui]. */
  private fun startViewCodeContentBinding(
    codeSession: CodeSession<A>,
    onBackPressedDispatcher: OnBackPressedDispatcher,
    firstUiConfiguration: StateFlow<UiConfiguration>,
  ): ViewContentCodeBinding<A> {
    dispatchers.checkUi()
    codeSession.addListener(this)

    return ViewContentCodeBinding(
      codeHost = codeHost,
      dispatchers = dispatchers,
      contentSource = source,
      internalStateFlow = internalStateFlow,
      externalStateFlow = externalStateFlow,
      codeSession = codeSession,
      onBackPressedDispatcher = onBackPressedDispatcher,
      firstUiConfiguration = firstUiConfiguration,
      leakDetector = leakDetector,
      guestStateKeeper = guestStateKeeper,
    ).apply {
      start()
    }
  }
}

/**
 * Connects a [TreehouseView], a [TreehouseContentSource], and a [CodeSession].
 *
 * The TreehouseView may not be known immediately, as in [Content.preload].
 *
 * Canceled by [TreehouseAppContent] if the view is unbound from its content, or if the code is
 * updated.
 *
 * This aggressively manages the lifecycle of the widget, breaking widget reachability when the
 * binding is canceled. It uses a single [ZiplineScope] for all Zipline services consumed by this
 * binding.
 */
private class ViewContentCodeBinding<A : AppService>(
  codeHost: CodeHost<A>,
  val dispatchers: TreehouseDispatchers,
  contentSource: TreehouseContentSource<A>,
  val internalStateFlow: MutableStateFlow<InternalState<A>>,
  val externalStateFlow: MutableStateFlow<State>,
  val codeSession: CodeSession<A>,
  private val onBackPressedDispatcher: OnBackPressedDispatcher,
  firstUiConfiguration: StateFlow<UiConfiguration>,
  private val leakDetector: LeakDetector,
  /** Only accessed on [TreehouseDispatchers.ui]. Null after [cancel]. */
  private var guestStateKeeper: GuestStateKeeper?,
) : ChangesSinkService,
  TreehouseView.SaveCallback,
  ZiplineTreehouseUi.Host {

  /** Only accessed on [TreehouseDispatchers.ui]. Null after [cancel]. */
  private var codeHostOrNull: CodeHost<A>? = codeHost

  private val stateStore: StateStore = codeHost.stateStore

  private val uiConfigurationFlow = SequentialStateFlow(firstUiConfiguration)

  private val bindingScope = CoroutineScope(
    codeSession.scope.coroutineContext + SupervisorJob(codeSession.scope.coroutineContext.job),
  )

  /** Only accessed on [TreehouseDispatchers.ui]. Null before [initView] and after [cancel]. */
  private var viewOrNull: TreehouseView<*>? = null

  /**
   * Only accessed on [TreehouseDispatchers.ui].
   * Null before [initView]+[receiveChangesOnUiDispatcher] and after [cancel].
   */
  private var hostAdapterOrNull: HostProtocolAdapter<*>? = null

  /** Only accessed on [TreehouseDispatchers.zipline]. */
  private val serviceScope = codeSession.newServiceScope()

  /** Only accessed on [TreehouseDispatchers.zipline]. Null after [cancel]. */
  private var contentSource: TreehouseContentSource<A>? = contentSource

  /** Only accessed on [TreehouseDispatchers.zipline]. Null after [cancel]. */
  private var treehouseUiOrNull: ZiplineTreehouseUi? = null

  /** Note that this is necessary to break the retain cycle between host and guest. */
  private val eventBridge = EventBridge(dispatchers.zipline, bindingScope)

  /** Only accessed on [TreehouseDispatchers.ui]. Empty after [initView]. */
  private val changesAwaitingInitView = ArrayDeque<ReceivedBatch>()

  /** Changes applied to the UI. Only accessed on [TreehouseDispatchers.ui]. */
  private var deliveredChangeCount = 0

  /** Only accessed on [TreehouseDispatchers.ui]. */
  private var canceled = false

  private var initViewCalled: Boolean = false

  /** This guest, for the view's [GuestStateKeeper]. */
  private val runningGuest = object : RunningGuest {
    @Volatile
    override var started = false

    override val bundle: GuestBundle? get() = codeSession.eventPublisher.guestBundle

    override fun requestSnapshot(): Deferred<StateSnapshot?> =
      bindingScope.async(dispatchers.zipline) { treehouseUiOrNull?.snapshotState() }

    override fun stateNotSaved(reason: String) = codeSession.eventPublisher.guestStateNotSaved(reason)

    override fun stateNotRestored(reason: String) = codeSession.eventPublisher.guestStateNotRestored(reason)
  }

  /** The state to restore. Initialized in [start]. */
  override var stateSnapshot: StateSnapshot? = null

  // The theme snapshot goes to the guest once and again only when it changes (ThemeOnceStateFlow).
  private val guestUiConfigurations = ThemeOnceStateFlow(uiConfigurationFlow)

  override val uiConfigurations: StateFlow<UiConfiguration>
    get() = guestUiConfigurations

  fun initView(
    view: TreehouseView<*>,
    mustUpdateView: Boolean,
  ) {
    dispatchers.checkUi()

    require(!initViewCalled)
    initViewCalled = true

    if (canceled) return

    viewOrNull = view

    view.saveCallback = this

    // Preloaded before it had a view: this guest runs already, so it can be asked for its state, but not given any.
    val keeper = view.guestState
    if (keeper != null && guestStateKeeper == null) {
      guestStateKeeper = keeper
      if (keeper.guestStarting(runningGuest) != null) {
        runningGuest.stateNotRestored("the content was preloaded: its guest had started before it had a view")
      }
    }

    // Apply all the changes received before we had a view to apply them to.
    var hasChanges = false
    while (true) {
      val batch = changesAwaitingInitView.removeFirstOrNull() ?: break
      hasChanges = true
      try {
        receiveChangesOnUiDispatcher(batch)
      } catch (e: Throwable) {
        // A batch the adapter refuses (a faulty guest's tree) ends this guest's session, as it does when it arrives with a
        // view bound: through the session's handler, never out of bind() into the app, whatever the refusal is made of (a stack
        // overflow too: the stack has unwound, and the guest's tree used it up). A cancellation and a broken runtime (out of
        // memory) are no refusal: they go on up.
        if (e is CancellationException || isBrokenRuntime(e)) throw e
        changesAwaitingInitView.clear()
        val context = bindingScope.coroutineContext
        context[CoroutineExceptionHandler]?.handleException(context, e) ?: throw e
        break
      }
    }

    if (mustUpdateView && !hasChanges) {
      view.showLoading()
    }
  }

  /** Send changes from Zipline to the UI. */
  override fun sendChanges(changes: List<Change>) {
    val uiChanges = changes.mapNotNull { change ->
      UiChange.fromProtocol(
        protocol = codeSession.hostProtocol,
        change = change,
      )
    }

    // Receive UI updates on the UI dispatcher.
    bindingScope.launch(dispatchers.ui) {
      receiveChangesOnUiDispatcher(ReceivedBatch(changes, uiChanges))
    }
  }

  private fun receiveChangesOnUiDispatcher(batch: ReceivedBatch) {
    if (canceled) {
      return
    }

    val view = viewOrNull
    if (view == null) {
      changesAwaitingInitView += batch
      updateChangeCount()
      return
    }

    var hostAdapter = hostAdapterOrNull
    if (hostAdapter == null) {
      hostAdapter = createHostProtocolAdapter(view)
      hostAdapterOrNull = hostAdapter
    }

    // If this is the first change, clear the previous content. This could be the previous children,
    // a Loading widget, or a Crashed widget.
    if (deliveredChangeCount++ == 0) {
      view.children.remove(0, view.children.widgets.size)
    }
    updateChangeCount()

    // NF5: the tap sees the raw batch before the adapter applies it, and says when it has.
    val tap = view.frameTap
    tap?.batchReceived(batch.raw)
    hostAdapter.sendChanges(batch.ui)
    tap?.batchApplied()
  }

  @OptIn(KeliverFrameMarksApi::class)
  private fun <W : Any> createHostProtocolAdapter(view: TreehouseView<W>): HostProtocolAdapter<W> {
    val tap = view.frameTap
    val adapter = HostProtocolAdapter(
      guestVersion = codeSession.guestProtocolVersion,
      container = view.children,
      protocol = codeSession.hostProtocol,
      widgetSystem = view.widgetSystem,
      // Every event a widget sends goes through the tap's sink: accessibility actions and dialog or
      // popup windows reach the guest only through it (A4b).
      eventSink = tap?.eventSink(eventBridge) ?: eventBridge,
      leakDetector = leakDetector,
      // On the UI dispatcher: the process's one limit, which the recorder's fold and a cached frame's replay take too.
      maxTreeWeight = TreeWeightLimit.current(),
    )
    tap?.adapterCreated { id -> adapter.widgetsUnder(id).associate { it.id.value to it.widget } }
    return adapter
  }

  /** Unblock coroutines suspended on TreehouseAppContent.awaitContent(). */
  private fun updateChangeCount() {
    val state = internalStateFlow.value
    val codeState = state.codeState as? CodeState.Running ?: return

    // Don't mutate state if this binding is out of date.
    if (codeState.viewContentCodeBinding != this) return

    // Clear the previous run's uncaught exception when content is ready.
    val lastUncaughtException = when {
      deliveredChangeCount > 0 -> null
      else -> codeState.lastUncaughtException
    }

    val nextCodeState = CodeState.Running(
      loadCount = codeState.loadCount,
      lastUncaughtException = lastUncaughtException,
      viewContentCodeBinding = this,
      changesAwaitingInitViewSize = changesAwaitingInitView.size,
      deliveredChangeCount = deliveredChangeCount,
    )
    internalStateFlow.value = InternalState(state.viewState, nextCodeState)
    externalStateFlow.value = nextCodeState.asState()
  }

  fun start() {
    dispatchers.checkUi()
    val keeper = guestStateKeeper
    val restored = keeper?.guestStarting(runningGuest)
    bindingScope.launch(dispatchers.zipline) {
      val scopedAppService = serviceScope.apply(codeSession.appService)
      val treehouseUi = contentSource!!.get(scopedAppService)
      treehouseUiOrNull = treehouseUi
      eventBridge.delegate = treehouseUi
      stateSnapshot = when {
        keeper != null -> restored
        else -> viewOrNull?.stateSnapshotId?.let { stateStore.get(it.value.orEmpty()) }
      }
      treehouseUi.start(this@ViewContentCodeBinding)
      runningGuest.started = true
    }
  }

  override fun addOnBackPressedCallback(
    onBackPressedCallbackService: OnBackPressedCallbackService,
  ): CancellableService = addBackCallback(onBackPressedCallbackService, gestures = null)

  override fun addOnBackGestureCallback(
    onBackGestureCallbackService: OnBackGestureCallbackService,
  ): CancellableService = addBackCallback(onBackGestureCallbackService, gestures = onBackGestureCallbackService)

  /** [gestures]: the same service, when its guest wants the gesture's progress too. */
  @OptIn(ExperimentalAtomicApi::class)
  private fun addBackCallback(
    onBackPressedCallbackService: OnBackPressedCallbackService,
    gestures: OnBackGestureCallbackService?,
  ): CancellableService {
    dispatchers.checkZipline()
    val cancellableJob = bindingScope.launch(dispatchers.zipline) {
      val registration = coroutineContext.job
      val onBackPressedCallback = object : OnBackPressedCallback(onBackPressedCallbackService.isEnabled.value) {
        /** The newest progress of the gesture going on, until the guest's thread takes it. Null: no gesture. UI thread. */
        private var progress: AtomicReference<BackGestureEvent?>? = null

        override fun handleOnBackPressed() {
          progress = null
          // On the UI dispatcher, as an event is: a report after the press does not take the place of one from before it.
          eventBridge.seal()
          bindingScope.launch(dispatchers.zipline) {
            onBackPressedCallbackService.handleOnBackPressed()
          }
        }

        override fun handleOnBackStarted(event: BackGestureEvent) {
          if (gestures == null) return
          progress = AtomicReference(null)
          tell { gestures.handleOnBackStarted(event) }
        }

        override fun handleOnBackProgressed(event: BackGestureEvent) {
          val progress = progress ?: return
          // One that still waits is replaced: a busy guest gets the newest place, not a queue of old ones.
          if (progress.exchange(event) == null) tell { gestures?.handleOnBackProgressed(progress.exchange(null)!!) }
        }

        override fun handleOnBackCancelled() {
          if (progress == null) return
          progress = null
          tell { gestures?.handleOnBackCancelled() }
        }

        /** In order, on the guest's thread, unless the guest took the callback back meanwhile. */
        private fun tell(call: () -> Unit) {
          bindingScope.launch(dispatchers.zipline) { if (registration.isActive) call() }
        }
      }
      val cancellable = onBackPressedDispatcher.addCallback(onBackPressedCallback)
      launch {
        onBackPressedCallbackService.isEnabled.collect {
          onBackPressedCallback.isEnabled = it
        }
      }
      suspendCancellableCoroutine { continuation ->
        continuation.invokeOnCancellation { cancellable.cancel() }
      }
    }

    return object : CancellableService {
      override fun cancel() {
        dispatchers.checkZipline()
        cancellableJob.cancel()
      }

      override fun close() {
        cancel()
      }
    }
  }

  override fun performSave(id: String) {
    bindingScope.launch(dispatchers.zipline) {
      val state = treehouseUiOrNull?.snapshotState() ?: return@launch
      stateStore.put(id, state)
    }
  }

  @OptIn(DelicateCoroutinesApi::class)
  fun cancel(exception: Throwable?) {
    dispatchers.checkUi()

    if (canceled) return
    canceled = true

    hostAdapterOrNull?.close()
    hostAdapterOrNull = null
    viewOrNull?.let { view ->
      if (exception != null) view.showCrashed(exception, codeHostOrNull!!)
      view.saveCallback = null
    }
    viewOrNull = null
    codeHostOrNull = null
    guestStateKeeper?.guestStopped(runningGuest)
    guestStateKeeper = null
    eventBridge.bindingScope = null
    eventBridge.ziplineDispatcher = null
    bindingScope.launch(dispatchers.zipline, start = CoroutineStart.ATOMIC) {
      contentSource = null
      treehouseUiOrNull = null
      eventBridge.delegate = null
      serviceScope.close()
      bindingScope.cancel()
    }
  }
}

/** A batch as it arrived: the guest's raw changes (for the frame tap) and the same, decoded for the UI. */
private class ReceivedBatch(val raw: List<Change>, val ui: List<UiChange>)

private fun <W : Any> TreehouseView<W>.showLoading() {
  children.remove(0, children.widgets.size)
  children.insert(0, dynamicContentWidgetFactory.Loading())
}

private fun <W : Any> TreehouseView<W>.showCrashed(
  exception: Throwable,
  codeHost: CodeHost<*>,
) {
  children.remove(0, children.widgets.size)
  children.insert(
    index = 0,
    widget = dynamicContentWidgetFactory.Crashed()
      .apply {
        uncaughtException(exception)
        restart(codeHost::restart)
      },
  )
}

/**
 * Bridge events from the UI dispatcher to the Zipline dispatcher.
 *
 * Event sinks are in a natural retain cycle between the host and guest. We prevent unwanted
 * retain cycles by breaking the link to the delegate when the binding is canceled. This avoids
 * problems when mixing garbage-collected Kotlin objects with reference-counted Swift objects.
 */
private class EventBridge(
  // Both properties are only accessed on the UI dispatcher and null after cancel().
  var ziplineDispatcher: CoroutineDispatcher?,
  var bindingScope: CoroutineScope?,
) : UiEventSink {
  // Only accessed on the Zipline dispatcher and null after cancel().
  var delegate: EventSink? = null

  private val events = SupersedingEvents(
    post = { deliver ->
      // Send UI events on the zipline dispatcher.
      val dispatcher = this.ziplineDispatcher
      val bindingScope = this.bindingScope
      if (dispatcher != null && bindingScope != null) bindingScope.launch(dispatcher) { deliver() }
    },
    // Perform initial serialization of event arguments into JSON model after the thread hop.
    send = { uiEvent -> delegate?.sendEvent(uiEvent.toProtocol()) },
  )

  /** Send an event from the UI to Zipline. A newer state report replaces an undelivered one ([SupersedingEvents]). */
  override fun sendEvent(uiEvent: UiEvent) {
    // NF5 B4c: inside EventBatch.together (a reveal and the click it belongs to) the events leave as ONE Zipline task.
    if (EventBatch.take(this, uiEvent, ::sendTogether)) return
    // After cancel() no task runs any more: nothing would take the event off the waiting list.
    if (ziplineDispatcher == null || bindingScope == null) return
    events.event(uiEvent)
  }

  /** Something that is not an event goes to the guest now (the system's back): no later report passes it ([SupersedingEvents.seal]). */
  fun seal() {
    events.seal()
  }

  /** The events of one [EventBatch], in the order they were sent, in a single task: no guest frame can run between them. */
  private fun sendTogether(events: List<Any>) {
    this.events.seal()
    val dispatcher = this.ziplineDispatcher ?: return
    val bindingScope = this.bindingScope ?: return
    bindingScope.launch(dispatcher) {
      deliverEach(events) { uiEvent -> delegate?.sendEvent((uiEvent as UiEvent).toProtocol()) }
    }
  }
}

/**
 * Sends each of [events] with [send], in order, each on its own: one that throws (the guest failing on a `reveal`) does not take
 * the ones after it (the click) with it. The first failure is rethrown after the last event, the others suppressed under it, so
 * nothing is swallowed.
 */
internal fun <E> deliverEach(events: List<E>, send: (E) -> Unit) {
  var failure: Throwable? = null
  for (event in events) {
    try {
      send(event)
    } catch (t: Throwable) {
      if (t is kotlinx.coroutines.CancellationException) throw t
      if (failure == null) failure = t else failure.addSuppressed(t)
    }
  }
  if (failure != null) throw failure
}
