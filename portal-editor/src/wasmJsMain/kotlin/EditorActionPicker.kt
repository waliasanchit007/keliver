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
import dev.keliver.portal.document.DocNode
import dev.keliver.portal.document.DocOp
import kotlinx.browser.document
import org.w3c.dom.HTMLButtonElement
import org.w3c.dom.HTMLOptionElement
import org.w3c.dom.events.KeyboardEvent

/**
 * MS4-30: the action picker of an insert whose widget (or modifier) has a REQUIRED event (`Button`'s `onClick`, `.clickable`).
 * It lists the screen's argument-free Bindings actions; the insert happens with the one the user chooses, and with none when they
 * cancel. Nothing is wired without that choice, and with no action to choose the insert is refused with the engine's message.
 */
internal fun pickEventAction(owner: String, event: String, actions: List<String>, onChosen: (String) -> Unit) {
  val back = Ui.el("div", "modal-back")
  back.setAttribute("data-action-picker", "")
  val box = Ui.el("div", "modal")
  box.setAttribute("role", "dialog")
  box.setAttribute("aria-modal", "true")
  box.appendChild(Ui.el("div", "modal-title", "Wire $owner"))
  box.appendChild(Ui.el("div", "muted", "`$event` must call one of this screen's Bindings actions. Choose which one; nothing is wired until you do."))
  val sel = Ui.select()
  val first = document.createElement("option") as HTMLOptionElement
  first.value = ""
  first.textContent = "choose an action…"
  sel.appendChild(first)
  actions.forEach { a ->
    val o = document.createElement("option") as HTMLOptionElement
    o.value = a
    o.textContent = a
    sel.appendChild(o)
  }
  sel.value = ""
  box.appendChild(sel)
  fun close() = back.remove()
  val row = Ui.el("div", "modal-actions")
  val go = Ui.button("Insert", "btn primary") {} as HTMLButtonElement
  go.disabled = true
  go.addEventListener("click", { _ ->
    val chosen = sel.value
    if (chosen.isNotEmpty()) {
      close()
      onChosen(chosen)
    }
  })
  sel.addEventListener("change", { _ -> go.disabled = sel.value.isEmpty() })
  row.appendChild(Ui.button("Cancel", "btn") { close() })
  row.appendChild(go)
  box.appendChild(row)
  back.appendChild(box)
  back.addEventListener("click", { ev -> if (ev.target == back) close() })
  back.addEventListener("keydown", { ev -> if ((ev as KeyboardEvent).key == "Escape") close() })
  document.body?.appendChild(back)
  sel.focus()
}

/**
 * The node a palette insert of [entry] adds, handed to [onBuilt]: at once when it needs no event; after the user's choice in the
 * picker when it needs one and the screen has [actions]; never (the reason toasted) when it cannot be built.
 */
internal fun buildComposeNodeWithPicker(
  entry: ComposeWidgetCatalog.Entry,
  actions: List<String>,
  iconsAvailable: Boolean,
  onBuilt: (DocNode) -> Unit,
) {
  fun attempt(chosen: String?) {
    when (val built = ComposeNodes.newNode(entry, actions, iconsAvailable = iconsAvailable, chosenAction = chosen)) {
      is ComposeNodes.NewNode.Built -> onBuilt(built.node)
      is ComposeNodes.NewNode.Refused -> Ui.toast(built.why)
    }
  }
  val event = ComposeNodes.requiredEvent(entry)
  if (event != null && actions.isNotEmpty()) {
    pickEventAction(entry.name, event, actions) { attempt(it) }
  } else {
    attempt(null)
  }
}

/** [buildComposeNodeWithPicker] for an instance of the app component [spec] (MS4-30): the same picker, the same refusals. */
internal fun buildComponentNodeWithPicker(spec: ComponentSpec, actions: List<String>, onBuilt: (DocNode) -> Unit) {
  fun attempt(chosen: String?) {
    when (val built = ComposeNodes.newComponentNode(spec, actions, chosenAction = chosen)) {
      is ComposeNodes.NewNode.Built -> onBuilt(built.node)
      is ComposeNodes.NewNode.Refused -> Ui.toast(built.why)
    }
  }
  val event = ComposeNodes.requiredEvent(spec)
  if (event != null && actions.isNotEmpty()) {
    pickEventAction(spec.name, event, actions) { attempt(it) }
  } else {
    attempt(null)
  }
}

/** The inspector's "add a modifier" with the same picker for a required event (`.clickable`); [send] gets the ops. */
internal fun addModifierWithPicker(
  node: DocNode.Widget,
  entry: ComposeWidgetCatalog.Entry,
  actions: List<String>,
  iconsAvailable: Boolean,
  send: (List<DocOp>) -> Unit,
) {
  fun attempt(chosen: String?) {
    when (val r = ComposeNodes.addModifierElement(node, entry, actions, chosen, iconsAvailable)) {
      is ComposeNodes.NewOps.Ops -> send(r.ops)
      is ComposeNodes.NewOps.Refused -> Ui.toast(r.why)
    }
  }
  val event = ComposeNodes.requiredEvent(entry)
  if (event != null && actions.isNotEmpty()) {
    pickEventAction(".${entry.name}", event, actions) { attempt(it) }
  } else {
    attempt(null)
  }
}
