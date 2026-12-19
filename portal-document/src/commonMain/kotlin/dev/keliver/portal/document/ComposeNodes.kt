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
package dev.keliver.portal.document

import dev.keliver.portal.ComposeWidgetCatalog

/**
 * MS4-30 slice 3 (remainder): what the editor inserts for a NEW generated widget, built from the editor metadata alone.
 * The node carries exactly what the call must pass to compile: each REQUIRED value parameter with a placeholder literal
 * of its kind, each required slot (a single content slot as the node's own empty children, several as empty `slot:<name>`
 * nodes), and a required event wired to an action the screen's Bindings already has. No optional parameter is written.
 *
 * What it will not guess is [NewNode.Refused] with the reason: a required parameter of a kind with no placeholder
 * literal (it needs code), a required event on a screen with no action to wire it to (owner question (a): an empty
 * `{ }` handler is not written), a pager (its page block names its page parameter).
 */
public object ComposeNodes {
  public sealed interface NewNode {
    public class Built(public val node: DocNode.Widget) : NewNode
    public class Refused(public val why: String) : NewNode
  }

  /** The `i`/`s`/`b`/`d`/`c` placeholder a required parameter of [kind] starts with, or null (no safe literal). */
  private fun placeholder(p: ComposeWidgetCatalog.Param): PropValue? = when (p.kind) {
    "string" -> PropValue.Lit("s", s = p.name.replaceFirstChar { it.uppercase() }.let(::words))
    "int" -> PropValue.Lit("i", i = 0)
    "boolean" -> PropValue.Lit("b", b = false)
    // Write-back spells a `d` literal for a Float parameter only.
    "float" -> PropValue.Lit("d", d = 0.0)
    "color" -> PropValue.Lit("c", s = "4278190080") // Color(0xFF000000)
    "dp" -> PropValue.Lit("c", s = "0")
    "textUnit" -> PropValue.Lit("c", s = "\"14sp\"")
    // `Icons.Filled.Add`: the icons-core group's own name (an app's default group set has it).
    "imageVector" -> PropValue.Lit("c", s = "\"Filled.Add\"")
    else -> null
  }

  /** `contentDescription` -> `Content description` (the palette's sample text for a required string). */
  private fun words(name: String): String = buildString {
    name.forEachIndexed { i, c ->
      when {
        i == 0 -> append(c)
        c.isUpperCase() -> append(' ').append(c.lowercaseChar())
        else -> append(c)
      }
    }
  }

  /** The ops adding a modifier element or an event handler, or why not. */
  public sealed interface NewOps {
    public class Ops(public val ops: List<DocOp>) : NewOps
    public class Refused(public val why: String) : NewOps
  }

  /** `<owner modifier chain length>`: the index the next element of [node]'s chain takes. */
  public fun nextElementIndex(node: DocNode.Widget): Int =
    node.modifiers.keys.filter { '.' !in it }.maxOfOrNull { it.substringBefore(':').toIntOrNull() ?: -1 }?.plus(1) ?: 0

  /**
   * The ops that append modifier [entry] to the end of [node]'s chain (`.name(…)` after the last element): the element's own key
   * and each REQUIRED parameter at its placeholder, so the call compiles. An optional parameter is not written; a required
   * event is wired to the first of [actions] (the screen's argument-free Bindings actions), never an empty `{ }`.
   */
  public fun addModifierElement(node: DocNode.Widget, entry: ComposeWidgetCatalog.Entry, actions: List<String>): NewOps {
    val head = "${nextElementIndex(node)}:${entry.key}"
    val ops = mutableListOf<DocOp>(DocOp.SetModifier(node.handle, head, PropValue.Lit("b", b = true)))
    for (p in entry.params) {
      if (p.default != null || p.kind == "modifier" || p.kind == "slot" || p.kind == "lazy-content") continue
      if (p.kind == "event") {
        val action = actions.firstOrNull() ?: return NewOps.Refused(".${entry.name} needs `${p.name}`, and this screen's Bindings has no action to call: add one in code first")
        ops += DocOp.SetModifier(node.handle, "$head.${p.name}", PropValue.Action(action))
      } else {
        val v = placeholder(p) ?: return NewOps.Refused(".${entry.name} needs `${p.name}` (${p.kind}), which has no placeholder to start from: add it in the source")
        ops += DocOp.SetModifier(node.handle, "$head.${p.name}", v)
      }
    }
    return NewOps.Ops(ops)
  }

  /** The op wiring [node]'s event [event] to the screen's Bindings action [action]: written `{ b.action() }`. */
  public fun wireEvent(node: DocNode.Widget, event: String, action: String): DocOp =
    DocOp.SetProp(node.handle, event, PropValue.Action(action))

  /**
   * The node for a new [entry] widget. [actions] are the screen's Bindings actions that take no argument (the only ones a
   * handler without a value can call); [handle] is a placeholder the engine renumbers.
   */
  public fun newNode(entry: ComposeWidgetCatalog.Entry, actions: List<String>, handle: Handle = Handle(0)): NewNode {
    val props = LinkedHashMap<String, PropValue>()
    val slots = mutableListOf<ComposeWidgetCatalog.Param>()
    for (p in entry.params) {
      when (p.kind) {
        "modifier" -> {}
        "slot" -> if (!p.optional) slots += p
        "lazy-content" -> if (entry.name.endsWith("Pager") || entry.name.endsWith("Carousel")) {
          return NewNode.Refused("${entry.name}'s page block names its page parameter: add it in the source")
        }
        "event" -> if (p.default == null) {
          val action = actions.firstOrNull()
            ?: return NewNode.Refused("${entry.name} needs `${p.name}`, and this screen's Bindings has no action to call: add one in code first")
          props[p.name] = PropValue.Action(action)
        }
        else -> if (p.default == null) {
          props[p.name] = placeholder(p) ?: return NewNode.Refused(
            "${entry.name} needs `${p.name}` (${p.kind}), which has no placeholder to start from: insert it in the source",
          )
        }
      }
    }
    val children: List<DocNode> = if (entry.singleContentSlot != null) {
      emptyList()
    } else {
      slots.map { DocNode.Widget(Handle(0), "slot:${it.name}") }
    }
    return NewNode.Built(DocNode.Widget(handle, entry.type, props, emptyMap(), children))
  }
}
