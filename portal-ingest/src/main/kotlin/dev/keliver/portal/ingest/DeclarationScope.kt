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
package dev.keliver.portal.ingest

import dev.keliver.portal.document.DocNode
import dev.keliver.portal.document.PropValue
import dev.keliver.portal.document.UiDocument
import dev.keliver.portal.document.condition
import dev.keliver.portal.document.operands
import org.jetbrains.kotlin.psi.KtDestructuringDeclaration
import org.jetbrains.kotlin.psi.KtNamedDeclaration

/**
 * K3 fourth review, S5: a move that would write code which reads back as the
 * document but no longer compiles because of a local declaration — a code
 * node `val label = "hi"` moved after a statement that uses `label`, or into
 * another block (where what follows it can no longer see it).
 *
 *  - A code node that DECLARES something (`val`, `var`, `fun`, `class`,
 *    `object`, …) never moves to another block.
 *  - Nothing that mentions a declared name (a code node, or a widget holding
 *    one, or a token reference — matched as a whole word in its text) moves
 *    from where the declaration can see it (after it, in its block or
 *    deeper) to where it cannot.
 *
 *  - Nothing that uses a `forEach`'s item leaves that forEach.
 *
 * A node that is gone (deleted) is not a use that moved. Text matching is
 * deliberately simple (a whole word, or the name in backticks): a shadowing
 * local or a name in a string also counts as a use (the move is refused; it can be made in code).
 * What it does not see — a use through a binding or a reference the editor
 * models without text — cannot mention a local declaration anyway.
 */
object DeclarationScope {
  /** Null = the change from [before] to [after] keeps every local declaration's uses in its scope; else why not. */
  fun problem(before: UiDocument, after: UiDocument): String? {
    val was = Places(before.root)
    val now = Places(after.root)
    for ((h, node) in now.nodes) {
      if (node !is DocNode.RawCode) continue
      val names = declaredNames(node.text).ifEmpty { continue }
      if (h !in was.nodes) continue // new code: not a move
      val code = "`${short(node.text)}`"
      if (was.parent[h] != now.parent[h]) {
        return "the code $code declares ${names.joinToString { "`$it`" }}; putting it in another block can leave code that " +
          "uses it unable to see it (make this change in code)"
      }
      val seenBefore = was.visibleAfter(h)
      val seenNow = now.visibleAfter(h)
      for (name in names) {
        val word = wordOf(name)
        // A user that is gone (deleted, S-a) has not moved anywhere.
        val lost = seenBefore.firstOrNull { u -> u !in seenNow && u != h && u in now.nodes && mentions(was.nodes.getValue(u), word) }
          ?: continue
        val user = was.nodes.getValue(lost)
        return "${label(user)} uses `$name`, which the code $code declares; this change would leave it where " +
          "`$name` is not declared yet (make this change in code)"
      }
    }
    return itemProblem(was, now) ?: slotParamProblem(was, now)
  }

  /**
   * MS4-29: a slot lambda's parameter (`Scaffold { innerPadding -> }`, the owner's `portal.slotParam:<slot>` prop) is declared by that
   * slot's content. A node that reads it (a bound argument, or code naming it) must stay under the declaration it read: moving it out
   * of the slot would not compile, and moving it under another declaration of the same name (a nested slot, an items block) would
   * compile and read something else. Nodes that only move within the slot, and nodes that never read the name, move freely.
   */
  private fun slotParamProblem(was: Places, now: Places): String? {
    val names = was.nodes.values.flatMap { slotParamNames(it) }.toSet().ifEmpty { return gainedSlotParamUse(was, now) }
    for ((h, node) in was.nodes) {
      val after = now.nodes[h] ?: continue // deleted: not a move
      for (name in names) {
        val word = wordOf(name)
        if (!usesItem(node, name, word, deep = false) && !usesItem(after, name, word, deep = false)) continue
        val from = nearestDeclarer(was, h, name) ?: continue
        val to = nearestDeclarer(now, h, name)
        if (to == from) continue
        val owner = was.nodes[from.first] as? DocNode.Widget
        val where = "the content of ${owner?.type?.substringAfterLast('.')?.substringBefore('#') ?: "its owner"}"
        return if (to == null) {
          "${label(after)} uses the slot parameter `$name` of $where; it cannot leave that content (make this change in code)"
        } else {
          "${label(after)} uses the slot parameter `$name` of $where; there it would read another declaration of `$name` instead (make this change in code)"
        }
      }
    }
    return gainedSlotParamUse(was, now)
  }

  /**
   * A GAINED use of a slot parameter: a node that reads the name where no declaration of it is in scope now, and did not read it so
   * before. An `InsertNode` of a copied reader outside its slot, or a `SetProp` / `SetModifier` that binds the name outside it, would
   * otherwise be written as a name nothing declares (it fails to compile, or reads a field of that name). Nodes that read it outside
   * before this change stay as they were.
   */
  private fun gainedSlotParamUse(was: Places, now: Places): String? {
    val names = (was.nodes.values + now.nodes.values).flatMap { slotParamNames(it) }.toSet().ifEmpty { return null }
    for ((h, node) in now.nodes) {
      for (name in names) {
        val word = wordOf(name)
        if (!usesItem(node, name, word, deep = false) || nearestDeclarer(now, h, name) != null) continue
        val before = was.nodes[h]
        if (before != null && usesItem(before, name, word, deep = false) && nearestDeclarer(was, h, name) == null) continue
        return "${label(node)} uses `$name`, the slot parameter of another content, outside it; there it would not compile " +
          "or would read another value (make this change in code)"
      }
    }
    return null
  }

  private fun slotParamNames(n: DocNode): List<String> =
    (n as? DocNode.Widget)?.props.orEmpty().filterKeys { it.startsWith(dev.keliver.portal.SLOT_PARAM_PROP_PREFIX) }.values.mapNotNull { (it as? PropValue.Lit)?.s }

  /** The declaration [name] resolves to at node [h]: (the owner's handle, the slot or block it declares it in), or null. */
  private fun nearestDeclarer(p: Places, h: Long, name: String): Pair<Long, String>? {
    var child = p.nodes[h]
    var up = p.parent[h]
    while (up != null) {
      val a = p.nodes[up] as? DocNode.Widget ?: return null
      val slotPrefix = dev.keliver.portal.SLOT_PARAM_PROP_PREFIX
      val viaSlot = (child as? DocNode.Widget)?.type?.takeIf { it.startsWith("slot:") }?.removePrefix("slot:")
      for ((key, v) in a.props) {
        if (!key.startsWith(slotPrefix) || (v as? PropValue.Lit)?.s != name) continue
        val slot = key.removePrefix(slotPrefix)
        if (viaSlot == null || viaSlot == slot) return up to slot
      }
      // An items block (or a forEach) that declares the same name shadows it.
      if (a.type.startsWith("lazy:") || a.type == "Repeat") {
        if ((a.props["item"] as? PropValue.Lit)?.s == name || (a.props["index"] as? PropValue.Lit)?.s == name) return up to a.type
      }
      child = a
      up = p.parent[up]
    }
    return null
  }

  /**
   * A `forEach`'s item (`note` in `b.notes.forEach { note -> … }`) is declared
   * by the forEach: nothing inside it that uses the item — a bound value
   * (`note.title`), an action argument, an item condition, or code naming it —
   * moves out of it (it would read back as code, and not compile).
   */
  private fun itemProblem(was: Places, now: Places): String? {
    for ((h, each) in was.nodes) {
      if (each !is DocNode.Widget) continue
      // MS4-29c: an `items(list) { m -> }` / `itemsIndexed(list) { i, m -> }` block declares its item (and index) the same way.
      val lazy = each.type == "lazy:items" || each.type == "lazy:itemsIndexed" || each.type == "lazy:page"
      if (each.type != "Repeat" && !lazy) continue
      val declared = listOfNotNull((each.props["item"] as? PropValue.Lit)?.s) +
        (if (lazy) listOfNotNull((each.props["index"] as? PropValue.Lit)?.s) else emptyList())
      if (h !in now.nodes) continue // the block itself is deleted (or replaced): not a move out of it
      val inside = now.subtree(h)
      for (item in declared.filter { it != "_" }) {
        val word = wordOf(item)
        for (n in each.children.flatMap { all(it) }) {
          if (n.handle.v !in now.nodes || n.handle.v in inside) continue
          if (!usesItem(n, item, word)) continue
          return if (lazy) {
            "${label(n)} uses the item `$item` of an items block; it cannot leave that block (make this change in code)"
          } else {
            "${label(n)} uses the forEach item `$item`; it cannot leave that forEach (make this change in code)"
          }
        }
      }
    }
    return null
  }

  private fun all(n: DocNode): List<DocNode> = listOf(n) + ((n as? DocNode.Widget)?.children?.flatMap { all(it) } ?: emptyList())

  /** Whether [n] or anything in it reads the item [item]. */
  private fun usesItem(n: DocNode, item: String, word: Regex, deep: Boolean = true): Boolean {
    fun field(f: String?) = f != null && (f == item || f.startsWith("$item."))
    fun value(v: PropValue?): Boolean = when (v) {
      is PropValue.Bind -> field(v.field)
      is PropValue.Action -> v.arg?.let { field(it) } == true
      is PropValue.Conditional -> v.docFields().any(::field) || value(v.whenTrue) || value(v.whenFalse)
      is PropValue.Template -> v.parts.any(::value) // K4: an item reference in a template / a list
      is PropValue.ListOf -> v.items.any(::value)
      is PropValue.Arith, is PropValue.IntDp -> dev.keliver.portal.document.arithOperandsOf(v).any(::value) // K7: an item operand
      else -> false
    }
    return when (n) {
      is DocNode.RawCode -> word.containsMatchIn(n.text)
      is DocNode.Widget ->
        (n.type == "Condition" && (n.condition()?.terms?.any { field(it.field) } ?: field((n.props["field"] as? PropValue.Lit)?.s))) ||
          (n.type == "Repeat" && field((n.props["items"] as? PropValue.Lit)?.s)) ||
          (n.props.values + n.modifiers.values).any(::value) ||
          (deep && n.children.any { usesItem(it, item, word) })
    }
  }

  /**
   * [name] used in code: as a whole word, or quoted in backticks (S-d: a
   * name such as `` `my x` `` only ever appears quoted).
   */
  private fun wordOf(name: String): Regex {
    val quoted = "`${Regex.escape(name)}`"
    val plain = name.isNotEmpty() && name.all { it == '_' || it.isLetterOrDigit() }
    return Regex(if (plain) "$quoted|(?<![\\w`])${Regex.escape(name)}(?![\\w`])" else quoted)
  }

  private fun short(text: String): String = text.trim().replace(Regex("\\s+"), " ").let { if (it.length > 50) it.take(47) + "…" else it }

  private fun label(n: DocNode): String = when (n) {
    is DocNode.RawCode -> "the code `${short(n.text)}`"
    is DocNode.Widget -> n.type
  }

  /** The names [text] declares as one statement (none = not a declaration). */
  internal fun declaredNames(text: String): List<String> {
    val stmt = runCatching { PsiEnv.factory.createBlock(text).statements.singleOrNull() }.getOrNull() ?: return emptyList()
    return when (stmt) {
      is KtDestructuringDeclaration -> stmt.entries.mapNotNull { it.name }.filter { it != "_" }
      is KtNamedDeclaration -> listOfNotNull(stmt.name)
      else -> emptyList()
    }
  }

  /** Whether [n] (or anything in it) mentions [word]: its code text, or a token reference. */
  private fun mentions(n: DocNode, word: Regex): Boolean = when (n) {
    is DocNode.RawCode -> word.containsMatchIn(n.text)
    is DocNode.Widget -> (n.props.values + n.modifiers.values).any { refMentions(it, word) } || n.children.any { mentions(it, word) }
  }

  private fun refMentions(v: PropValue?, word: Regex): Boolean = when (v) {
    is PropValue.Token -> word.containsMatchIn(v.ref)
    is PropValue.Conditional -> refMentions(v.whenTrue, word) || refMentions(v.whenFalse, word) || v.operands().any { refMentions(it, word) }
    is PropValue.Template -> v.parts.any { refMentions(it, word) }
    is PropValue.ListOf -> v.items.any { refMentions(it, word) }
    is PropValue.Arith, is PropValue.IntDp -> dev.keliver.portal.document.arithOperandsOf(v).any { refMentions(it, word) } // K7
    else -> false
  }

  /** Each node by handle, its parent, and its block's children. */
  private class Places(root: DocNode) {
    val nodes = HashMap<Long, DocNode>()
    val parent = HashMap<Long, Long>()
    private val siblings = HashMap<Long, List<DocNode>>()

    init {
      fun walk(n: DocNode, p: DocNode.Widget?) {
        nodes[n.handle.v] = n
        if (p != null) {
          parent[n.handle.v] = p.handle.v
          siblings[n.handle.v] = p.children
        }
        if (n is DocNode.Widget) n.children.forEach { walk(it, n) }
      }
      walk(root, null)
    }

    /** [h] and everything in it. */
    fun subtree(h: Long): Set<Long> {
      val out = HashSet<Long>()
      fun add(n: DocNode) {
        out += n.handle.v
        if (n is DocNode.Widget) n.children.forEach(::add)
      }
      nodes[h]?.let(::add)
      return out
    }

    /**
     * Every node a declaration [h] can be seen from: the later siblings in its
     * block and everything in them — not an `else` beside a then block (the
     * else block does not see the then block's declarations).
     */
    fun visibleAfter(h: Long): Set<Long> {
      val sibs = siblings[h] ?: return emptySet()
      val out = HashSet<Long>()
      fun add(n: DocNode) {
        out += n.handle.v
        if (n is DocNode.Widget) n.children.forEach(::add)
      }
      sibs.drop(sibs.indexOfFirst { it.handle.v == h } + 1)
        .filterNot { it is DocNode.Widget && it.type == dev.keliver.portal.ELSE_TYPE }
        .forEach(::add)
      return out
    }
  }
}
