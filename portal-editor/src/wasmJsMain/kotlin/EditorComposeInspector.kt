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
import dev.keliver.portal.ComponentSpec
import dev.keliver.portal.ComposeWidgetCatalog
import dev.keliver.portal.document.ComposeNodes
import dev.keliver.portal.document.Contract
import dev.keliver.portal.document.DocNode
import dev.keliver.portal.document.DocOp
import dev.keliver.portal.document.Handle
import dev.keliver.portal.document.PropValue
import kotlinx.browser.document
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.w3c.dom.HTMLElement
import org.w3c.dom.HTMLOptionElement
import org.w3c.dom.HTMLSelectElement

/*
 * MS4-30 slice 3: the inspector and outline for a generated (Compose-shaped) document. Everything it shows comes from the
 * generated groups' editor metadata (MS4-53 slice 2's ComposeWidgetCatalog, read from the relay's /compose-catalog): a
 * widget's KDoc, each parameter's kind, default (as source text) and KDoc, its slots and events. Each value parameter gets
 * the control of its kind (EditorComposeValues.kt) and commits a document op; the relay writes the source. A parameter
 * the inspector cannot edit is shown as what it is, never as a control that does nothing (U71).
 */

// ── Which nodes, and how they read ──────────────────────────────────────────────────────────

internal const val LAZY_ITEM_TYPE = "lazy:item"

/** Whether [node] is inspected by the generated inspector: a Compose widget, a slot, a lazy-list block, or the made-up root. */
internal fun usesComposeInspector(node: DocNode?): Boolean =
  node is DocNode.Widget && (node.synthetic || isComposeType(node.type) || node.type.startsWith("slot:") || node.type.startsWith("lazy:"))

/** A generated widget's node type: `<guest fq>#<tag>`. */
internal fun isComposeType(type: String): Boolean = '#' in type && type.substringBefore('#').contains('.')

/** The outline's label for a node type: a generated widget by its simple name, a lazy block by its call, else the type. */
internal fun outlineLabel(type: String, synthetic: Boolean = false): String = when {
  synthetic -> "Screen body"
  isComposeType(type) -> type.substringBefore('#').substringAfterLast('.')
  type == LAZY_ITEM_TYPE -> "item"
  type == "lazy:items" -> "items"
  type == "lazy:itemsIndexed" -> "itemsIndexed"
  type == "lazy:page" -> "page"
  type.startsWith("slot:") -> type.removePrefix("slot:")
  else -> type
}

/** The outline's hint for a lazy block: its list and names (`b.messages { m -> }`), or null. */
internal fun lazyHint(props: Map<String, PropValue>, type: String): String? {
  if (type == "lazy:page") return (props["item"] as? PropValue.Lit)?.s?.let { "{ $it -> }" }
  if (type != "lazy:items" && type != "lazy:itemsIndexed") return null
  val list = (props["items"] as? PropValue.Lit)?.s ?: return null
  val names = listOfNotNull((props["index"] as? PropValue.Lit)?.s, (props["item"] as? PropValue.Lit)?.s).joinToString(", ")
  return if (names.isEmpty()) list else "$list { $names -> }"
}

/** The document node [handle] in [root], or null. */
internal fun findDocNode(root: DocNode?, handle: Long): DocNode? {
  if (root == null) return null
  if (root.handle.v == handle) return root
  if (root is DocNode.Widget) root.children.forEach { c -> findDocNode(c, handle)?.let { return it } }
  return null
}

/** Every widget of [root] by its handle (the outline labels each row from it). */
internal fun docWidgetsByHandle(root: DocNode?): Map<Long, DocNode.Widget> = buildMap {
  fun walk(n: DocNode) {
    if (n is DocNode.Widget) {
      put(n.handle.v, n)
      n.children.forEach(::walk)
    }
  }
  root?.let(::walk)
}

/** The parent of [handle] in [root], or null. */
internal fun docParentOf(root: DocNode?, handle: Long): DocNode.Widget? {
  if (root !is DocNode.Widget) return null
  if (root.children.any { it.handle.v == handle }) return root
  root.children.forEach { c -> docParentOf(c, handle)?.let { return it } }
  return null
}

/** Whether a node of [type] takes children in the editor: a single content slot, a lazy list's content, a slot, a lazy block. */
internal fun composeAcceptsChildren(type: String, catalog: ComposeWidgetCatalog?): Boolean = when {
  type.startsWith("slot:") || type.startsWith("lazy:") -> true
  isComposeType(type) -> catalog?.entry(type)?.let { e -> e.singleContentSlot != null || e.params.any { it.kind == "lazy-content" } } == true
  else -> false
}

/** Whether a screen whose root is of [type] is a generated one whose root takes the new nodes itself (a `Column`, not a `Scaffold`). */
internal fun generatedRootTakesChildren(type: String, catalog: ComposeWidgetCatalog?): Boolean =
  isComposeType(type) && composeAcceptsChildren(type, catalog)

/** Whether a node of [type] is a lazy list or grid (its content is `item { }` / `items(…) { }` blocks; a pager's is not). */
internal fun isLazyList(type: String): Boolean = isComposeType(type) && type.substringBefore('#').substringAfterLast('.') in LAZY_LISTS

private val LAZY_LISTS = setOf("LazyColumn", "LazyRow", "LazyVerticalGrid", "LazyHorizontalGrid")

// ── Ops ─────────────────────────────────────────────────────────────────────────────────────

/** The op setting wire key [key] of [handle] ([modifierElement] = a modifier element's argument) to [value]. */
internal fun composeSetOp(handle: Long, key: String, value: PropValue, modifierElement: String? = null): DocOp =
  if (modifierElement == null) DocOp.SetProp(Handle(handle), key, value) else DocOp.SetModifier(Handle(handle), "$modifierElement.$key", value)

internal fun composeRemoveOp(handle: Long, key: String, modifierElement: String? = null): DocOp =
  if (modifierElement == null) DocOp.RemoveProp(Handle(handle), key) else DocOp.RemoveModifier(Handle(handle), "$modifierElement.$key")

/** A node's modifier elements in chain order: (element key `<i>:<name>#<tag>`, its argument keys). */
internal fun modifierElements(node: DocNode.Widget): List<Pair<String, List<String>>> {
  val heads = node.modifiers.keys.map { it.substringBefore('.') }.distinct()
    .filter { h -> h.substringBefore(':').toIntOrNull() != null && '#' in h }
    .sortedBy { it.substringBefore(':').toInt() }
  return heads.map { h -> h to node.modifiers.keys.filter { it == h || it.startsWith("$h.") } }
}

/**
 * The ops removing modifier element [element] from [node]'s chain: its keys go, and every later element moves up one place
 * (its keys re-numbered), as write-back reads one removed element.
 */
internal fun removeModifierElementOps(node: DocNode.Widget, element: String): List<DocOp> {
  val h = node.handle
  val elements = modifierElements(node)
  val at = elements.indexOfFirst { it.first == element }.takeIf { it >= 0 } ?: return emptyList()
  val ops = mutableListOf<DocOp>()
  elements[at].second.forEach { ops += DocOp.RemoveModifier(h, it) }
  for ((head, keys) in elements.drop(at + 1)) {
    val index = head.substringBefore(':').toInt()
    keys.forEach { ops += DocOp.RemoveModifier(h, it) }
    keys.forEach { k -> ops += DocOp.SetModifier(h, "${index - 1}:" + k.substringAfter(':'), node.modifiers.getValue(k)) }
  }
  return ops
}

/** The op moving lazy block [block] one place up ([up]) or down among its list's blocks, or null at the end. */
internal fun moveBlockOp(list: DocNode.Widget, block: Handle, up: Boolean): DocOp? {
  val i = list.children.indexOfFirst { it.handle == block }.takeIf { it >= 0 } ?: return null
  val to = if (up) i - 1 else i + 1
  if (to !in list.children.indices) return null
  // After the sibling before its new place (null = first).
  val others = list.children.filterIndexed { k, _ -> k != i }
  val after = others.getOrNull(to - 1)?.handle
  return DocOp.MoveNode(block, list.handle, after)
}

/** The op adding an empty `item { }` block to [list] after [after] (null = last). */
internal fun addItemBlockOp(list: DocNode.Widget, after: Handle? = list.children.lastOrNull()?.handle): DocOp =
  DocOp.InsertNode(list.handle, after, DocNode.Widget(Handle(0), LAZY_ITEM_TYPE))

/**
 * U70: a move of [moved] that leaves its `item { }` block empty takes the block with it (one batch, one undo step): the
 * emptied block would otherwise stay in the file as `item { }`.
 */
internal fun withEmptiedItemBlock(root: DocNode?, moved: Long, newParent: Long, move: DocOp): List<DocOp> {
  val from = docParentOf(root, moved) ?: return listOf(move)
  val emptied = from.type == LAZY_ITEM_TYPE && from.children.size == 1 && from.handle.v != newParent && from.props.isEmpty()
  return if (emptied) listOf(move, DocOp.DeleteNode(from.handle)) else listOf(move)
}

// ── The panel ───────────────────────────────────────────────────────────────────────────────

/** What the generated inspector needs from the shell. */
internal class ComposeInspectorEnv(
  /** The generated groups' metadata (null: the relay has not served it, or is older than MS4-53). */
  val catalog: ComposeWidgetCatalog?,
  /** The document drawn (for parents). */
  val root: DocNode?,
  /** Sends a batch of ops (one undo step). */
  val send: (List<DocOp>) -> Unit,
) {
  /**
   * The screen's Bindings actions that take no value: what an event handler is wired to (`{ b.x() }`; `b::x` is read as the same
   * action and written as the lambda). Empty: no handler can be added from here.
   */
  var actions: List<String> = emptyList()

  /** Whether the app has the icons-core group (an icon placeholder in a new modifier element needs it). */
  var iconsAvailable: Boolean = true

  /** The screen's (or opened component's) declared fields: what `@` offers. Null: not known, so no bind control. */
  var contract: Contract? = null

  /** What `@` calls the owner of the fields ("the screen's Bindings", or the component). */
  var bindOwner: String = "the screen's Bindings"

  /**
   * Whether `@` may declare a NEW field ("New field…"): the screen's Bindings, never an opened component (its parameters are
   * its callers'). A field is declared only for the kinds the inspector binds (String, Int, Boolean, Float, Long, Double).
   */
  var canDeclare: Boolean = false
}

/**
 * The ops binding [param] to [field]: just the bind for a field the contract has; for a new one, the contract edit first (the
 * field joins the screen's contract, as the document must type it) and the bind after, as ONE batch (one undo step, which gives
 * the contract back too). The relay's contract write path then declares the member in the file's Bindings interface.
 */
internal fun bindOps(handle: Long, param: String, value: PropValue, field: String, contract: Contract, type: String, isNew: Boolean): List<DocOp> {
  val bind = composeSetOp(handle, param, value)
  return if (isNew && contract.fields[field] != type) {
    listOf(DocOp.ContractEdit(contract.copy(fields = contract.fields + (field to type))), bind)
  } else {
    listOf(bind)
  }
}

/** Renders [node]'s inspector into [panel]. */
internal fun renderComposeInspector(panel: HTMLElement, node: DocNode.Widget, env: ComposeInspectorEnv) {
  when {
    node.synthetic -> {
      panel.appendChild(Ui.el("div", "muted", "Screen body"))
      panel.appendChild(
        Ui.el(
          "div",
          "muted",
          "Its ${node.children.size} statements have no layout around them in the source: the editor groups them here. " +
            "It is not in the code, so it has no properties: select one of its statements.",
        ),
      )
    }
    node.type.startsWith("lazy:") -> lazyBlockPanel(panel, node, env)
    node.type.startsWith("slot:") -> slotPanel(panel, node, env)
    else -> widgetPanel(panel, node, env)
  }
}

/**
 * MS4-30: the Compose-typed parameters (`Color`, `Dp`, `TextUnit`, `Shape`) of the app component [spec], as rows on [node], one
 * of its instances: the controls of the same kinds on a generated widget, committing `SetProp` on the instance (write-back spells
 * the literal as the instance's argument). The component's own parameters are made into a one-entry catalog, so no second control
 * set exists.
 */
internal fun appComponentComposeRows(panel: HTMLElement, node: DocNode.Widget, spec: ComponentSpec, env: ComposeInspectorEnv) {
  val rows = spec.paramTypes.mapNotNull { (name, typeText) ->
    appComposeKind(typeText)?.let { (kind, type) -> Triple(name, kind, type) to typeText.trim().endsWith("?") }
  }
  if (rows.isEmpty()) return
  val params = rows.map { (r, nullable) ->
    buildJsonObject {
      put("name", r.first)
      put("kind", r.second)
      put("type", r.third)
      put("nullable", nullable)
      if (r.first in spec.defaults) put("default", "the component's default")
    }
  }
  val entry = ComposeWidgetCatalog.parse(
    buildJsonObject {
      put("group", "app")
      put(
        "widgets",
        buildJsonArray {
          add(
            buildJsonObject {
              put("name", spec.name)
              put("guest", spec.name)
              put("tag", 0)
              put("params", JsonArray(params))
            },
          )
        },
      )
    }.toString(),
  ).entry("${spec.name}#0") ?: return
  section(panel, "Compose arguments")
  for (p in entry.params) panel.appendChild(valueRow(node.handle.v, p, node.props[p.name], null, env))
}

/** A component parameter's declared type as the editor's value kind and guest type, or null when it is not one the controls edit. */
private fun appComposeKind(typeText: String): Pair<String, String>? = when (typeText.removeSuffix("?").trim()) {
  "Color" -> "color" to "dev.keliver.compose.ui.graphics.Color"
  "Dp" -> "dp" to "dev.keliver.compose.ui.unit.Dp"
  "TextUnit" -> "textUnit" to "dev.keliver.compose.ui.unit.TextUnit"
  "Shape" -> "shape" to "dev.keliver.compose.ui.graphics.Shape"
  else -> null
}

private fun section(panel: HTMLElement, title: String) {
  panel.appendChild(Ui.el("div", "section", title))
}

private fun note(panel: HTMLElement, text: String) {
  panel.appendChild(Ui.el("div", "muted", text))
}

private fun lazyBlockPanel(panel: HTMLElement, node: DocNode.Widget, env: ComposeInspectorEnv) {
  val list = docParentOf(env.root, node.handle.v)
  val call = outlineLabel(node.type)
  panel.appendChild(Ui.el("div", "muted", "$call { } block of ${list?.type?.let(::outlineLabel) ?: "a lazy layout"}"))
  // A pager's one `page` block is not moved, added or removed here (write-back refuses it).
  val movable = list?.takeIf { node.type != "lazy:page" && isLazyList(it.type) }
  // Its list, key, content type and names are the author's code: shown, changed in the source (write-back refuses it).
  val code = listOf("items" to "list", "key" to "key", "contentType" to "content type", "index" to "index", "item" to "item")
  for ((key, label) in code) {
    val v = node.props[key] ?: continue
    panel.appendChild(PropRow(label).control(Ui.el("code", "", codeText(v))).root.also { it.setAttribute("title", "Code: change it in the source") })
  }
  if (movable != null) {
    val row = Ui.el("div", "row")
    row.appendChild(blockButton("↑", "Move this block up", moveBlockOp(movable, node.handle, up = true), env))
    row.appendChild(blockButton("↓", "Move this block down", moveBlockOp(movable, node.handle, up = false), env))
    row.appendChild(
      Ui.button("+ item block after", "btn") { env.send(listOf(addItemBlockOp(movable, node.handle))) }
        .also { it.setAttribute("title", "Add an empty item { } block after this one") },
    )
    panel.appendChild(row)
  }
  if (node.children.isEmpty()) note(panel, "Empty: drag widgets into it in the outline.")
}

private fun blockButton(label: String, title: String, op: DocOp?, env: ComposeInspectorEnv): HTMLElement {
  val b = Ui.button(label, "btn icon") { op?.let { env.send(listOf(it)) } }
  b.setAttribute("title", title)
  b.setAttribute("aria-label", title)
  if (op == null) b.setAttribute("disabled", "disabled")
  return b
}

private fun slotPanel(panel: HTMLElement, node: DocNode.Widget, env: ComposeInspectorEnv) {
  val owner = docParentOf(env.root, node.handle.v)
  val name = node.type.removePrefix("slot:")
  val param = owner?.let { env.catalog?.entry(it.type) }?.params?.firstOrNull { it.name == name }
  panel.appendChild(Ui.el("div", "muted", "slot `$name` of ${owner?.type?.let(::outlineLabel) ?: "its widget"}"))
  param?.doc?.let { note(panel, it) }
  param?.scope?.let { note(panel, "Its content is in ${it.substringAfterLast('.')}.") }
}

private fun widgetPanel(panel: HTMLElement, node: DocNode.Widget, env: ComposeInspectorEnv) {
  val entry = env.catalog?.entry(node.type)
  val title = Ui.el("div", "", outlineLabel(node.type))
  title.setAttribute("style", "font-weight:600;")
  panel.appendChild(title)
  if (entry == null) {
    note(panel, "${node.type} #${node.handle.v}")
    note(
      panel,
      if (env.catalog == null) {
        "The relay has not served the generated catalog (/compose-catalog), so its properties are not known here: edit it in code."
      } else {
        "Not a widget of this app's generated groups (keliver.portal.json composeGroups): edit it in code."
      },
    )
    return
  }
  note(panel, "${entry.group} · #${entry.tag}" + (entry.receiverScope?.let { " · in ${it.substringAfterLast('.')}" } ?: ""))
  entry.doc?.let { note(panel, it) }
  if (entry.optIn.isNotEmpty()) note(panel, "Opt-in: " + entry.optIn.joinToString { it.substringAfterLast('.') })

  val values = entry.params.filter { composeControlOf(it) != null }
  if (values.isEmpty()) note(panel, "No value properties")
  values.forEach { p -> panel.appendChild(valueRow(node.handle.v, p, node.props[p.name], null, env)) }

  modifierSection(panel, node, env)

  val slots = entry.params.filter { it.kind == "slot" || it.kind == "lazy-content" }
  if (slots.isNotEmpty()) {
    section(panel, "Slots")
    slots.forEach { s ->
      val passed = node.children.any { it is DocNode.Widget && it.type == "slot:${s.name}" } || (entry.singleContentSlot == s && node.children.isNotEmpty())
      val text = s.name + (s.scope?.let { " (${it.substringAfterLast('.')})" } ?: "") + if (s.optional) (if (passed) "" else " · not passed") else ""
      panel.appendChild(Ui.el("div", "muted", text).also { el -> s.doc?.let { el.setAttribute("title", it) } })
    }
  }
  if (isLazyList(node.type)) {
    panel.appendChild(
      Ui.button("+ item block", "btn") { env.send(listOf(addItemBlockOp(node))) }
        .also { it.setAttribute("title", "Add an empty item { } block at the end of the list") },
    )
  }

  val events = entry.params.filter { it.kind == "event" }
  if (events.isNotEmpty()) {
    section(panel, "Events")
    events.forEach { e ->
      val v = node.props[e.name]
      panel.appendChild(
        PropRow(e.name).control(eventControl(node, e, v, env)).root
          .also { el -> el.setAttribute("title", (e.doc?.let { "$it\n" } ?: "") + "Wired to one of the screen's Bindings actions: { b.x() }") },
      )
    }
  }
  val other = entry.params.filter { it.kind == "unsupported" }
  if (other.isNotEmpty()) {
    note(panel, "Not editable here (no generated value): " + other.joinToString { it.name })
  }
}

/**
 * An event's control: a choice among the screen's argument-free Bindings actions (`{ b.x() }`), and, for an event the call may leave
 * out, "not wired". A handler that is not one of them (code, an action with a value) is shown as code and edited in the source; an
 * empty `{ }` is never written (owner question (a) is open).
 */
private fun eventControl(node: DocNode.Widget, e: ComposeWidgetCatalog.Param, v: PropValue?, env: ComposeInspectorEnv): HTMLElement {
  val plain = v == null || (v is PropValue.Action && v.arg == null)
  if (!plain) return Ui.el("span", "muted", codeText(v!!))
  if (env.actions.isEmpty() && v == null) return Ui.el("span", "muted", "not wired · this screen's Bindings has no action: add one in code")
  val optional = e.default != null
  val sel = Ui.select()
  fun option(value: String, label: String) {
    val o = document.createElement("option") as HTMLOptionElement
    o.value = value
    o.textContent = label
    sel.appendChild(o)
  }
  val current = (v as? PropValue.Action)?.name
  if (current == null) option("", "not wired")
  if (current != null && current !in env.actions) option(current, "$current (not in Bindings)")
  env.actions.forEach { option(it, it) }
  if (current != null && optional) option("", "not wired")
  sel.value = current ?: ""
  sel.addEventListener("change", { _ ->
    val chosen = sel.value
    when {
      chosen.isEmpty() -> if (v != null && optional) env.send(listOf(composeRemoveOp(node.handle.v, e.name)))
      chosen != current -> env.send(listOf(ComposeNodes.wireEvent(node, e.name, chosen)))
    }
  })
  return sel
}

/** The "add a modifier" choice: the generated modifiers this node's scope allows; one pick appends `.name(…)` to its chain. */
private fun addModifierControl(panel: HTMLElement, node: DocNode.Widget, env: ComposeInspectorEnv) {
  val catalog = env.catalog ?: return
  val offered = modifiersOffered(catalog, env.root, node)
  if (offered.isEmpty()) return
  val sel = Ui.select()
  val first = document.createElement("option") as HTMLOptionElement
  first.value = ""
  first.textContent = "+ add a modifier…"
  sel.appendChild(first)
  offered.forEach { m ->
    val o = document.createElement("option") as HTMLOptionElement
    o.value = m.key
    o.textContent = modifierLabel(m)
    m.doc?.let { o.setAttribute("title", it) }
    sel.appendChild(o)
  }
  sel.addEventListener("change", { _ ->
    val entry = offered.firstOrNull { it.key == sel.value }
    sel.value = ""
    if (entry != null) {
      addModifierWithPicker(node, entry, env.actions, env.iconsAvailable, env.send)
    }
  })
  panel.appendChild(sel)
}

private fun modifierSection(panel: HTMLElement, node: DocNode.Widget, env: ComposeInspectorEnv) {
  val elements = modifierElements(node)
  if (elements.isEmpty() && env.catalog == null) return
  section(panel, "Modifier")
  if (elements.isEmpty()) addModifierControl(panel, node, env)
  for ((head, _) in elements) {
    val entry = env.catalog?.modifierEntry(head)
    val name = head.substringAfter(':').substringBefore('#')
    val row = Ui.el("div", "row")
    row.appendChild(Ui.el("span", "", ".$name").also { el -> entry?.doc?.let { el.setAttribute("title", it) } })
    entry?.scope?.let { row.appendChild(Ui.el("span", "muted", it.substringAfterLast('.'))) }
    row.appendChild(
      Ui.button("✕", "btn icon mini") { env.send(removeModifierElementOps(node, head)) }
        .also { it.setAttribute("title", "Remove .$name from the chain") },
    )
    panel.appendChild(row)
    entry?.params?.filter { composeControlOf(it) != null }?.forEach { p ->
      panel.appendChild(valueRow(node.handle.v, p, node.modifiers["$head.${p.name}"], head, env))
    }
  }
  if (elements.isNotEmpty()) addModifierControl(panel, node, env)
}

/** One value parameter's row: its control, its KDoc and default, and ↺ back to the default when it is set and may be left out. */
private fun valueRow(handle: Long, p: ComposeWidgetCatalog.Param, value: PropValue?, element: String?, env: ComposeInspectorEnv): HTMLElement {
  val control = composeControlOf(p)!!
  fun commit(v: PropValue) = env.send(listOf(composeSetOp(handle, p.name, v, element)))
  fun commitWire(json: String) = commit(PropValue.Lit("c", s = json))
  val row = PropRow(p.name)
  val picker = Ui.el("div", "token-picker")
  val bindType = if (element == null) bindTypeOf(p) else null
  val contract = env.contract
  val ctl: HTMLElement = when (value) {
    null, is PropValue.Lit -> controlFor(control, p, value, ::commit, ::commitWire)
    is PropValue.Bind -> Ui.el("span", "pill bound", "@ ${value.field}").also {
      it.setAttribute("title", "bound to ${value.field}" + (contract?.fields?.get(value.field)?.let { t -> ": $t" } ?: ""))
    }
    else -> Ui.el("code", "", codeText(value)) // a template, conditional: shown
  }
  row.control(ctl)
  if (bindType != null && contract != null) {
    fun bindButton(glyph: String, title: String, current: String?, bind: (String) -> PropValue) = Ui.button(glyph, "btn icon mini") {
      if (picker.firstChild != null) {
        Ui.clear(picker)
      } else {
        // Choosing a field binds the argument and declares nothing; "New field…" (the screen's, not a component's) declares it on confirm.
        renderBindPicker(picker, contract, bindType, suggest = p.name, current = current, owner = env.bindOwner, canDeclare = env.canDeclare) { field, isNew ->
          env.send(bindOps(handle, p.name, bind(field), field, contract, bindType, isNew))
        }
      }
    }.also {
      it.setAttribute("title", title)
      it.setAttribute("aria-label", title)
    }
    when {
      value is PropValue.Bind -> {
        row.action(bindButton("⇄", "bind to another field", value.field) { PropValue.Bind(it) })
        // A required argument is not left out: the document accepts the op, the relay refuses it (write-back names why).
        val required = isRequiredArgument(p)
        row.action(
          Ui.button("unbind", "btn icon mini") { env.send(listOf(composeRemoveOp(handle, p.name))) }.also {
            it.setAttribute(
              "title",
              if (required) "Unbind: ${p.name} is required, so the relay refuses to leave it out; give it a literal instead" else "Unbind (back to the default: the argument is removed)",
            )
          },
        )
      }
      value == null || value is PropValue.Lit -> {
        row.action(bindButton("@", "bind to a field of the screen's contract", null) { PropValue.Bind(it) })
        if (bindType == "String") {
          val soFar = (value as? PropValue.Lit)?.s ?: ""
          row.action(bindButton("{}", "template: this text, then a field of the contract", null) { startTemplate(soFar, it) })
        }
      }
    }
  }
  val leavable = p.default != null || p.nullable
  if (value != null && value !is PropValue.Bind && leavable) {
    row.action(
      Ui.button("↺", "btn icon mini") { env.send(listOf(composeRemoveOp(handle, p.name, element))) }
        .also { it.setAttribute("title", "Back to the default (${p.default ?: "null"}): the argument is removed") },
    )
  }
  row.root.appendChild(picker)
  val tip = listOfNotNull(p.doc, p.default?.let { "Default: $it" }, p.type?.let { "Type: ${it.substringAfterLast('.')}" }).joinToString("\n")
  row.root.setAttribute("title", tip)
  if (value == null) {
    row.root.classList.add("unset")
    row.root.appendChild(Ui.el("div", "muted", "default: ${p.default ?: if (p.nullable) "null" else "required"}"))
  }
  return row.root
}

/** The control of [control] for a literal [value] (null = not passed). */
private fun controlFor(
  control: ComposeControl,
  p: ComposeWidgetCatalog.Param,
  value: PropValue.Lit?,
  commit: (PropValue) -> Unit,
  commitWire: (String) -> Unit,
): HTMLElement {
  val wire = wireOf(value)
  // D6: loud, not silent: a set value this control can't show (Color.Unspecified, a text unit "u", an icon given in code) is
  // shown as the code it is, never as an empty control.
  if (value != null && wire != null && undecodable(control, wire)) {
    return Ui.el("code", "", "Other (in code): ${codeText(value)}").also {
      it.setAttribute("title", "This value is set in code; this control can't show it. Edit it in the source.")
    }
  }
  return when (control) {
    ComposeControl.Text -> textField(value?.s ?: "") { commit(PropValue.Lit("s", s = it)) }
    ComposeControl.Int -> numberField(value?.i, NumberRule(whole = true)) { commit(PropValue.Lit("i", i = it.toInt())) }
    ComposeControl.Float -> numberField(value?.d, NumberRule(whole = false)) { commit(PropValue.Lit("d", d = it.toDouble())) }
    ComposeControl.Bool -> {
      val box = Ui.input("")
      box.type = "checkbox"
      box.checked = value?.b == true
      if (value == null) box.indeterminate = true
      box.addEventListener("change", { _ -> commit(PropValue.Lit("b", b = box.checked)) })
      box
    }
    ComposeControl.Color -> colorEditor(wire, commitWire)
    ComposeControl.Dp -> numberField(dpOf(wire), NumberRule(whole = false)) { commitWire(dpJson(it.toDouble())) }
    ComposeControl.TextUnit -> textUnitEditor(wire, commitWire)
    ComposeControl.Shape -> shapeEditor(wire, commitWire)
    ComposeControl.Alignment -> wireSelect(ALIGNMENT_CHOICES, wire, commitWire)
    ComposeControl.HorizontalAlignment -> wireSelect(HORIZONTAL_ALIGNMENT_CHOICES, wire, commitWire)
    ComposeControl.VerticalAlignment -> wireSelect(VERTICAL_ALIGNMENT_CHOICES, wire, commitWire)
    ComposeControl.HorizontalArrangement -> arrangementEditor(wire, horizontal = true, commitWire)
    ComposeControl.VerticalArrangement -> arrangementEditor(wire, horizontal = false, commitWire)
    ComposeControl.Icon -> iconEditor(wire, commitWire)
    ComposeControl.Padding -> paddingEditor(wire, commitWire)
    ComposeControl.FloatRange -> rangeEditor(wire, commitWire)
    ComposeControl.Enum -> wireSelect(enumChoices(p.kind), wire, commitWire)
    ComposeControl.Code -> Ui.el("code", "", if (value == null) "" else codeText(value)).also {
      it.setAttribute("title", "A ${p.type?.substringAfterLast('.') ?: p.kind} value is edited in code")
    }
  }
}

/** True when the set [wire] value is one [control] has no way to show (the dropdowns show their own "Other (in code)"). */
internal fun undecodable(control: ComposeControl, wire: String): Boolean = when (control) {
  ComposeControl.Color -> argbOf(wire) == null && colorRefOf(wire) == null
  ComposeControl.Dp -> dpOf(wire) == null
  ComposeControl.TextUnit -> textUnitOf(wire) == null
  ComposeControl.Icon -> iconOf(wire) == null
  ComposeControl.Padding -> paddingOf(wire) == null
  ComposeControl.FloatRange -> floatRangeOf(wire) == null
  else -> false
}

/**
 * A dropdown of [choices] (by wire JSON) that commits the one picked. A value that is none of them (written in code) stays
 * shown as "Other" and selected; not passed shows "default".
 */
internal fun wireSelect(choices: List<WireChoice>, current: String?, onPick: (String) -> Unit): HTMLSelectElement {
  val sel = Ui.select()
  fun option(value: String, label: String) {
    val o = document.createElement("option") as HTMLOptionElement
    o.value = value
    o.textContent = label
    sel.appendChild(o)
  }
  val match = choiceOf(choices, current)
  if (current == null) option("", "default")
  if (current != null && match == null) option(current, "Other (in code)")
  choices.forEach { option(it.json, it.label) }
  sel.value = match?.json ?: current ?: ""
  sel.addEventListener("change", { _ -> sel.value.takeIf { it.isNotEmpty() && it != current }?.let(onPick) })
  return sel
}

private fun colorEditor(wire: String?, commitWire: (String) -> Unit): HTMLElement {
  val box = Ui.el("div", "ctl-wrap")
  val ref = colorRefOf(wire)
  // The theme's colours: the reference is written (`MaterialTheme.colorScheme.x`), never its value.
  val theme = wireSelect(THEME_COLOR_CHOICES, if (ref != null) wire else null, commitWire)
  // Not a reference: the dropdown's first entry (wireSelect's "default") reads as the theme's list.
  if (ref == null) (theme.firstChild as? HTMLOptionElement)?.textContent = "theme colour…"
  box.appendChild(colorControl(argbOf(wire)) { commitWire(argbColorJson(it)) })
  box.appendChild(theme)
  return box
}

private fun textUnitEditor(wire: String?, commitWire: (String) -> Unit): HTMLElement {
  val box = Ui.el("div", "row")
  val current = textUnitOf(wire)
  val unit = Ui.select()
  listOf("sp", "em").forEach { u ->
    val o = document.createElement("option") as HTMLOptionElement
    o.value = u
    o.textContent = u
    unit.appendChild(o)
  }
  unit.value = if (current?.second == true) "em" else "sp"
  val field = numberField(current?.first, NumberRule(whole = false, min = 0.0, minWhy = "A text size can't be negative")) {
    commitWire(textUnitJson(it.toDouble(), unit.value == "em"))
  }
  unit.addEventListener("change", { _ -> current?.let { commitWire(textUnitJson(it.first, unit.value == "em")) } })
  box.appendChild(field)
  box.appendChild(unit)
  return box
}

// The controls' own choices, as JSON strings no wire value is (wireSelect matches its choices by parsed JSON).
private const val ROUNDED = "\"#rounded\""
private const val CUT = "\"#cut\""
private const val SPACED_BY = "\"#spacedBy\""

private fun shapeEditor(wire: String?, commitWire: (String) -> Unit): HTMLElement {
  val box = Ui.el("div", "row")
  val corners = cornerShapeOf(wire)
  val kinds = SHAPE_CHOICES + WireChoice("Rounded corners", ROUNDED) + WireChoice("Cut corners", CUT)
  val shown = if (corners == null) {
    wire
  } else if (corners.second) {
    CUT
  } else {
    ROUNDED
  }
  var size = corners?.first ?: 8.0
  val sel = wireSelect(kinds, shown) { picked ->
    when (picked) {
      ROUNDED -> commitWire(cornerShapeJson(size, cut = false))
      CUT -> commitWire(cornerShapeJson(size, cut = true))
      else -> commitWire(picked)
    }
  }
  box.appendChild(sel)
  if (corners != null) {
    box.appendChild(
      numberField(corners.first, NumberRule(whole = false, min = 0.0, minWhy = "A corner can't be negative")) {
        size = it.toDouble()
        commitWire(cornerShapeJson(size, corners.second))
      },
    )
  }
  return box
}

private fun arrangementEditor(wire: String?, horizontal: Boolean, commitWire: (String) -> Unit): HTMLElement {
  val box = Ui.el("div", "row")
  val spacing = spacedByOf(wire)
  val choices = arrangementChoices(horizontal) + WireChoice("spacedBy", SPACED_BY)
  box.appendChild(wireSelect(choices, if (spacing != null) SPACED_BY else wire) { picked -> commitWire(if (picked == SPACED_BY) spacedByJson(8.0, horizontal) else picked) })
  if (spacing != null) {
    box.appendChild(numberField(spacing, NumberRule(whole = false, min = 0.0, minWhy = "A spacing can't be negative")) { commitWire(spacedByJson(it.toDouble(), horizontal)) })
  }
  return box
}

private fun iconEditor(wire: String?, commitWire: (String) -> Unit): HTMLElement {
  val wrap = Ui.el("div", "ctl-wrap")
  val input = Ui.input()
  input.setAttribute("type", "text")
  input.setAttribute("spellcheck", "false")
  input.setAttribute("title", "Icons.<Theme>.<Name>: ${ICON_THEMES.joinToString("/")}, e.g. Filled.Search")
  val current = iconOf(wire)
  input.value = current ?: ""
  input.placeholder = "Filled.Search"
  val err = Ui.el("div", "field-err")
  fun commit() {
    if (input.value.trim() == (current ?: "")) return
    val j = iconJson(input.value)
    if (j == null) {
      markInvalid(input, "An icon is Theme.Name (Filled, Outlined, Rounded, Sharp, TwoTone)", err)
    } else {
      markInvalid(input, null, err)
      commitWire(j)
    }
  }
  input.addEventListener("change", { _ -> commit() })
  commitKeys(input) { input.value = current ?: "" }
  wrap.appendChild(input)
  wrap.appendChild(err)
  return wrap
}

private fun paddingEditor(wire: String?, commitWire: (String) -> Unit): HTMLElement {
  // (A padding value the four boxes can't show never reaches here: controlFor shows it as "Other (in code)".)
  val sides = paddingOf(wire)?.toMutableList()
  val values = sides ?: mutableListOf(0.0, 0.0, 0.0, 0.0)
  val box = Ui.el("div", "row")
  listOf("start", "top", "end", "bottom").forEachIndexed { i, side ->
    val cell = Ui.el("label", "muted", side)
    cell.appendChild(
      numberField(sides?.get(i), NumberRule(whole = false, min = 0.0, minWhy = "A padding can't be negative")) {
        values[i] = it.toDouble()
        commitWire(paddingJson(values[0], values[1], values[2], values[3]))
      },
    )
    box.appendChild(cell)
  }
  return box
}

private fun rangeEditor(wire: String?, commitWire: (String) -> Unit): HTMLElement {
  val range = floatRangeOf(wire)
  var from = range?.first ?: 0.0
  var to = range?.second ?: 1.0
  val box = Ui.el("div", "row")
  val err = Ui.el("div", "field-err")
  fun commit() {
    if (from > to) {
      err.textContent = "The range starts after it ends"
      return
    }
    err.textContent = ""
    commitWire(floatRangeJson(from, to))
  }
  box.appendChild(
    numberField(range?.first, NumberRule(whole = false)) {
      from = it.toDouble()
      commit()
    },
  )
  box.appendChild(Ui.el("span", "muted", ".."))
  box.appendChild(
    numberField(range?.second, NumberRule(whole = false)) {
      to = it.toDouble()
      commit()
    },
  )
  box.appendChild(err)
  return box
}
