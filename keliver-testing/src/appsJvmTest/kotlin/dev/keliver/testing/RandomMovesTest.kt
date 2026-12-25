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
package dev.keliver.testing

import androidx.compose.runtime.AbstractApplier
import androidx.compose.runtime.BroadcastFrameClock
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ComposeNode
import androidx.compose.runtime.Composition
import androidx.compose.runtime.Recomposer
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.movableContentOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import com.example.redwood.testapp.compose.Split as GuestSplit
import com.example.redwood.testapp.compose.TestRow as GuestRow
import com.example.redwood.testapp.protocol.guest.TestSchemaProtocolWidgetSystemFactory
import com.example.redwood.testapp.protocol.host.TestSchemaHostProtocol
import com.example.redwood.testapp.testing.SplitValue
import com.example.redwood.testapp.testing.TestRowValue
import com.example.redwood.testapp.testing.TestSchemaTestingWidgetFactory
import com.example.redwood.testapp.widget.TestSchemaWidgetSystem
import dev.keliver.layout.compose.Column as GuestColumn
import dev.keliver.layout.testing.ColumnValue
import dev.keliver.layout.testing.RedwoodLayoutTestingWidgetFactory
import dev.keliver.lazylayout.testing.RedwoodLazyLayoutTestingWidgetFactory
import dev.keliver.leaks.LeakDetector
import dev.keliver.protocol.Change
import dev.keliver.protocol.Create
import dev.keliver.protocol.Event
import dev.keliver.protocol.EventTag
import dev.keliver.protocol.Id
import dev.keliver.protocol.KeliverFrameMarksApi
import dev.keliver.protocol.ValueChange
import dev.keliver.protocol.WidgetTag
import dev.keliver.protocol.guest.DefaultGuestProtocolAdapter
import dev.keliver.protocol.guest.ProtocolMismatchHandler
import dev.keliver.protocol.guest.guestRedwoodVersion
import dev.keliver.protocol.host.HostProtocolAdapter
import dev.keliver.protocol.host.UiChange
import dev.keliver.protocol.host.hostRedwoodVersion
import dev.keliver.ui.basic.compose.Text as GuestText
import dev.keliver.ui.basic.testing.RedwoodUiBasicTestingWidgetFactory
import dev.keliver.ui.basic.testing.TextValue
import dev.keliver.widget.MutableListChildren
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.minutes
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest

/**
 * Random moves, inserts and removes of `movableContentOf` content and its plain siblings, composed twice: by a guest whose changes a host
 * applies, and by plain Compose with a tree of its own. After every frame the two trees are the same, down to what each part remembers, and
 * neither side of the protocol knows a widget that is not in the tree (ids created minus ids removed = ids alive).
 *
 * The seeds are fixed: a failure names its session and frame, and [play] with that session alone repeats it.
 *
 * Some of these scenes are too much for Compose itself: its runtime (1.12.2) throws "Compose Runtime internal error" as it moves the
 * content, with the plain tree of [NativeSide]. There is nothing to compare from there on, so the session ends; the test prints each such
 * session with what was thrown, and anything else thrown on that side is this test's own fault and fails it.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class RandomMovesTest {
  @Test fun theHostsTreeIsComposesAndNothingLeaks() = runTest(timeout = 5.minutes) {
    val sessions = 3000
    val failures = (0 until sessions).mapNotNull { session -> play(session)?.let { "session $session: $it" } }
    println("RandomMovesTest: Compose itself failed in ${failures.size} of $sessions sessions")
    failures.forEach(::println)
    // 9 with Compose 1.12.2. The seeds are fixed, so only another Compose or another scene changes the number.
    assertTrue(failures.size <= 15, failures.joinToString("\n", prefix = "Compose itself failed in ${failures.size} sessions:\n"))
  }

  /** Null when the session ran to its end, or the frame in which Compose itself failed, with what it threw. */
  private suspend fun TestScope.play(session: Int): String? {
    val random = Random(session)
    val scene = Scene(random)
    repeat(random.nextInt(8)) { scene.edit() }
    val native = NativeSide(this, scene)
    val guest = GuestSide(this, scene)
    try {
      for (frame in 0 until 8) {
        val before = scene.toString()
        if (frame > 0) {
          scene.nextFrame()
          repeat(random.nextInt(1, 5)) { scene.edit() }
          Snapshot.sendApplyNotifications()
        }
        native.frame()?.let { thrown ->
          if (!thrown.isComposesOwn()) throw AssertionError("session $session, frame $frame: not Compose's own error; from $before to $scene", thrown)
          return "frame $frame, ${thrown::class.simpleName}: ${thrown.message?.lineSequence()?.first()}"
        }
        try {
          guest.frame()
        } catch (e: IllegalStateException) {
          val sent = guest.sent.filter { it !is ValueChange }
          throw AssertionError("session $session, frame $frame: ${e.message}; from $before to $scene; the guest sent $sent", e)
        }
        val tree = native.tree()
        assertEquals(tree, guest.tree(), "session $session, frame $frame: the host's tree")
        val alive = guest.widgetsInTree()
        assertEquals(alive, guest.idsTheHostKnows(), "session $session, frame $frame: ids alive on the host, $tree")
        assertEquals(alive, guest.idsTheGuestKnows(), "session $session, frame $frame: ids alive in the guest, $tree")
      }
      return null
    } finally {
      native.close()
      guest.close()
    }
  }

  private fun Throwable.isComposesOwn(): Boolean = message.orEmpty().startsWith("Compose Runtime internal error")

  /** A list of siblings, with or without `key(…)`. [version] is what a composition of them reads. */
  private class Slot(val keyed: Boolean) {
    val items = mutableListOf<Item>()
    var version by mutableIntStateOf(0)
  }

  private enum class Kind { Text, Row, Column, Bare, Split, Movable }

  private class Item(val id: Int, kind: Kind, val slots: List<Slot>) {
    /** A Row, a Column and a Bare change into one another, which gives what is in them another parent. */
    var kind by mutableStateOf(kind)
    var label by mutableIntStateOf(0)
  }

  private class Scene(private val random: Random) {
    private var nextId = 0
    var frame by mutableIntStateOf(0)
      private set
    val top = Slot(random.nextBoolean())
    val movables = List(4) { newItem(Kind.Movable) }

    /** The movables that are not in the scene: each is in it once at most (Compose makes a copy of one that is called twice). */
    private val away = movables.toMutableList()

    init {
      // Movable content starts with a widget, or with none.
      movables.forEach { if (random.nextInt(4) > 0) it.slots[0].items += newItem(Kind.Text) }
      top.items += newItem(Kind.Row)
    }

    private fun newItem(kind: Kind) = Item(
      id = nextId++,
      kind = kind,
      slots = List(
        if (kind == Kind.Text) {
          0
        } else if (kind == Kind.Split) {
          2
        } else {
          1
        },
      ) { Slot(random.nextBoolean()) },
    )

    /** Something changes in every frame. */
    fun nextFrame() {
      frame++
    }

    private fun slotsUnder(slot: Slot): List<Slot> = listOf(slot) + slot.items.flatMap { item -> item.slots.flatMap(::slotsUnder) }

    private fun put(slot: Slot, item: Item) {
      slot.items.add(random.nextInt(slot.items.size + 1), item)
      slot.version++
    }

    private fun take(slot: Slot): Item {
      slot.version++
      return slot.items.removeAt(random.nextInt(slot.items.size))
    }

    /** What leaves the scene with [item]: a movable can come back later, with what is in it. */
    private fun gone(item: Item) {
      if (item.kind == Kind.Movable) away += item else item.slots.forEach { slot -> slot.items.forEach(::gone) }
    }

    fun edit() {
      val slots = slotsUnder(top)
      val slot = slots.random(random)
      val full = slots.filter { it.items.isNotEmpty() }
      when (random.nextInt(10)) {
        // Somewhere else, with everything in it.
        0, 1, 2, 3 -> if (full.isNotEmpty()) {
          val item = take(full.random(random))
          put(slotsUnder(top).random(random), item)
        }

        4 -> if (away.isNotEmpty()) put(slot, away.removeAt(random.nextInt(away.size)))

        5 -> if (slots.sumOf { it.items.size } < 24) put(slot, newItem(Kind.entries.filter { it != Kind.Movable }.random(random)))

        6 -> if (full.isNotEmpty()) gone(take(full.random(random)))

        7, 8 -> full.flatMap { it.items }.filter { it.kind in parents }.randomOrNull(random)?.let { it.kind = parents.random(random) }

        9 -> full.flatMap { it.items }.randomOrNull(random)?.let { it.label++ }
      }
    }

    /** `Row 3{…}` is not keyed, `Row 3[…]` is. */
    private fun describe(slot: Slot): String = slot.items.joinToString(prefix = if (slot.keyed) "[" else "{", postfix = if (slot.keyed) "]" else "}") {
      "${it.kind} ${it.id}" + it.slots.joinToString("") { inner -> describe(inner) }
    }

    override fun toString(): String = describe(top)

    private companion object {
      val parents = listOf(Kind.Row, Kind.Column, Kind.Bare)
    }
  }

  private interface Ui {
    @Composable fun Text(text: String)

    @Composable fun Row(content: @Composable () -> Unit)

    @Composable fun Column(content: @Composable () -> Unit)

    @Composable fun Split(left: @Composable () -> Unit, right: @Composable () -> Unit)
  }

  /** The scene's content, the same code for both sides. */
  private class Content(private val scene: Scene, private val ui: Ui) {
    private var remembered = 0
    private val movables = scene.movables.associateWith { item -> movableContentOf { Items(item.slots[0]) } }

    @Composable internal fun Show() {
      ui.Text("frame ${scene.frame}")
      Items(scene.top)
    }

    @Composable private fun Items(slot: Slot) {
      slot.version // Read: see Slot.
      for (item in slot.items) {
        if (slot.keyed) key(item.id) { Show(item) } else Show(item)
      }
    }

    @Composable private fun Show(item: Item) {
      when (item.kind) {
        Kind.Text -> Leaf(item)

        Kind.Row -> ui.Row { Items(item.slots[0]) }

        Kind.Column -> ui.Column { Items(item.slots[0]) }

        Kind.Bare -> {
          Leaf(item)
          Items(item.slots[0])
        }

        Kind.Split -> ui.Split({ Items(item.slots[0]) }, { Items(item.slots[1]) })

        Kind.Movable -> movables.getValue(item)()
      }
    }

    @Composable private fun Leaf(item: Item) {
      val number = remember { ++remembered }
      ui.Text("${item.id}.${item.label} #$number")
    }
  }

  private class Node(val name: String) {
    val children = mutableListOf<Node>()
    var text = ""

    override fun toString(): String = if (name == "Text") text else "$name$children"
  }

  private class NativeApplier(root: Node) : AbstractApplier<Node>(root) {
    override fun insertTopDown(index: Int, instance: Node) = Unit

    override fun insertBottomUp(index: Int, instance: Node) = current.children.add(index, instance)

    override fun remove(index: Int, count: Int) = current.children.remove(index, count)

    override fun move(from: Int, to: Int, count: Int) = current.children.move(from, to, count)

    override fun onClear() = Unit
  }

  private object NativeUi : Ui {
    @Composable override fun Text(text: String) {
      ComposeNode<Node, NativeApplier>(factory = { Node("Text") }, update = { set(text) { this.text = it } })
    }

    @Composable private fun Parent(name: String, content: @Composable () -> Unit) {
      ComposeNode<Node, NativeApplier>(factory = { Node(name) }, update = {}, content = content)
    }

    @Composable override fun Row(content: @Composable () -> Unit) = Parent("Row", content)

    @Composable override fun Column(content: @Composable () -> Unit) = Parent("Column", content)

    @Composable override fun Split(left: @Composable () -> Unit, right: @Composable () -> Unit) = Parent("Split") {
      Parent("", left)
      Parent("", right)
    }
  }

  private class NativeSide(private val scope: TestScope, scene: Scene) {
    private val root = Node("")
    private val clock = BroadcastFrameClock()
    private val recomposer = Recomposer(scope.backgroundScope.coroutineContext + clock)
    private val composition = Composition(NativeApplier(root), recomposer)
    private val content = Content(scene, NativeUi)
    private var time = 0L
    private var failure: Throwable? = null

    init {
      scope.backgroundScope.launch(clock) {
        try {
          recomposer.runRecomposeAndApplyChanges()
        } catch (e: CancellationException) {
          throw e
        } catch (e: Throwable) {
          failure = e
        }
      }
      composition.setContent { content.Show() }
    }

    /** Runs one frame, and returns what was thrown in it. */
    fun frame(): Throwable? {
      scope.runCurrent()
      time += 16_000_000L
      clock.sendFrame(time)
      scope.runCurrent()
      return failure
    }

    fun tree(): String = root.toString()

    fun close() {
      recomposer.cancel()
      // Once Compose has failed, its table can be too broken to dispose of.
      if (failure == null) composition.dispose()
    }
  }

  private object GuestUi : Ui {
    @Composable override fun Text(text: String) = GuestText(text)

    @Composable override fun Row(content: @Composable () -> Unit) = GuestRow { content() }

    @Composable override fun Column(content: @Composable () -> Unit) = GuestColumn { content() }

    @Composable override fun Split(left: @Composable () -> Unit, right: @Composable () -> Unit) = GuestSplit(left = left, right = right)
  }

  @OptIn(KeliverFrameMarksApi::class)
  private class GuestSide(scope: TestScope, scene: Scene) {
    private val container = MutableListChildren<WidgetValue>()
    private val protocol = TestSchemaHostProtocol.create()
    private val host = HostProtocolAdapter(
      guestVersion = guestRedwoodVersion,
      container = container,
      protocol = protocol,
      widgetSystem = TestSchemaWidgetSystem(
        TestSchema = TestSchemaTestingWidgetFactory(),
        RedwoodUiBasic = RedwoodUiBasicTestingWidgetFactory(),
        RedwoodLayout = RedwoodLayoutTestingWidgetFactory(),
        RedwoodLazyLayout = RedwoodLazyLayoutTestingWidgetFactory(),
      ),
      eventSink = { },
      leakDetector = LeakDetector.none(),
    )
    private val created = mutableListOf<Id>()

    /** The changes of the last frame. */
    var sent: List<Change> = emptyList()
      private set
    private var stale = 0
    private val adapter = DefaultGuestProtocolAdapter(
      hostVersion = hostRedwoodVersion,
      widgetSystemFactory = TestSchemaProtocolWidgetSystemFactory,
      mismatchHandler = object : ProtocolMismatchHandler {
        override fun onUnknownEvent(widgetTag: WidgetTag, tag: EventTag) = Unit

        override fun onUnknownEventNode(id: Id, tag: EventTag) = error("never issued: $id")

        override fun onStaleEventNode(id: Id, tag: EventTag) {
          stale++
        }
      },
    ).apply {
      initChangesSink { changes ->
        sent = changes
        changes.forEach { if (it is Create) created += it.id }
        host.sendChanges(changes.mapNotNull { UiChange.fromProtocol(protocol, it) })
      }
    }
    private val content = Content(scene, GuestUi)
    private val composition = TestRedwoodComposition(
      scope = scope.backgroundScope,
      widgetSystem = adapter.widgetSystem,
      container = adapter.root,
      createSnapshot = { },
    ).apply { setContent { content.Show() } }

    suspend fun frame() {
      composition.awaitSnapshot()
      adapter.emitChanges()
    }

    private val values get() = container.map { it.value }

    fun tree(): String = values.map(::text).toString()

    private fun text(value: WidgetValue): String = when (value) {
      is TextValue -> value.text
      is TestRowValue -> "Row" + value.children.map(::text)
      is ColumnValue -> "Column" + value.children.map(::text)
      is SplitValue -> "Split" + listOf(value.left.map(::text), value.right.map(::text))
      else -> error("unexpected $value")
    }

    fun widgetsInTree(): Int = values.flatten().count()

    fun idsTheHostKnows(): Int = created.count { host.widgetsUnder(it).isNotEmpty() }

    /** An event of a widget the guest has forgotten is stale. */
    fun idsTheGuestKnows(): Int {
      stale = 0
      created.forEach { adapter.sendEvent(Event(it, EventTag(999))) }
      return created.size - stale
    }

    fun close() = composition.cancel()
  }
}
