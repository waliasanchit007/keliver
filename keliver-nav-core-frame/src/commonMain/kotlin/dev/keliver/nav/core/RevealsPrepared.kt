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
package dev.keliver.nav.core

import dev.keliver.RedwoodCodegenApi
import dev.keliver.compose.KeliverExperimentalApi
import dev.keliver.compose.extras.revealsPreparedWire
import dev.keliver.compose.ui.Modifier
import dev.keliver.nav.ExperimentalKeliverNavKindApi
import dev.keliver.nav.KeliverNavKind

/**
 * The row's click opens [kind]'s screen, which the host has prepared: on a tap the host shows it at once and the click then binds
 * it (NF5 B4c, docs/SHOW_BEFORE_COMPUTE.md 3.2). An ordinary modifier function, like every other: it can be written in a helper, in
 * `remember { }`, or in a chain built outside composition. The row's click stays Compose's own:
 *
 * ```
 * Row(Modifier.clickable { nav.navigate(Route.Order(id)) }.revealsPrepared(OrderKind)) { … }
 * Card(onClick = { nav.navigate(Route.Order(id)) }, modifier = Modifier.revealsPrepared(OrderKind)) { … }
 * ```
 *
 * Mark only a row whose click navigates to [kind]'s route synchronously: a click that checks or loads first is answered "no
 * navigation" and opens the screen the ordinary way, after the shell was shown for nothing. The order in the chain does not matter.
 *
 * **Where the host does not reveal** (no `keliver.nav.reveal@1`, no container, no prepared entry of the kind) the mark travels with
 * the row (one element, tag 519, carrying the kind's id) and the host draws and clicks as it always did: the host reads the mark
 * only at a click and only when it can reveal. A kind declared with `revealable = false` is never marked: this returns the modifier
 * unchanged, and a debug line says so once per kind.
 */
@ExperimentalKeliverNavKindApi
@OptIn(KeliverExperimentalApi::class, RedwoodCodegenApi::class)
public fun Modifier.revealsPrepared(kind: KeliverNavKind<*, *>): Modifier {
  if (!kind.revealable) {
    reportNotRevealable(kind.id)
    return this
  }
  // The first mark of a kind starts the reveal's wire on the host's container (an app with kinds and no mark sends none of it).
  kind.noteRevealMark()
  return revealsPreparedWire(kind.id)
}

private val notRevealableReported = mutableSetOf<String>()

/** Debug and test: what `revealsPrepared` found wrong in the app's own code, each once. */
internal val revealsPreparedDebugMessages: MutableList<String> = mutableListOf()

private fun reportNotRevealable(kindId: String) {
  if (!notRevealableReported.add(kindId)) return
  val message = "Modifier.revealsPrepared($kindId): the kind is declared revealable = false, so the mark does nothing and the row opens it the ordinary way"
  revealsPreparedDebugMessages += message
  println("keliver-nav: $message")
}

/** Test only: forget what was reported. */
internal fun resetRevealsPreparedDebug() {
  notRevealableReported.clear()
  revealsPreparedDebugMessages.clear()
}
