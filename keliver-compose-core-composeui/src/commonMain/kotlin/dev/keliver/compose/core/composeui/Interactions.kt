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
@file:OptIn(dev.keliver.RedwoodCodegenApi::class)

package dev.keliver.compose.core.composeui

import androidx.compose.foundation.interaction.DragInteraction
import androidx.compose.foundation.interaction.FocusInteraction
import androidx.compose.foundation.interaction.HoverInteraction
import androidx.compose.foundation.interaction.Interaction
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import dev.keliver.Modifier as KeliverModifier
import dev.keliver.compose.core.modifier.ExtraInteraction

/*
 * The host's half of a guest `interactionSource` (design §46, `ExtraInteraction`): the widget or click gets a real Compose
 * source, and the guest is told the state it reads. Only changes are sent, and only one report at a time: the next one waits
 * until the guest's acknowledgement (the element's `ack`) arrives, so a guest that is behind gets the latest state and no queue.
 */

/** The bits of the reported state: the guest's `InteractionBits`. */
private const val PRESSED = 1
private const val FOCUSED = 2
private const val HOVERED = 4
private const val DRAGGED = 8

/** `ExtraInteraction.target`: the element that follows, or the widget. Another number is a part of a widget this host may not have. */
internal const val INTERACTION_SELF = 0

/** Folds a source's interactions into bits, counting each kind (two fingers are two presses). */
internal class InteractionState {
  private var pressed = 0
  private var focused = 0
  private var hovered = 0
  private var dragged = 0

  fun apply(interaction: Interaction): Int {
    when (interaction) {
      is PressInteraction.Press -> pressed++
      is PressInteraction.Release, is PressInteraction.Cancel -> pressed--
      is FocusInteraction.Focus -> focused++
      is FocusInteraction.Unfocus -> focused--
      is HoverInteraction.Enter -> hovered++
      is HoverInteraction.Exit -> hovered--
      is DragInteraction.Start -> dragged++
      is DragInteraction.Stop, is DragInteraction.Cancel -> dragged--
    }
    return (if (pressed > 0) PRESSED else 0) or (if (focused > 0) FOCUSED else 0) or
      (if (hovered > 0) HOVERED else 0) or (if (dragged > 0) DRAGGED else 0)
  }
}

/** Sends the state to the guest: a change of what it reads, one report in flight. */
internal class InteractionReporter {
  private var sink: ((Int) -> Unit)? = null
  private var handle = -1
  private var mask = 0
  private var ack = 0
  private var state = 0
  private var sent = 0
  private var awaiting = false

  /** The element as the guest sent it now, and the widget's sink. A new handle or sink is a receiver that has seen nothing. */
  fun bind(sink: ((Int) -> Unit)?, handle: Int, mask: Int, ack: Int) {
    if (sink !== this.sink || handle != this.handle) {
      // A receiver that was told something before (the guest keeps it by place, not by handle) is told again.
      sent = if (this.handle == -1) 0 else -1
      awaiting = false
    } else if (ack != this.ack) {
      awaiting = false
    }
    this.sink = sink
    this.handle = handle
    this.mask = mask
    this.ack = ack
    flush()
  }

  fun state(bits: Int) {
    state = bits
    flush()
  }

  private fun flush() {
    val to = sink ?: return
    val value = state and mask
    if (awaiting || value == sent) return
    sent = value
    awaiting = true
    to(-1 - value)
    to(handle)
  }
}

/** The host's source for one `ExtraInteraction` element of [owner]'s chain, reported to the guest. */
@Composable
@dev.keliver.RedwoodCodegenApi
public fun rememberReportedSource(element: ExtraInteraction, owner: GeneratedWidget?): MutableInteractionSource {
  val source = remember { MutableInteractionSource() }
  val reporter = remember { InteractionReporter() }
  val sink = owner?.modifierEventSink
  val handle = element.onState
  val mask = element.mask
  val ack = element.ack
  SideEffect { reporter.bind(sink, handle, mask, ack) }
  LaunchedEffect(source) {
    val state = InteractionState()
    source.interactions.collect { reporter.state(state.apply(it)) }
  }
  return source
}

/**
 * The source of a widget's own `interactionSource` (`Button`), or null (Compose makes its own) when the guest passed none or reads
 * nothing of it: the report no other element follows (one that an element follows is that element's, `applyGenerated`).
 */
@Composable
@dev.keliver.RedwoodCodegenApi
public fun rememberWidgetInteraction(chain: KeliverModifier, owner: GeneratedWidget?): MutableInteractionSource? {
  var element: ExtraInteraction? = null
  chain.forEachUnscoped { element = it as? ExtraInteraction }
  return element?.takeIf { it.target == INTERACTION_SELF }?.let { rememberReportedSource(it, owner) }
}
