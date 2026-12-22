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

import dev.keliver.portal.ComponentRegistry
import dev.keliver.portal.SLOT_PARAM_PROP_PREFIX
import dev.keliver.portal.document.DocNode

/**
 * MS4-30 slice 3 (remainder): the Compose statement for a NEW generated node, from the editor metadata. The legacy exporter
 * ([NodeEmitter]) cannot write it (its catalog has no `<fq>#<tag>` widget), and the surgical edits ([ComposeWriteBack]) change
 * a call that is already in the file. This writes a whole call, with the spelling the surgical edits use ([ComposeWriteBack.Speller])
 * so what it writes reads back as the node:
 *
 * `Name(first, second = …, modifier = Modifier.a(…)) { children }`: the leading required value parameters positional, the rest
 * named, an event as `onClick = { b.x() }`, a trailing slot (the last parameter) as the call's trailing lambda and any other slot
 * as `name = { … }`. Each line is written at [indent]'s depth plus one step per level, so the call lands at its target's depth.
 *
 * Not written (refused with the reason, never guessed): a node that is not a generated widget (a `Condition`, a `Repeat`, a
 * legacy widget), a lazy block with a list, key or content type, a pager's page block.
 */
internal object ComposeEmitter {
  sealed interface Result {
    class Ok(val text: String, val imports: Set<String>) : Result
    class No(val why: String) : Result
  }

  /**
   * [components] (MS4-30): the app's components. A node whose type is one is written through [AppComponentEntry]'s entry
   * for its signature, and imports the component from its package; without it only generated widgets are written.
   */
  fun statement(
    node: DocNode,
    indent: String,
    catalog: ComposeCatalog,
    bindingsParam: String?,
    components: ComponentRegistry? = null,
    /** NF5 B2: the statement goes into a kind's data branch (see [KindSyntax.inDataBranch]); decides a bound field's spelling. */
    dataBranch: Boolean = false,
    /** NF5 B4c: the kind names the destination file makes visible (a marked row naming another is refused); null: not checked. */
    visibleKinds: Set<String>? = null,
  ): Result {
    val imports = LinkedHashSet<String>()
    val speller = ComposeWriteBack.Speller(bindingsParam, imports).also {
      it.dataBranch = dataBranch
      it.visibleKinds = visibleKinds
    }
    val text = try {
      write(node, indent, Env(catalog, speller, imports, components))
    } catch (e: Refused) {
      return Result.No(e.message!!)
    }
    return Result.Ok(text, imports)
  }

  private class Refused(why: String) : RuntimeException(why)

  private const val STEP = "  "

  private class Env(
    val catalog: ComposeCatalog,
    val spell: ComposeWriteBack.Speller,
    val imports: MutableSet<String>,
    val components: ComponentRegistry?,
  )

  private fun write(node: DocNode, indent: String, env: Env): String {
    val catalog = env.catalog
    val spell = env.spell
    val imports = env.imports
    if (node is DocNode.RawCode) return node.text
    node as DocNode.Widget
    if (node.type == LAZY_ITEM) {
      if (node.props.isNotEmpty() || node.modifiers.isNotEmpty()) throw Refused("a new `item { }` block is written without a key or content type (add them in the source)")
      return block("item", node.children, indent, env)
    }
    val component = if (catalog.widget(node.type) == null) env.components?.spec(node.type) else null
    val entry = catalog.widget(node.type) ?: component?.let(AppComponentEntry::entry)
      ?: throw Refused("`${node.type}` is not a generated widget the editor can write")
    // An app component is imported from its own package (the file's own package and existing imports are skipped when it is added).
    if (component != null) component.packageName?.let { imports += "$it.${component.name}" } else imports += entry.guest
    // `Name(…)`: the leading required parameters positional, the rest named.
    val args = mutableListOf<String>()
    // An app component's arguments are all named, as its call is written everywhere else (a component's parameter order is its author's).
    var positional = component == null
    val lambdas = mutableListOf<Pair<ComposeCatalog.Param, String>>()
    for (p in entry.params) {
      when (p.kind) {
        "modifier" -> if (node.modifiers.isNotEmpty()) {
          args += "modifier = " + (spell.chain(node.modifiers, catalog) ?: throw Refused(spell.why ?: "the modifier list is not written"))
          positional = false
        } else {
          positional = false
        }
        // A slot is written as a lambda after the arguments, so no later argument is positional (it would bind to this slot's place).
        "slot" -> {
          positional = false
          val children = slotChildren(node, entry, p) ?: continue
          // MS4-29: a copied node whose content reads its slot's parameter keeps the author's name for it (`{ innerPadding -> … }`).
          val declared = (node.props[SLOT_PARAM_PROP_PREFIX + p.name] as? dev.keliver.portal.document.PropValue.Lit)?.s
          val outer = spell.lambdaParams
          if (declared != null) spell.lambdaParams = outer + declared
          try {
            lambdas += p to block(null, children, indent, env, declared?.takeIf { it != "it" })
          } finally {
            spell.lambdaParams = outer
          }
        }
        "lazy-content" -> {
          positional = false
          lambdas += p to block(null, node.children, indent, env)
        }
        else -> {
          val v = node.props[p.name]
          if (v == null) {
            if (p.required) throw Refused("`${entry.name}` needs `${p.name}`")
            positional = false
            continue
          }
          val text = spell.value(p, v) ?: throw Refused(spell.why ?: "`${p.name}` is not written")
          if (positional && p.required && p.kind != "event") {
            args += text
          } else {
            positional = false
            args += "${p.name} = $text"
          }
        }
      }
    }
    // The last parameter's lambda trails the call; any other is a named argument.
    var trailing: String? = null
    for ((p, body) in lambdas) {
      if (p == entry.params.last()) trailing = body else args += "${p.name} = $body"
    }
    val list = args.joinToString(", ")
    return entry.name + (if (list.isEmpty() && trailing != null) "" else "($list)") + (trailing?.let { " $it" } ?: "")
  }

  /** The nodes that fill [slot] of [node], or null when the call does not pass it (an optional slot the node has none for). */
  private fun slotChildren(node: DocNode.Widget, entry: ComposeCatalog.Entry, slot: ComposeCatalog.Param): List<DocNode>? {
    if (entry.singleContentSlot != null) return node.children
    val holder = node.children.firstOrNull { it is DocNode.Widget && it.type == "slot:${slot.name}" } as? DocNode.Widget
    return holder?.children
  }

  /** `{ … }` (or `name { … }`) holding [children], one per line one step inside [indent]. */
  private fun block(
    name: String?,
    children: List<DocNode>,
    indent: String,
    env: Env,
    /** The lambda's parameter (`{ innerPadding -> … }`), when a slot declares one the content reads. */
    param: String? = null,
  ): String {
    val inner = indent + STEP
    val open = if (name == null) (if (param == null) "{" else "{ $param ->") else "$name {"
    if (children.isEmpty()) return "$open\n$indent}"
    val body = children.joinToString("\n") { inner + write(it, inner, env) }
    return "$open\n$body\n$indent}"
  }
}
