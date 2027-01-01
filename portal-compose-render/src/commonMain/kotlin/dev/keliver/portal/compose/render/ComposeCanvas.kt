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
package dev.keliver.portal.compose.render

import androidx.compose.runtime.Composable
import dev.keliver.compose.foundation.lazy.LazyItemScope
import dev.keliver.compose.foundation.lazy.LazyListScope
import dev.keliver.compose.foundation.lazy.items
import dev.keliver.compose.foundation.lazy.itemsIndexed
import dev.keliver.compose.ui.Modifier
import dev.keliver.compose.ui.platform.testTag
import dev.keliver.portal.document.DocNode
import dev.keliver.portal.document.PropValue
import dev.keliver.portal.document.toAny
import kotlinx.serialization.KSerializer
import kotlinx.serialization.json.Json

/**
 * What the canvas needs from its host for one document (ED0, docs/ED0_SPIKE.md): preview values for bindings, a sink for
 * the actions a tap runs, a place to report what it could not draw, the app's components, and the editor's selection
 * mode. Every member has a default, so a host implements what it has and a member added later is a compatible default
 * ([CanvasEnv] holds nothing but this: its constructor never grows).
 */
public interface CanvasHost {
  /**
   * MS4-30 slice 2, the editor's selection: each drawn widget also carries the guest's `Modifier.testTag` of
   * [EDITOR_NODE_TAG] and its document node's handle (a Repeat's rows, their template's), which the editor's host hook
   * turns into the node's bounds. Off (the default) the canvas sends exactly what the compiled screen sends. A member of
   * the host, not a constructor parameter of [CanvasEnv], so a later canvas option is one more default member here.
   */
  public val tagNodes: Boolean get() = false

  /**
   * A binding's preview value (a component parameter, a screen field `x` of `b.x`), or null. A Repeat's source is a
   * [List]; a row that is a [Map] answers its item's fields (`note.title` is row `note`'s `title`). A [String] bound
   * where a number or a Boolean is asked for is read as one (the editor's preview values are text).
   */
  public fun bind(field: String): Any? = null

  /** An action the canvas ran: its name and argument. */
  public fun action(name: String, argument: Any?) {}

  /** Something the canvas did not draw, and why. */
  public fun problem(message: String) {}

  /**
   * MS4-30 follow-up (owner decision 8): the app component named [name], or null when the name is no component of the
   * app (the canvas then reports it as a widget missing from the generated catalog). An instance is drawn by expanding
   * the component's [CanvasComponent.body]; a component that has none is drawn as a labelled placeholder.
   */
  public fun component(name: String): CanvasComponent? = null
}

/**
 * ED0 (docs/ED0_SPIKE.md): the environment [ComposeCanvas] draws in, around its [host]. The constructor takes nothing
 * else and will not: what the canvas asks of the editor is a member of [CanvasHost].
 */
public class CanvasEnv(public val host: CanvasHost = object : CanvasHost {}) {
  internal val tagNodes: Boolean get() = host.tagNodes

  internal fun bind(field: String): Any? = host.bind(field)

  internal fun action(name: String, argument: Any?) = host.action(name, argument)

  internal fun problem(message: String) = host.problem(message)

  internal fun component(name: String): CanvasComponent? = host.component(name)

  /** Set on the environment of a component's expansion (see [inComponent]); null on the screen's own. */
  internal var frame: ComponentFrame? = null
    private set

  /**
   * This environment for the body of the instance [frame] describes: the same preview values and problems, node tags
   * carrying the instance's handle, and the body's events routed to the instance's own actions.
   */
  internal fun inComponent(frame: ComponentFrame): CanvasEnv {
    val outer = this
    val events = frame.component.events
    val inner = object : CanvasHost by host {
      override fun action(name: String, argument: Any?) {
        if (name !in events) {
          outer.action(name, argument)
        } else {
          (frame.instance.props[name] as? PropValue.Action)?.let { a ->
            val given = a.arg
            val sent = when {
              given == "it" -> argument
              given != null && given.substringBefore('.') in frame.callerItems -> valueOf(given, frame.callerItems, frame.caller)
              else -> given
            }
            frame.caller.action(a.name, sent)
          }
        }
      }
    }
    return CanvasEnv(inner).also { it.frame = frame }
  }
}

/**
 * An app component as the canvas needs it (MS4-30 follow-up, owner decision 8). A [body] that is null is a component the
 * canvas cannot expand (its body holds code outside the grammar, or it reads a parameter the canvas cannot bind); the
 * canvas draws a placeholder with [reason]. An interface with default members, so a later member is a compatible default.
 */
public interface CanvasComponent {
  public val name: String

  /** The definition's root, its parameters read as bindings. Null: not expandable. */
  public val body: DocNode.Widget?

  /** Every value parameter: a body binding to one reads the instance's argument, else its default. */
  public val params: Set<String> get() = emptySet()

  /** The lambda parameters: a body action named so runs the instance's action of that name. */
  public val events: Set<String> get() = emptySet()

  /**
   * The signature's literal defaults, by parameter, as a binding's preview value is read: a [String], a [Number] (Int,
   * Long, Float or Double), a [Boolean], or a Compose value as its wire JSON [String]. A parameter with no default is absent.
   */
  public val defaults: Map<String, Any?> get() = emptyMap()

  /**
   * The content slots' names (a `Slot` node of the body so named draws the instance's content). The content for slot `s`
   * is the instance's child node of type `slot:s`; a component with ONE slot also takes the instance's own children.
   */
  public val slots: Set<String> get() = emptySet()

  /** Why [body] is null, as the placeholder and the problems panel say it. */
  public val reason: String? get() = null

  /**
   * U83: the component's root as a function of the instance's arguments (each parameter bound to its argument or default),
   * for a component whose definition is not read as a [body]: an app component is the host's own Compose code (`Int.sp`, a
   * derived `val`, `when`), which the ingest does not read. Used only when [body] is null; null, or a null result: the placeholder.
   */
  @ExperimentalRecipeExpansions
  public val expand: ((args: Map<String, Any?>) -> DocNode.Widget?)? get() = null
}

/** One component instance being expanded: what its body's nodes are tagged with and where its content slots draw. */
internal class ComponentFrame(
  /** The handle every drawn node of the expansion carries: the outermost instance's (a click selects the instance). */
  val handle: Long,
  val instance: DocNode.Widget,
  val component: CanvasComponent,
  /** The environment, items and scopes the instance stands in: its slot content is drawn there, its arguments read there. */
  val caller: CanvasEnv,
  val callerItems: Map<String, Any?>,
  val callerScopes: ScopeChain,
  /** The components being expanded, outermost first (a cycle is a placeholder). */
  val stack: List<String>,
  /** The instance's arguments bound to the component's parameters (the body's items). */
  val args: Map<String, Any?> = emptyMap(),
  /** The instance's Compose modifiers a body that forwards its `modifier` parameter puts on that widget (empty otherwise). */
  val instanceModifiers: Map<String, PropValue> = emptyMap(),
  /** The root the instance expands to: the component's [CanvasComponent.body], or what its [CanvasComponent.expand] made of [args]. */
  val body: DocNode.Widget? = component.body,
)

/** The prefix of the test tag [CanvasEnv.tagNodes] puts on each drawn widget; the document handle follows it. */
public const val EDITOR_NODE_TAG: String = "keliver-editor:"

/**
 * Draws [root], a document read from Compose-shaped code, inside the guest composition the editor
 * runs: each Compose node (`<guest fq>#<tag>`) calls its generated guest stub, Repeats and
 * Conditions are evaluated against [env]'s preview values. Called where a guest composable is
 * (the browser guest of the editor, or a test's guest composition).
 */
@Composable
public fun ComposeCanvas(root: DocNode, env: CanvasEnv) {
  CanvasNode(root, env, emptyMap(), ScopeChain.Empty)
}

/**
 * The receivers the slot lambdas around a node gave, innermost first (MS4-30 slice 4): what Kotlin's implicit receivers are
 * to compiled code. A scope-receiving widget (`RowScope.NavigationBarItem`) and a scoped modifier (`RowScope.weight`) find
 * the nearest receiver of their type, through any wrapper that gave a scope of its own (`NavigationBar { AnimatedVisibility { … } }`).
 */
internal class ScopeChain private constructor(@PublishedApi internal val scopes: List<Any>) {
  /** This chain with [scope] innermost (a slot without a receiver pushes nothing). */
  fun with(scope: Any?): ScopeChain = if (scope == null) this else ScopeChain(listOf(scope) + scopes)

  /**
   * The innermost receiver that is a [T], or null. [marker] is [T]'s DSL marker (null: none): the search stops at an inner
   * receiver carrying the same marker, as Kotlin refuses an outer layout scope behind an inner one
   * (`Column { Box { Text(Modifier.weight(1f)) } }` does not compile), so the canvas does not draw what would not compile.
   */
  inline fun <reified T : Any> find(marker: String? = null): T? {
    for (s in scopes) {
      if (s is T) return s
      if (marker != null && scopeMarkerOf(s) == marker) return null
    }
    return null
  }

  companion object {
    val Empty = ScopeChain(emptyList())
  }
}

@Composable
private fun CanvasNode(node: DocNode, env: CanvasEnv, items: Map<String, Any?>, scopes: ScopeChain) {
  when (node) {
    is DocNode.RawCode -> env.problem("RawCode is not drawn: ${node.text.lineSequence().first()}")
    is DocNode.Widget -> when {
      // The root the recognizer makes up around a body of several statements: the children, in place (as the device does).
      node.synthetic -> for (c in node.children) CanvasNode(c, env, items, scopes)
      node.type == "Repeat" -> {
        val field = (node.props["items"] as? PropValue.Lit)?.s.orEmpty()
        val item = (node.props["item"] as? PropValue.Lit)?.s ?: "it"
        val list = valueOf(field, items, env) as? List<*> ?: emptyList<Any?>()
        for (x in list) {
          for (c in node.children) CanvasNode(c, env, items + (item to x), scopes)
        }
      }
      node.type == "Condition" -> {
        val holds = condition(node, env, items)
        val elseNode = node.children.lastOrNull()?.takeIf { it is DocNode.Widget && it.type == "Else" } as? DocNode.Widget
        val chosen = if (holds) node.children.filter { it !== elseNode } else elseNode?.children.orEmpty()
        for (c in chosen) CanvasNode(c, env, items, scopes)
      }
      node.type == "Slot" && env.frame?.component?.slots?.contains((node.props["name"] as? PropValue.Lit)?.s) == true -> {
        // A content slot of the component: the instance's content for it, drawn where the instance stands (their own handles).
        val f = env.frame!!
        for (c in slotContent(f, (node.props["name"] as PropValue.Lit).s.orEmpty())) CanvasNode(c, f.caller, f.callerItems, f.callerScopes)
      }
      // The expansion of a component's body, inside the Box that carries the instance's own modifiers (ComponentInstance).
      node.type == COMPONENT_BODY && env.frame != null -> {
        val f = env.frame!!
        f.body?.let { CanvasNode(it, env, f.args, ScopeChain.Empty) }
      }
      env.component(node.type) != null -> ComponentInstance(node, env.component(node.type)!!, env, items, scopes)
      else -> {
        val forwarded = (node.props[COMPONENT_FORWARDS_MODIFIER_PROP] as? PropValue.Lit)?.b == true
        val frame = env.frame
        // A body that forwards `modifier` to this widget: the instance's modifiers first (they read the caller's items and
        // scopes, so a Row's `weight` reaches the instance), then the body's own chain (`modifier.padding(8.dp)`).
        val start = if (forwarded && frame != null) {
          modifierOf(frame.instanceModifiers, frame.caller, frame.callerItems, frame.callerScopes)
        } else {
          Modifier
        }
        val modified = modifierOf(node.modifiers, env, items, scopes, start)
        val modifier = if (env.tagNodes) modified.testTag("$EDITOR_NODE_TAG${env.frame?.handle ?: node.handle.v}") else modified
        val args = CanvasArgs(node.props, env, items, node.type)
        if (!renderGenerated(node.type, args, modifier, CanvasSlots(node, env, items, scopes))) {
          env.problem(skippedGenerated(node.type)?.let { "${node.type} is not drawn yet: $it" } ?: "${node.type} is not a widget of the generated catalog")
        }
      }
    }
  }
}

/**
 * An app component's instance, drawn as on the device: its body expanded with the instance's arguments bound to the
 * component's parameters (a parameter the instance leaves out takes the signature's default), nodes tagged with the
 * instance. A component without a body, or one already being expanded (a cycle), is a placeholder.
 */
@Composable
private fun ComponentInstance(node: DocNode.Widget, component: CanvasComponent, env: CanvasEnv, items: Map<String, Any?>, scopes: ScopeChain) {
  val outer = env.frame
  val handle = outer?.handle ?: node.handle.v
  val stack = outer?.stack.orEmpty() + component.name
  val cycle = component.name in outer?.stack.orEmpty()
  val args = LinkedHashMap<String, Any?>()
  for (p in component.params) {
    val given = node.props[p]
    args[p] = if (given != null) instanceArgument(given, items, env) else component.defaults[p]
  }
  @OptIn(ExperimentalRecipeExpansions::class)
  val body = component.body ?: if (cycle) null else component.expand?.invoke(args)
  // The instance's own modifiers: the Compose elements are drawn on the box around the expansion (the placeholder's own box
  // when it is one); any other (a legacy-shaped modifier, which a generated screen's instance gets from the recognizer) is reported.
  val own = node.modifiers.filterKeys { ELEMENT.matches(it.substringBefore('.')) }
  node.modifiers.keys.firstOrNull { it !in own }?.let {
    env.problem("${component.name}: the instance's modifier `${it.substringBefore('.')}` is not a Compose modifier; it is not drawn")
  }
  if (body == null || cycle) {
    val frame = ComponentFrame(handle, node, component, env, items, scopes, stack)
    val reason = if (cycle) "a component that contains itself" else component.reason ?: "its body is not drawn"
    env.problem("${component.name} is an app component drawn as a placeholder: $reason")
    // The component's text arguments, in reading order (the call's own order): what the author wrote on the screen, not a complaint.
    val texts = node.props.keys.filter { it in component.params }.mapNotNull { k ->
      val given = node.props.getValue(k)
      (if (given is PropValue.Lit && given.tag == "c") null else args[k] as? String)?.takeIf { it.isNotBlank() }
    }.take(MAX_SHOWN_TEXTS).map { it.replace(LINE_BREAKS, " ").let { s -> if (s.length > MAX_SHOWN_LENGTH) s.take(MAX_SHOWN_LENGTH) + "…" else s } }
    CanvasNode(placeholderNode(node, component.name, reason, own, texts), env.inComponent(frame), items, scopes)
    return
  }
  val forwards = forwardsModifier(body)
  val frame = ComponentFrame(handle, node, component, env, items, scopes, stack, args, if (forwards) own else emptyMap(), body)
  val inside = env.inComponent(frame)
  if (own.isEmpty() || forwards) {
    CanvasNode(body, inside, args, ScopeChain.Empty)
  } else {
    // A body that does not forward its `modifier` parameter: the instance's modifiers wrap the expansion in a Box, as they sit
    // around the call on a device.
    val wrapper = DocNode.Widget(
      handle = node.handle,
      type = PLACEHOLDER_BOX,
      modifiers = own,
      children = listOf(DocNode.Widget(handle = node.handle, type = COMPONENT_BODY)),
    )
    // The wrapper stands where the instance stands: its modifiers read the caller's items and scopes (a RowScope's `weight`).
    CanvasNode(wrapper, inside, items, scopes)
  }
}

/** Whether [n] or something under it is the widget the body forwards `modifier` to (another component's body is not under it). */
private fun forwardsModifier(n: DocNode): Boolean =
  n is DocNode.Widget && ((n.props[COMPONENT_FORWARDS_MODIFIER_PROP] as? PropValue.Lit)?.b == true || n.children.any(::forwardsModifier))

/** The content the instance gives the component's slot [name]: its `slot:<name>` child's, or, for a one-slot component, its own children. */
private fun slotContent(f: ComponentFrame, name: String): List<DocNode> {
  val named = f.instance.children.firstOrNull { it is DocNode.Widget && it.type == "slot:$name" } as? DocNode.Widget
  return when {
    named != null -> named.children
    f.component.slots.size == 1 -> f.instance.children
    else -> emptyList()
  }
}

/** An instance's argument as the component's parameter holds it: its value in the caller's context. */
private fun instanceArgument(v: PropValue, items: Map<String, Any?>, env: CanvasEnv): Any? = when (v) {
  is PropValue.Lit -> if (v.tag == "c") v.s else v.toAny()
  is PropValue.Bind -> valueOf(v.field, items, env)
  is PropValue.Token -> v.value.toAny()
  is PropValue.Template -> v.parts.joinToString("") { p -> instanceArgument(p, items, env)?.toString().orEmpty() }
  else -> null
}

/**
 * The prop the recognizer sets on the widget a component's body forwards its `modifier` parameter to (portal-core's
 * `COMPONENT_FORWARDS_MODIFIER_PROP`; this published module does not depend on portal-core, so a test in portal-ingest
 * keeps the two equal).
 */
internal const val COMPONENT_FORWARDS_MODIFIER_PROP = "portal.forwardsModifier"

/** portal-core's `SLOT_PARAM_PROP_PREFIX` (`SlotParameterIngestTest` checks portal-core's copy only; the canvas tests, which read the prop by this copy, fail if the two differ): the prop that names a slot lambda's parameter. */
internal const val SLOT_PARAM_PROP_PREFIX = "portal.slotParam:"

private const val PLACEHOLDER_BOX = "dev.keliver.compose.foundation.layout.Box#1"
private const val PLACEHOLDER_TEXT = "dev.keliver.compose.material3.Text#7"

/** The canvas's own node type for "the component's body goes here" (inside the Box that carries the instance's modifiers). */
private const val COMPONENT_BODY = "keliver.canvas.ComponentBody"

/** The fallback box shows at most this many of the call's text arguments, each cut to this many characters, line breaks flattened. */
private const val MAX_SHOWN_TEXTS = 3
private const val MAX_SHOWN_LENGTH = 40
private val LINE_BREAKS = Regex("\\s*[\\r\\n]+\\s*")

/**
 * Decision 8's placeholder: a tinted box with the component's name and why it is not drawn, standing at the instance's
 * place, with the instance's own Compose modifiers [own] first (so its padding or size changes the box as it would the instance).
 */
private fun placeholderNode(
  instance: DocNode.Widget,
  name: String,
  reason: String,
  own: Map<String, PropValue>,
  texts: List<String> = emptyList(),
): DocNode.Widget {
  val shown = texts.joinToString("") { " “$it”" }
  fun lit(tag: String, s: String) = PropValue.Lit(tag, s = s)
  val shift = own.keys.maxOfOrNull { it.substringBefore(':').toInt() + 1 } ?: 0
  return DocNode.Widget(
    handle = instance.handle,
    type = PLACEHOLDER_BOX,
    modifiers = own + mapOf(
      "$shift:background#18" to PropValue.Lit("b", b = true),
      "$shift:background#18.color" to lit("c", "{\"ref\":\"colorScheme.surfaceVariant\"}"),
      "${shift + 1}:padding#2" to PropValue.Lit("b", b = true),
      "${shift + 1}:padding#2.horizontal" to lit("c", "12"),
      "${shift + 1}:padding#2.vertical" to lit("c", "12"),
    ),
    children = listOf(
      DocNode.Widget(
        handle = instance.handle,
        type = PLACEHOLDER_TEXT,
        props = mapOf("text" to lit("s", "▢ $name$shown: $reason"), "fontSize" to lit("c", "\"12sp\"")),
      ),
    ),
  )
}

/** A single-term condition (`field`, `test`, `negate`), as a Condition node's props hold it. */
private fun condition(node: DocNode.Widget, env: CanvasEnv, items: Map<String, Any?>): Boolean {
  val field = (node.props["field"] as? PropValue.Lit)?.s ?: return false
  val v = valueOf(field, items, env)
  val holds = when ((node.props["test"] as? PropValue.Lit)?.s) {
    null -> v == true || (v as? String)?.trim() == "true"
    "empty" -> (v as? String).isNullOrEmpty()
    "blank" -> (v as? String).isNullOrBlank()
    // NF5 B2: `route == null` on a kind screen. The canvas draws the screen with a sample route bound (never the shell),
    // so the route is not null: the data branch is the one drawn, and `route?.title` reads the mock bound to `title`.
    // Only on the screen itself: a null test in an app component's body (a nullable parameter) is still reported below.
    "null" -> false.also { if (env.frame != null) env.problem("the ED0 canvas reads only single-term Boolean and emptiness conditions") }
    else -> false.also { env.problem("the ED0 canvas reads only single-term Boolean and emptiness conditions") }
  }
  return holds != ((node.props["negate"] as? PropValue.Lit)?.b == true)
}

/** A Compose node's modifier map, element by element in chain order, applied through the stubs. */
@Composable
private fun modifierOf(mods: Map<String, PropValue>, env: CanvasEnv, items: Map<String, Any?>, scopes: ScopeChain, modifier: Modifier = Modifier): Modifier {
  var m: Modifier = modifier
  val heads = mods.keys.filter { '.' !in it && ELEMENT.matches(it) }.sortedBy { it.substringBefore(':').toInt() }
  for (h in heads) {
    val args = mods.filterKeys { it.startsWith("$h.") }.mapKeys { it.key.substringAfter("$h.") }
    val canvasArgs = CanvasArgs(args, env, items, h)
    val key = h.substringAfter(':')
    // The core group's hand-written modifiers (testTag, semantics, clearAndSetSemantics) are not generated: CanvasHandModifiers.
    m = applyGenerated(m, key, canvasArgs, scopes) ?: applyHand(m, key, canvasArgs)
      ?: m.also { env.problem("the modifier $h is not drawn (not generated, an argument missing, or outside its scope)") }
  }
  if (mods.keys.any { !ELEMENT.matches(it.substringBefore('.')) }) env.problem("a legacy modifier on a Compose node is not drawn")
  return m
}

private val ELEMENT = Regex("""^\d+:[A-Za-z_]\w*#\d+$""")

/** A binding's value: a Repeat's item (or a field of an item that is a [Map]), else the environment's. */
internal fun valueOf(field: String, items: Map<String, Any?>, env: CanvasEnv): Any? {
  if (field in items) return items[field]
  val head = field.substringBefore('.')
  if (head != field && head in items) {
    val row = items[head]
    if (row is Map<*, *>) return row[field.substringAfter('.')]
  }
  return env.bind(field)
}

/** A node's (or one modifier element's) arguments, decoded as the generated stub call asks for them. */
internal class CanvasArgs(
  private val values: Map<String, PropValue>,
  private val env: CanvasEnv,
  private val items: Map<String, Any?>,
  private val owner: String,
) {
  public fun has(name: String): Boolean = name in values

  public fun string(name: String): String? = resolve(values[name])?.let { it as? String ?: it.toString() }

  public fun int(name: String): Int? = (resolve(values[name]) as? Number)?.toInt() ?: bound(name)?.toIntOrNull()

  public fun bool(name: String): Boolean? = resolve(values[name]) as? Boolean ?: bound(name)?.toBooleanStrictOrNull()

  public fun float(name: String): Float? = (resolve(values[name]) as? Number)?.toFloat() ?: bound(name)?.toFloatOrNull()

  public fun long(name: String): Long? = (resolve(values[name]) as? Number)?.toLong() ?: bound(name)?.toLongOrNull()

  public fun double(name: String): Double? = (resolve(values[name]) as? Number)?.toDouble() ?: bound(name)?.toDoubleOrNull()

  /** A bound argument's preview value when it is text (the editor's preview values are), trimmed; else null. */
  private fun bound(name: String): String? = (values[name] as? PropValue.Bind)?.let { (lookup(it.field) as? String)?.trim() }

  /** A Compose value, decoded from its wire JSON with its own codec (null: absent or `null`). */
  @Suppress("UNCHECKED_CAST")
  public fun <T> value(name: String, codec: KSerializer<T>): T? {
    val given = values[name]
    val lit = when (given) {
      is PropValue.Lit -> given
      // MS4-30: a component's Compose-typed parameter holds its wire JSON (an instance's literal or the signature's default).
      is PropValue.Bind -> when (val bound = lookup(given.field)) {
        // MS4-29: the value the slot's owner passed to its content (`Scaffold`'s measured padding), of the type the ingest checked.
        is SlotValue -> return bound.value as T
        is String -> PropValue.Lit("c", s = bound)
        null -> return null
        else -> return null.also { env.problem("$owner: `$name` is bound; the ED0 canvas draws a bound Compose value at its default") }
      }
      else -> return null.also { if (name in values) env.problem("$owner: `$name` is bound; the ED0 canvas draws a bound Compose value at its default") }
    }
    if (lit.tag != "c") return null
    val json = lit.s ?: return null
    if (json == "null") return null
    // A value whose JSON the guest's codec cannot read (a state's handle, say) is reported and left to the stub's default.
    // A serializer that is not a JsonCodec (IntSize) gives a harmless value and reports it: the canvas says so too.
    return reportingUnread(name) { decodeStrictly(name, codec, json) }
  }

  @OptIn(dev.keliver.compose.wire.KeliverGeneratedApi::class)
  private fun <T> reportingUnread(name: String, decode: () -> T): T {
    val before = dev.keliver.compose.wire.WireMismatches.sink
    val said = mutableListOf<String>()
    dev.keliver.compose.wire.WireMismatches.reset() // Each message is reported once per process; the canvas wants it on every draw.
    dev.keliver.compose.wire.WireMismatches.sink = { said += it }
    try {
      return decode()
    } finally {
      dev.keliver.compose.wire.WireMismatches.sink = before
      said.forEach { env.problem("$owner: `$name` could not be read from the document: $it") }
    }
  }

  @Suppress("UNCHECKED_CAST")
  private fun <T> decodeStrictly(name: String, codec: KSerializer<T>, json: String): T? {
    return try {
      // Review of #576: a static `Brush` the document keeps as written (`{"code":"Brush.…"}`) is read here, into the guest's own brush.
      if (codec === dev.keliver.compose.ui.graphics.BrushCodec) keptBrush(json)?.let { return it as T }
      // Strict here: a host draws a harmless value for a form it cannot read, the canvas says the document's value was not read.
      if (codec is dev.keliver.compose.wire.JsonCodec<*>) codec.fromJson(Json.parseToJsonElement(json)) as T else Json.decodeFromString(codec, json)
    } catch (e: Exception) {
      env.problem("$owner: `$name` could not be read from the document (${e::class.simpleName}: ${e.message?.take(80)})")
      null
    }
  }

  /** The brush a kept `{"code":"…"}` value writes, or null when [json] is not one (a wire brush); a text it cannot read throws. */
  private fun keptBrush(json: String): dev.keliver.compose.ui.graphics.Brush? {
    val code = (Json.parseToJsonElement(json) as? kotlinx.serialization.json.JsonObject)?.get("code") ?: return null
    return BrushSource.read((code as kotlinx.serialization.json.JsonPrimitive).content)
  }

  /** A recorded block's JSON (a `c`-tagged literal the document keeps as the guest recorded it), or null when absent. */
  fun json(name: String): String? = (values[name] as? PropValue.Lit)?.takeIf { it.tag == "c" }?.s

  /** Something this node or modifier could not draw (reported with its owner's name). */
  fun problem(message: String) = env.problem("$owner: $message")

  public fun action0(name: String): () -> Unit = { fire(name, null) }

  public fun action1(name: String): (Any?) -> Unit = { fire(name, it) }

  /** A required argument the node lacks: reported, and the node is not drawn. */
  public fun missing(name: String): Boolean {
    env.problem("$owner: `$name` is missing")
    return true
  }

  /** An argument the canvas cannot read (text that picks its own size): reported when the node has one, and the node is drawn without it. */
  public fun notDrawn(name: String) {
    val given = values[name] ?: return
    if (given is PropValue.Lit && given.tag == "c" && given.s == "null") return
    env.problem("$owner: the canvas draws this without its `$name`; a device draws it with it")
  }

  private fun fire(name: String, payload: Any?) {
    val a = values[name] as? PropValue.Action ?: return
    val arg = a.arg
    env.action(
      a.name,
      when {
        arg == "it" -> payload
        // An item's field (`onClick = { open(note.id) }` in a Repeat): the row's value.
        arg != null && arg.substringBefore('.') in items -> valueOf(arg, items, env)
        else -> arg
      },
    )
  }

  private fun resolve(v: PropValue?): Any? = when (v) {
    null -> null
    is PropValue.Lit -> if (v.tag == "c") v.s?.takeIf { it != "null" } else v.toAny()
    is PropValue.Bind -> lookup(v.field)
    is PropValue.Template -> v.parts.joinToString("") { p -> ((p as? PropValue.Lit)?.toAny() ?: resolve(p))?.toString().orEmpty() }
    is PropValue.Token -> v.value.toAny()
    else -> null.also { env.problem("$owner: a ${v::class.simpleName} value is drawn at its default by the ED0 canvas") }
  }

  private fun lookup(field: String): Any? = valueOf(field, items, env)
}

/** A slot lambda's real argument, in a node's value map under the content's own name for it (see [CanvasSlots.Render]). */
internal class SlotValue(val value: Any)

/** A node's slots: its own children (one required content slot) or its `slot:<name>` nodes' children. */
internal class CanvasSlots(
  private val node: DocNode.Widget,
  private val env: CanvasEnv,
  private val items: Map<String, Any?>,
  /** The receivers around this node: what its scope-receiving call and its slots' lambdas find their scope in. */
  @PublishedApi internal val scopes: ScopeChain,
) {
  private val slotted = node.children.any { it is DocNode.Widget && it.type.startsWith("slot:") }

  /** The nearest enclosing receiver that is a [T] (a scope-receiving widget's receiver), or null. */
  inline fun <reified T : Any> find(marker: String? = null): T? = scopes.find<T>(marker)

  /** A scope-receiving widget whose receiver no wrapper gave: reported, and the node is not drawn. */
  fun missingScope(type: String, scope: String): Boolean {
    env.problem("$type needs a $scope receiver; no enclosing slot gives one")
    return true
  }

  /** Whether the node passes the slot [name] (an optional slot it leaves out is absent, not empty). */
  public fun has(name: String): Boolean = if (slotted) node.children.any { it is DocNode.Widget && it.type == "slot:$name" } else node.children.isNotEmpty()

  /** The slot [name]'s content, its scoped modifiers resolved against [scope] (the slot lambda's receiver). */
  @Composable
  public fun Render(name: String, scope: Any?, slotValue: Any? = null) {
    val children = if (slotted) {
      (node.children.firstOrNull { it is DocNode.Widget && it.type == "slot:$name" } as? DocNode.Widget)?.children.orEmpty()
    } else {
      node.children
    }
    val inner = scopes.with(scope)
    // MS4-29: the value the owner passes its content (`Scaffold`'s padding) is visible under the author's own name for it.
    val declared = (node.props[SLOT_PARAM_PROP_PREFIX + name] as? PropValue.Lit)?.s
    val values = if (declared != null && slotValue != null) items + (declared to SlotValue(slotValue)) else items
    for (c in children) CanvasNode(c, env, values, inner)
  }

  /**
   * A list's content block (`LazyColumn { … }`), run against the guest's own [LazyListScope]: the document's
   * `lazy:item` / `lazy:items` / `lazy:itemsIndexed` children become `item { }`, `items(list) { }` and
   * `itemsIndexed(list) { }` calls, so the guest's window and the wire are the compiled screen's. A list's source is a
   * binding (or an enclosing item's field) with a preview value; code is not evaluated here (reported, and an empty list).
   * A literal `item(key = …)` is passed through (the guest sends it on the wire); any other key is code, reported and left out;
   * `contentType` is not on the wire and is not read.
   */
  fun lazyList(list: LazyListScope) {
    for (n in node.children) {
      val w = n as? DocNode.Widget
      if (w == null) {
        env.problem("a lazy list's content holds ${(n as? DocNode.RawCode)?.text?.lineSequence()?.first() ?: "a node"}: not drawn")
        continue
      }
      val itemName = (w.props["item"] as? PropValue.Lit)?.s ?: "it"
      when (w.type) {
        "lazy:item" -> {
          val key = literalKey(w)
          list.item(key = key) { LazyItem(w, this, items) }
        }
        "lazy:items" -> {
          reportItemsKey(w)
          list.items(lazySource(w)) { x -> LazyItem(w, this, items + (itemName to x)) }
        }
        "lazy:itemsIndexed" -> {
          val indexName = (w.props["index"] as? PropValue.Lit)?.s ?: "_"
          reportItemsKey(w)
          list.itemsIndexed(lazySource(w)) { i, x -> LazyItem(w, this, items + (indexName to i) + (itemName to x)) }
        }
        else -> env.problem("${w.type} is not a lazy-list statement the canvas draws")
      }
    }
  }

  /**
   * An `item`'s `key = …`: a String, Int or Long literal is passed to the guest's `item(key = …)` (the guest sends it on the wire,
   * as the compiled screen does). Any other key is code the canvas does not evaluate: reported, and the item drawn without a key.
   */
  private fun literalKey(w: DocNode.Widget): Any? {
    val text = (w.props["key"] as? PropValue.Lit)?.s?.trim() ?: return null
    val key: Any? = when {
      text.length >= 2 && text.startsWith("\"") && text.endsWith("\"") && '"' !in text.substring(1, text.length - 1) &&
        '\\' !in text && '$' !in text -> text.substring(1, text.length - 1)
      text.endsWith("L") -> text.dropLast(1).toLongOrNull()
      else -> text.toIntOrNull()
    }
    if (key == null) env.problem("a lazy item's key `$text` is code the ED0 canvas does not evaluate (only a String, Int or Long literal is passed on); the item is drawn without a key")
    return key
  }

  /** An `items(…, key = { … })` key is a lambda over the item: code the canvas does not evaluate (reported, items drawn keyed by index). */
  private fun reportItemsKey(w: DocNode.Widget) {
    val text = (w.props["key"] as? PropValue.Lit)?.s?.trim() ?: return
    env.problem("a lazy list's key `$text` is code the ED0 canvas does not evaluate; its items are drawn keyed by position")
  }

  /** The list a lazy `items` node iterates:the preview value of its source, or an empty list with the reason. */
  private fun lazySource(w: DocNode.Widget): List<Any?> {
    val source = (w.props["items"] as? PropValue.Lit)?.s.orEmpty()
    // MS4-29: `items(12) { index -> }`: a count literal is the indices 0 until 12 (the guest's `items(count)` is `items(0 until count)`).
    source.trim().takeIf { t -> t.isNotEmpty() && t.all { it.isDigit() } }?.toIntOrNull()?.let { n -> return List(n) { it } }
    val value = if (source in items) items[source] else env.bind(source)
    return (value as? List<*>) ?: emptyList<Any?>().also {
      env.problem("a lazy list's source `$source` has no list value in the preview (a binding with a preview value is drawn; code is not evaluated)")
    }
  }

  /** One lazy item's statements, with the item's `LazyItemScope` innermost (so `fillParentMaxWidth` and `animateItem` resolve). */
  @Composable
  private fun LazyItem(w: DocNode.Widget, itemScope: LazyItemScope, values: Map<String, Any?>) {
    val inner = scopes.with(itemScope)
    for (c in w.children) CanvasNode(c, env, values, inner)
  }
}
