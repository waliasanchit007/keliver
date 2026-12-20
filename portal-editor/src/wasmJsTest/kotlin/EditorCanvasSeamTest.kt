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
import androidx.compose.runtime.BroadcastFrameClock
import androidx.compose.runtime.Composable
import dev.keliver.compose.core.composeui.ScopedChildren
import dev.keliver.compose.root.composeui.keliverComposeWidgetSystem
import dev.keliver.compose.root.protocol.guest.KeliverComposeProtocolWidgetSystemFactory
import dev.keliver.compose.root.protocol.host.KeliverComposeHostProtocol
import dev.keliver.leaks.LeakDetector
import dev.keliver.portal.compose.render.CanvasEnv
import dev.keliver.portal.compose.render.CanvasHost
import dev.keliver.portal.compose.render.ComposeCanvas
import dev.keliver.portal.document.DocNode
import dev.keliver.portal.document.Handle
import dev.keliver.portal.document.PropValue
import dev.keliver.protocol.ChangesSink
import dev.keliver.protocol.guest.DefaultGuestProtocolAdapter
import dev.keliver.protocol.guest.ProtocolRedwoodComposition
import dev.keliver.protocol.guest.guestRedwoodVersion
import dev.keliver.protocol.host.HostProtocolAdapter
import dev.keliver.protocol.host.ProtocolMismatchHandler
import dev.keliver.protocol.host.UiChange
import dev.keliver.ui.Cancellable
import dev.keliver.ui.OnBackPressedCallback
import dev.keliver.ui.OnBackPressedDispatcher
import dev.keliver.ui.UiConfiguration
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.serialization.json.Json

/** MS4-30 slice 2: the shell's seam between the legacy and the generated canvas (EditorCanvasSeam.kt). */
class EditorCanvasSeamTest {
  @AfterTest fun reset() {
    CanvasProblems.clear()
    CanvasProblems.onChange = {}
  }

  private val column = "dev.keliver.compose.foundation.layout.Column#4"
  private val text = "dev.keliver.compose.material3.Text#7"

  private fun w(h: Long, type: String, props: Map<String, PropValue> = emptyMap(), vararg children: DocNode) =
    DocNode.Widget(Handle(h), type, props, children = children.toList())

  private fun lit(s: String) = PropValue.Lit("s", s = s)

  private val noComponents: (String) -> Boolean = { false }

  @Test fun aDocumentsKindIsWhatItsWidgetsAre() {
    assertEquals(CanvasKind.Generated, canvasKindOf(w(1, column, emptyMap(), w(2, text)), noComponents))
    assertEquals(CanvasKind.Legacy, canvasKindOf(w(1, "Column", emptyMap(), w(2, "StyledText")), noComponents))
    assertEquals(CanvasKind.Mixed, canvasKindOf(w(1, column, emptyMap(), w(2, "StyledText")), noComponents))
    assertEquals(CanvasKind.Legacy, canvasKindOf(null, noComponents), "nothing loaded yet")
    assertEquals(CanvasKind.Legacy, canvasKindOf(DocNode.RawCode(Handle(1), "Foo()"), noComponents), "code only")
  }

  /**
   * Review M1: the recognizer's made-up root around a multi-statement body is a bare `Column` (flagged synthetic;
   * portal-compose-render's SyntheticRootTest ingests the real thing). It is of neither kind.
   */
  @Test fun theRecognizersMadeUpRootIsOfNeitherKind() {
    val made = DocNode.Widget(Handle(1), "Column", children = listOf(w(2, text), w(3, column, emptyMap(), w(4, text))), synthetic = true)
    assertEquals(CanvasKind.Generated, canvasKindOf(made, noComponents))
    assertEquals(CanvasKind.Mixed, canvasKindOf(made.copy(synthetic = false), noComponents), "a real legacy Column still counts")
    val legacy = DocNode.Widget(Handle(1), "Column", children = listOf(w(2, "StyledText")), synthetic = true)
    assertEquals(CanvasKind.Legacy, canvasKindOf(legacy, noComponents), "the legacy canvas is unchanged")
  }

  /**
   * Review L2: a name the canvas found in no catalog that the editor knows as an app component is named as one (the
   * canvas itself is given the components, see [anInstanceOfAnAppComponentIsDrawnAndTaggedWithTheInstance]).
   */
  @Test fun anAppComponentIsNamedAsOneInTheProblems() {
    val notInCatalog = "StatTile is not a widget of the generated catalog"
    assertEquals(
      "StatTile is an app component the canvas was not given a definition for",
      describeProblem(notInCatalog) { it == "StatTile" },
    )
    assertEquals(notInCatalog, describeProblem(notInCatalog, noComponents))
    assertEquals("RawCode is not drawn: x", describeProblem("RawCode is not drawn: x") { true })
  }

  @Test fun logicNodesAndAppComponentsAreOfNeitherKind() {
    val generated = w(
      1,
      column,
      emptyMap(),
      w(2, "Repeat", mapOf("items" to lit("notes"), "item" to lit("note")), w(3, text)),
      w(4, "Condition", emptyMap(), w(5, text), w(6, dev.keliver.portal.ELSE_TYPE, emptyMap(), w(7, text))),
      w(8, "slot:content"),
      w(9, "lazy:item"),
      w(10, "StatTile"),
    )
    assertEquals(CanvasKind.Generated, canvasKindOf(generated) { it == "StatTile" })
    assertEquals(CanvasKind.Mixed, canvasKindOf(generated, noComponents), "an unknown legacy-named widget mixes")
  }

  @Test fun aGeneratedScreenScrollsItselfThroughALazyColumnOrVerticalScroll() {
    assertFalse(generatedScrollsItself(w(1, column, emptyMap(), w(2, text))))
    assertTrue(generatedScrollsItself(w(1, column, emptyMap(), w(2, "dev.keliver.compose.foundation.lazy.LazyColumn#40"))))
    val scrolled = DocNode.Widget(Handle(1), column, modifiers = mapOf("0:verticalScroll#12" to PropValue.Lit("b", b = true)))
    assertTrue(generatedScrollsItself(scrolled))
    val horizontal = DocNode.Widget(Handle(1), column, modifiers = mapOf("0:horizontalScroll#13" to PropValue.Lit("b", b = true)))
    assertFalse(generatedScrollsItself(horizontal))
  }

  @Test fun aRepeatsSourceIsItsRowsAndARowAnswersItsFields() {
    val doc = w(1, column, emptyMap(), w(2, "Repeat", mapOf("items" to lit("notes"), "item" to lit("note")), w(3, text)))
    val repeats = repeatSources(doc)
    assertEquals(mapOf("notes" to "note"), repeats)
    val mocks = mapOf("notes" to "2", "notes.note.title" to "A|B", "note.body" to "x|y|z", "title" to "Hi")
    val rows = previewValue("notes", repeats, mocks) as List<*>
    assertEquals(2, rows.size, "the source's mock is its row count")
    val second = rows[1] as Map<*, *>
    assertEquals("B", second["title"], "namespaced by the list field")
    assertEquals("y", second["body"], "the item variable's key, un-namespaced")
    assertEquals("{note.missing}", second["missing"])
    assertEquals(setOf("title", "body"), second.keys)
    assertEquals(3, (previewValue("notes", repeats, mapOf()) as List<*>).size, "three rows by default, as the legacy canvas")
    assertEquals("Hi", previewValue("title", repeats, mocks))
    assertEquals("{subtitle}", previewValue("subtitle", repeats, mocks), "an unset field shows its name")
    val past = MockRow("notes", "note", 5, mocks)
    assertEquals("B", past["title"], "a row past the values takes the last")
  }

  @Test fun theProblemsAreTheShownDocumentsAndThePanelHearsOncePerChange() {
    var heard = 0
    CanvasProblems.onChange = { heard++ }
    val a = w(1, column)
    CanvasProblems.begin(a)
    CanvasProblems.report("x is not drawn")
    CanvasProblems.report("x is not drawn")
    CanvasProblems.flush()
    CanvasProblems.flush()
    assertEquals(listOf("x is not drawn"), CanvasProblems.problems())
    assertEquals(1, heard)
    CanvasProblems.begin(a)
    CanvasProblems.flush()
    assertEquals(1, heard, "the same document keeps its problems")
    CanvasProblems.begin(w(1, column))
    CanvasProblems.flush()
    assertEquals(emptyList(), CanvasProblems.problems(), "another document's problems go")
    assertEquals(2, heard)
    CanvasProblems.report("y is not drawn")
    CanvasProblems.leave()
    assertEquals(emptyList(), CanvasProblems.problems(), "a legacy screen shows none of them")
    assertEquals(3, heard, "and the panel hears it at once")
  }

  @Test fun anEditorCanvasEnvTagsNodesAndSendsActionsToTheSink() {
    val doc = w(1, column)
    val env = editorCanvasEnv(doc, mapOf("title" to "Hi"))
    assertTrue(env.host.tagNodes)
    assertEquals("Hi", env.host.bind("title"))
    val sunk = mutableListOf<Pair<String, String?>>()
    val before = dev.keliver.portal.render.PreviewBindings.actionSink
    dev.keliver.portal.render.PreviewBindings.actionSink = { n, a -> sunk += n to a }
    try {
      env.host.action("open", 3)
      env.host.action("close", null)
    } finally {
      dev.keliver.portal.render.PreviewBindings.actionSink = before
    }
    assertEquals(listOf("open" to "3", "close" to null), sunk)
  }

  /**
   * The selection path end to end, short of pixels: the canvas's node tag crosses the product protocol and arrives on
   * the host widget's modifier, where [editorHandleOf] reads the node's handle (the hook then reports its bounds).
   */
  @Test fun aDrawnWidgetsHostModifierNamesItsNode() {
    val first = w(5, text, mapOf("text" to lit("one")))
    val second = w(-9, text, mapOf("text" to lit("two")))
    val root = ScopedChildren()
    val untagged = ScopedChildren()
    val a = canvasOnHost(root) {
      val env = CanvasEnv(
        object : CanvasHost {
          override val tagNodes: Boolean = true
        },
      )
      ComposeCanvas(first, env)
      ComposeCanvas(second, env)
    }
    val b = canvasOnHost(untagged) { ComposeCanvas(first, CanvasEnv()) }
    try {
      assertEquals(listOf<Int?>(5, -9), root.widgets.map { editorHandleOf(it.modifier) })
      assertEquals(listOf<Int?>(null), untagged.widgets.map { editorHandleOf(it.modifier) }, "off, no handle")
    } finally {
      a()
      b()
    }
  }

  /**
   * K2 (E14): an opened component is drawn inside an inset stage (a Box no document node has the handle of), so its root
   * is not flush with the frame's top edge; a screen is drawn as it is.
   */
  @Test fun anOpenedComponentIsDrawnInsideAnInsetStageAndAScreenIsNot() {
    val doc = w(5, text, mapOf("text" to lit("one")))
    assertEquals(doc, componentStaged(doc, showsComponent = false), "a screen is unchanged")
    val staged = componentStaged(doc, showsComponent = true) as DocNode.Widget
    assertEquals(listOf<DocNode>(doc), staged.children)
    assertTrue(staged.modifiers.keys.any { it.startsWith("0:padding") }, "inset by padding")
    val root = ScopedChildren()
    val env = CanvasEnv(
      object : CanvasHost {
        override val tagNodes: Boolean = true
      },
    )
    val done = canvasOnHost(root) { ComposeCanvas(staged, env) }
    try {
      assertEquals(listOf<Int?>(Int.MAX_VALUE), root.widgets.map { editorHandleOf(it.modifier) }, "the stage wraps the component, whose root is inside it")
    } finally {
      done()
    }
  }

  private val componentsJson = """
    [
      {"name":"Badge","props":[{"name":"label","kind":"Text","label":"Label"}],"events":[],"slots":[],
       "defaults":{"label":"Default"},"paramTypes":{"label":"String"},"transparent":true,"dependencies":[],
       "docBody":{"kind":"dev.keliver.portal.document.DocNode.Widget","handle":-10,"type":"$column","children":[
         {"kind":"dev.keliver.portal.document.DocNode.Widget","handle":-11,"type":"$text","props":{"text":
           {"kind":"dev.keliver.portal.document.PropValue.Bind","field":"label"}}}]},
       "body":null},
      {"name":"Tap","props":[],"events":[{"name":"onTap","required":true}],"slots":[],"defaults":{},
       "paramTypes":{"onTap":"() -> Unit"},"transparent":false,"dependencies":[],
       "diagnostic":"body contains code outside the portal grammar (opaque)","body":null}
    ]
  """.trimIndent()

  @Test fun theRelaysComponentBodiesAreReadAndGivenToTheCanvasAsComponents() {
    val bodies = parseComponentBodies(componentsJson)
    assertEquals(setOf("Badge"), bodies.keys, "an opaque component has no body")
    val registry = parseComponents(componentsJson)
    val badge = canvasComponentOf("Badge", registry, bodies)!!
    assertEquals(setOf("label"), badge.params)
    assertEquals(mapOf<String, Any?>("label" to "Default"), badge.defaults)
    assertEquals(column, badge.body!!.type)
    val tap = canvasComponentOf("Tap", registry, bodies)!!
    assertEquals(null, tap.body)
    assertEquals(setOf("onTap"), tap.events)
    assertEquals("body contains code outside the portal grammar (opaque)", tap.reason)
    assertEquals(null, canvasComponentOf("Nothing", registry, bodies), "no component by that name")
    assertEquals(emptyMap(), parseComponentBodies("not json") {}, "a relay older than docBody: no bodies, placeholders")
  }

  /** Review nit: one malformed entry loses only its own body, and says so. */
  @Test fun aMalformedComponentEntryLosesOnlyItsOwnBody() {
    val reported = mutableListOf<String>()
    val broken = componentsJson.replaceFirst("[", "[ {\"docBody\":{\"kind\":\"dev.keliver.portal.document.DocNode.Widget\",\"handle\":1,\"type\":\"x\"}},\n {\"name\":\"Bad\",\"docBody\":{\"kind\":\"nonsense\"}},")
    val bodies = parseComponentBodies(broken) { reported += it }
    assertEquals(setOf("Badge"), bodies.keys, "the good component keeps its body")
    assertEquals(2, reported.size, reported.toString())
  }

  /**
   * The editor's own env draws an instance through the product host: each widget of the expansion carries the INSTANCE's
   * handle (so a click selects the instance), and an opaque component is a placeholder that is reported, not dropped.
   */
  @Test fun anInstanceOfAnAppComponentIsDrawnAndTaggedWithTheInstance() {
    setEditorComponents(parseComponents(componentsJson))
    setEditorComponentBodies(parseComponentBodies(componentsJson))
    try {
      val badge = w(100, "Badge", mapOf("label" to lit("Hi")))
      val other = w(101, "Badge", mapOf("label" to lit("There")))
      val tap = w(102, "Tap")
      val root = ScopedChildren()
      val env = editorCanvasEnv(badge, emptyMap())
      CanvasProblems.begin(badge)
      val done = canvasOnHost(root) {
        ComposeCanvas(badge, env)
        ComposeCanvas(other, env)
        ComposeCanvas(tap, env)
      }
      try {
        assertEquals(listOf<Int?>(100, 101, 102), root.widgets.map { editorHandleOf(it.modifier) })
        assertTrue(CanvasProblems.problems().any { it.startsWith("Tap is an app component drawn as a placeholder: body contains code") })
        assertFalse(CanvasProblems.problems().any { it.contains("does not draw app components yet") })
      } finally {
        done()
      }
    } finally {
      setEditorComponents(dev.keliver.portal.EmptyComponentRegistry)
      setEditorComponentBodies(emptyMap())
    }
  }

  /**
   * MS4-30: a component whose body forwards `modifier` to ONE widget and reads a `Color` parameter is drawn as that widget (no
   * wrapper Box, no placeholder), with the instance's modifier on it and the instance's handle, and reports no problem.
   */
  @Test fun anInstanceWithAForwardedModifierAndAColorArgumentIsDrawnNotAPlaceholder() {
    val chip = dev.keliver.portal.ComponentSpec(
      name = "Chip",
      props = emptyList(),
      events = emptyList(),
      paramTypes = linkedMapOf("label" to "String", "color" to "Color", "modifier" to "Modifier"),
      defaults = mapOf("color" to "4278190335"),
    )
    val body = w(
      -1,
      text,
      mapOf("text" to PropValue.Bind("label"), "color" to PropValue.Bind("color"), "portal.forwardsModifier" to PropValue.Lit("b", b = true)),
    )
    setEditorComponents(dev.keliver.portal.MapComponentRegistry(listOf(chip)))
    setEditorComponentBodies(mapOf("Chip" to body))
    try {
      val padding = mapOf(
        "0:padding#2" to PropValue.Lit("b", b = true),
        "0:padding#2.horizontal" to PropValue.Lit("c", s = "20"),
        "0:padding#2.vertical" to PropValue.Lit("c", s = "20"),
      )
      val instance = DocNode.Widget(
        Handle(100),
        "Chip",
        mapOf("label" to lit("New"), "color" to PropValue.Lit("c", s = "4294198070")),
        padding,
      )
      val root = ScopedChildren()
      val env = editorCanvasEnv(instance, emptyMap())
      CanvasProblems.begin(instance)
      val done = canvasOnHost(root) { ComposeCanvas(instance, env) }
      try {
        assertEquals(listOf<Int?>(100), root.widgets.map { editorHandleOf(it.modifier) }, "one widget (the body's Text), the instance's")
        assertEquals(emptyList(), CanvasProblems.problems())
      } finally {
        done()
      }
    } finally {
      setEditorComponents(dev.keliver.portal.EmptyComponentRegistry)
      setEditorComponentBodies(emptyMap())
    }
  }

  /** [content] in a guest composition whose changes are applied to [root] by the product host; returns its cancel. */
  private fun canvasOnHost(root: ScopedChildren, content: @Composable () -> Unit): () -> Unit {
    val protocol = KeliverComposeHostProtocol.create(Json, ProtocolMismatchHandler.Throwing)
    val guest = DefaultGuestProtocolAdapter(hostVersion = guestRedwoodVersion, widgetSystemFactory = KeliverComposeProtocolWidgetSystemFactory)
    val host = HostProtocolAdapter(
      guestVersion = guestRedwoodVersion,
      container = root,
      protocol = protocol,
      widgetSystem = keliverComposeWidgetSystem(),
      eventSink = { guest.sendEvent(it.toProtocol()) },
      leakDetector = LeakDetector.none(),
    )
    guest.initChangesSink(
      object : ChangesSink {
        override fun sendChanges(changes: List<dev.keliver.protocol.Change>) {
          host.sendChanges(changes.mapNotNull { UiChange.fromProtocol(protocol, it) })
        }
      },
    )
    val clock = BroadcastFrameClock()
    val composition = ProtocolRedwoodComposition(
      scope = CoroutineScope(Dispatchers.Unconfined + clock),
      guestAdapter = guest,
      widgetVersion = UInt.MAX_VALUE,
      onBackPressedDispatcher = object : OnBackPressedDispatcher {
        override fun addCallback(onBackPressedCallback: OnBackPressedCallback): Cancellable = object : Cancellable {
          override fun cancel() = Unit
        }
      },
      saveableStateRegistry = null,
      uiConfigurations = MutableStateFlow(UiConfiguration()),
    )
    composition.setContent(content)
    clock.sendFrame(0L)
    guest.emitChanges()
    return { composition.cancel() }
  }
}
