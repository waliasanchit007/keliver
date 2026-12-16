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
 * ED0 (docs/ED0_SPIKE.md): what the canvas needs from the editor for one document — preview
 * values for bindings, a sink for the actions a tap runs, and a place to report what it could not
 * draw.
 */
public class CanvasEnv(
  /**
   * A binding's preview value (a component parameter, a screen field `x` of `b.x`), or null. A Repeat's source is a
   * [List]; a row that is a [Map] answers its item's fields (`note.title` is row `note`'s `title`). A [String] bound
   * where a number or a Boolean is asked for is read as one (the editor's preview values are text).
   */
  public val bind: (String) -> Any? = { null },
  /** An action the canvas ran: its name and argument. */
  public val action: (String, Any?) -> Unit = { _, _ -> },
  /** Something the canvas did not draw, and why. */
  public val problem: (String) -> Unit = {},
  /**
   * MS4-30 slice 2, the editor's selection: each drawn widget also carries the guest's `Modifier.testTag` of
   * [EDITOR_NODE_TAG] and its document node's handle (a Repeat's rows, their template's), which the editor's host hook
   * turns into the node's bounds. Off (the default) the canvas sends exactly what the compiled screen sends.
   */
  public val tagNodes: Boolean = false,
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
      else -> {
        val modified = modifierOf(node.modifiers, env, items, scopes)
        val modifier = if (env.tagNodes) modified.testTag("$EDITOR_NODE_TAG${node.handle.v}") else modified
        val args = CanvasArgs(node.props, env, items, node.type)
        if (!renderGenerated(node.type, args, modifier, CanvasSlots(node, env, items, scopes))) {
          env.problem(skippedGenerated(node.type)?.let { "${node.type} is not drawn yet: $it" } ?: "${node.type} is not a widget of the generated catalog")
        }
      }
    }
  }
}

/** A single-term condition (`field`, `test`, `negate`), as a Condition node's props hold it. */
private fun condition(node: DocNode.Widget, env: CanvasEnv, items: Map<String, Any?>): Boolean {
  val field = (node.props["field"] as? PropValue.Lit)?.s ?: return false
  val v = valueOf(field, items, env)
  val holds = when ((node.props["test"] as? PropValue.Lit)?.s) {
    null -> v == true || (v as? String)?.trim() == "true"
    "empty" -> (v as? String).isNullOrEmpty()
    "blank" -> (v as? String).isNullOrBlank()
    else -> false.also { env.problem("the ED0 canvas reads only single-term Boolean and emptiness conditions") }
  }
  return holds != ((node.props["negate"] as? PropValue.Lit)?.b == true)
}

/** A Compose node's modifier map, element by element in chain order, applied through the stubs. */
@Composable
private fun modifierOf(mods: Map<String, PropValue>, env: CanvasEnv, items: Map<String, Any?>, scopes: ScopeChain): Modifier {
  var m: Modifier = Modifier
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
  public fun <T> value(name: String, codec: KSerializer<T>): T? {
    val lit = values[name] as? PropValue.Lit ?: return null.also { if (name in values) env.problem("$owner: `$name` is bound; the ED0 canvas draws a bound Compose value at its default") }
    if (lit.tag != "c") return null
    val json = lit.s ?: return null
    if (json == "null") return null
    // A value whose JSON the guest's codec cannot read (a state's handle, say) is reported and left to the stub's default.
    return try {
      Json.decodeFromString(codec, json)
    } catch (e: Exception) {
      env.problem("$owner: `$name` could not be read from the document (${e::class.simpleName}: ${e.message?.take(80)})")
      null
    }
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
  public fun Render(name: String, scope: Any?) {
    val children = if (slotted) {
      (node.children.firstOrNull { it is DocNode.Widget && it.type == "slot:$name" } as? DocNode.Widget)?.children.orEmpty()
    } else {
      node.children
    }
    val inner = scopes.with(scope)
    for (c in children) CanvasNode(c, env, items, inner)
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
