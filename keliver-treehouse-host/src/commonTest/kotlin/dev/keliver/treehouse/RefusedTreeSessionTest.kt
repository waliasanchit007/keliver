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
@file:OptIn(ExperimentalCoroutinesApi::class, dev.keliver.leaks.RedwoodLeakApi::class, RedwoodCodegenApi::class)

package dev.keliver.treehouse

import app.cash.zipline.EventListener as ZiplineEventListener
import dev.keliver.Modifier
import dev.keliver.RedwoodCodegenApi
import dev.keliver.leaks.LeakDetector
import dev.keliver.protocol.ChildrenChange
import dev.keliver.protocol.ChildrenTag
import dev.keliver.protocol.Create
import dev.keliver.protocol.Event
import dev.keliver.protocol.EventTag
import dev.keliver.protocol.Id
import dev.keliver.protocol.ModifierElement
import dev.keliver.protocol.PropertyTag
import dev.keliver.protocol.RedwoodVersion
import dev.keliver.protocol.WidgetTag
import dev.keliver.protocol.host.GeneratedHostProtocol
import dev.keliver.protocol.host.HostProtocol
import dev.keliver.protocol.host.IdVisitor
import dev.keliver.protocol.host.ProtocolChildren
import dev.keliver.protocol.host.ProtocolMismatchHandler
import dev.keliver.protocol.host.ProtocolNode
import dev.keliver.protocol.host.UiEventSink
import dev.keliver.protocol.host.UiPropertyChange
import dev.keliver.protocol.host.WidgetHostProtocol
import dev.keliver.protocol.host.hostRedwoodVersion
import dev.keliver.testing.WidgetValue
import dev.keliver.ui.UiConfiguration
import dev.keliver.widget.MutableListChildren
import dev.keliver.widget.SavedStateRegistry
import dev.keliver.widget.Widget
import dev.keliver.widget.WidgetSystem
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.DeserializationStrategy
import kotlinx.serialization.json.Json

/**
 * A guest batch that the host's adapter refuses (here a widget added under itself) ends that guest's session through the session's
 * handler, through a real [TreehouseAppContent]: when the view is bound already, and when the content was preloaded and the batch
 * waited for the view (before, it was thrown out of `bind()` into the app).
 */
class RefusedTreeSessionTest {
  private val told = mutableListOf<Throwable>()

  private val cycle = listOf(
    Create(Id(1), WidgetTag(1)),
    ChildrenChange.Add(Id(1), ChildrenTag(1), Id(1), 0),
  )

  @Test
  fun aRefusedBatchWithAViewBoundEndsTheSession() = runTest {
    val host = Host(this)
    host.content.bind(View())
    host.load()
    assertRefusalTold()
    host.close()
  }

  @Test
  fun aRefusedBatchThatWaitedForThePreloadedViewEndsTheSessionNotBind() = runTest {
    val host = Host(this)
    val view = View()
    host.content.preload(view.onBackPressedDispatcher, view.uiConfiguration)
    host.load()
    assertEquals(emptyList(), told, "nothing applied before there is a view")
    host.content.bind(view)
    runCurrent()
    assertRefusalTold()
    host.close()
  }

  private fun assertRefusalTold() {
    val refusal = told.single()
    assertTrue(refusal is IllegalArgumentException && "its own descendant" in refusal.message.orEmpty(), "$refusal")
  }

  private inner class Host(private val scope: TestScope) {
    private val dispatchers = FakeDispatchers(
      ui = StandardTestDispatcher(scope.testScheduler),
      zipline = StandardTestDispatcher(scope.testScheduler),
    )
    private val appScope = CoroutineScope(dispatchers.ui)
    private val updates = MutableSharedFlow<CodeSession<GuestService>>()
    private val codeHost = object : CodeHost<GuestService>(dispatchers, appScope, EventListener.NONE, MemoryStateStore()) {
      override fun codeUpdatesFlow(eventListenerFactory: EventListener.Factory): Flow<CodeSession<GuestService>> = updates
    }
    val content = TreehouseAppContent(codeHost, dispatchers, { it.ui }, LeakDetector.none())

    init {
      codeHost.start()
      scope.runCurrent()
    }

    suspend fun load() {
      updates.emit(Session(dispatchers, appScope))
      scope.runCurrent()
    }

    fun close() {
      codeHost.stop()
      scope.runCurrent()
      appScope.cancel()
    }
  }

  private inner class GuestService : AppService {
    override val appLifecycle: AppLifecycle get() = error("unused")

    val ui = object : ZiplineTreehouseUi {
      override fun start(host: ZiplineTreehouseUi.Host) {
        host.sendChanges(cycle)
      }

      override fun sendEvent(event: Event) = Unit
    }
  }

  private inner class Session(
    dispatchers: TreehouseDispatchers,
    appScope: CoroutineScope,
  ) : CodeSession<GuestService>(dispatchers, Publisher(), appScope, GuestService()) {
    override val hostProtocol: HostProtocol get() = BoxProtocol
    override val guestProtocolVersion: RedwoodVersion get() = hostRedwoodVersion

    override fun ziplineStart() = Unit

    override fun ziplineStop() = Unit

    override fun newServiceScope() = object : ServiceScope<GuestService> {
      override fun apply(appService: GuestService) = appService

      override fun close() = Unit
    }
  }

  private inner class Publisher : EventPublisher {
    override val ziplineEventListener = ZiplineEventListener.NONE
    override val widgetProtocolMismatchHandler = ProtocolMismatchHandler.Throwing

    override fun onUnknownEvent(widgetTag: WidgetTag, tag: EventTag) = Unit

    override fun onUnknownEventNode(id: Id, tag: EventTag) = Unit

    override fun onUncaughtException(exception: Throwable) {
      told += exception
    }

    override fun close() = Unit
  }

  private class View : TreehouseView<WidgetValue> {
    override val children = MutableListChildren<WidgetValue>()
    override val value: WidgetValue get() = error("unexpected call")
    override val widgetSystem = object : WidgetSystem<WidgetValue> {
      override fun apply(value: WidgetValue, element: Modifier.UnscopedElement) = Unit
    }
    override val dynamicContentWidgetFactory = FakeDynamicContentWidgetFactory()
    override val onBackPressedDispatcher = FakeOnBackPressedDispatcher(EventLog())
    override val uiConfiguration = MutableStateFlow(UiConfiguration())
    override val savedStateRegistry: SavedStateRegistry? = null
    override val readyForContent = true
    override var readyForContentChangeListener: TreehouseView.ReadyForContentChangeListener<WidgetValue>? = null
    override var saveCallback: TreehouseView.SaveCallback? = null
    override val stateSnapshotId = StateSnapshot.Id(null)
  }
}

/** One widget, tag 1: a box whose children are tag 1. */
private object BoxProtocol : GeneratedHostProtocol {
  override val mismatchHandler: ProtocolMismatchHandler = ProtocolMismatchHandler.Throwing
  override val json: Json = Json.Default

  override fun widget(tag: WidgetTag): WidgetHostProtocol? = if (tag.value == 1) BoxWidgetProtocol else null

  override fun createModifier(element: ModifierElement): Modifier = Modifier
}

private object BoxWidgetProtocol : WidgetHostProtocol {
  override fun <W : Any> createNode(id: Id, widgetSystem: WidgetSystem<W>): ProtocolNode<W> {
    @Suppress("UNCHECKED_CAST")
    return BoxNode(id) as ProtocolNode<W>
  }

  override fun propertyDeserializer(tag: PropertyTag): DeserializationStrategy<Any?>? = null

  override val childrenTags: IntArray = intArrayOf(1)
}

private class BoxNode(id: Id) :
  ProtocolNode<String>(id),
  Widget<String> {
  private val children = ProtocolChildren(MutableListChildren<String>())
  override val widgetTag get() = WidgetTag(1)
  override val widgetName get() = "Box"
  override val widget: Widget<String> get() = this
  override val value: String get() = "box"
  override var modifier: Modifier = Modifier
  override fun apply(change: UiPropertyChange, eventSink: UiEventSink) = Unit
  override fun children(tag: ChildrenTag): ProtocolChildren<String>? = if (tag.value == 1) children else null
  override fun visitIds(visitor: IdVisitor) {
    visitor.visit(id)
    children.visitIds(visitor)
  }
  override fun detach() = children.detach()
}
