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
package dev.keliver.compose.core.composeui

import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import dev.keliver.compose.core.modifier.ExtraRevealBack

/*
 * NF5 B4d (docs/SHOW_BEFORE_COMPUTE.md 3.2, I13): the shell's own back button. An inert shell receives no pointer event, because the
 * container consumes them all before the entry sees them (H4), so a widget marked `Modifier.revealBack()` cannot hear its own tap.
 * The container hears it instead: the mark reports where the widget is, and the container's one pointer handler turns a tap that
 * goes down and lifts inside that place, while what is drawn is an inert shell, into [ComposeUiExtraRetained.revealBack]. Outside
 * an inert shell nothing here acts: the widget is an ordinary widget and its own click is the guest's ordinary back.
 */

/** The places of the widgets marked `revealBack()` under one container, and the tap on one of them. */
internal class RevealBackTargets {
  private val targets = LinkedHashMap<Any, LayoutCoordinates>()

  /** The container's own coordinates (the pointer handler's), set by the container. */
  var container: LayoutCoordinates? = null

  /** The finger that went down on a target while inert, and has not lifted or been joined by another. */
  private var armed: Long? = null

  fun set(token: Any, coordinates: LayoutCoordinates?) {
    if (coordinates == null) targets.remove(token) else targets[token] = coordinates
  }

  private fun hit(position: Offset): Boolean {
    val container = container ?: return false
    if (!container.isAttached) return false
    for (target in targets.values) {
      if (!target.isAttached) continue
      if (container.localBoundingBoxOf(target, clipBounds = false).contains(position)) return true
    }
    return false
  }

  /**
   * One pointer event, seen on the Initial pass: true if it completes a tap on a target: one finger, down and up on the same
   * target, while what is drawn is an inert shell ([inert]) at both moments. A second finger, or leaving the target, is no tap.
   */
  fun onEvent(changes: List<PointerInputChange>, inert: Boolean): Boolean {
    if (targets.isEmpty()) {
      armed = null
      return false
    }
    var tapped = false
    for (change in changes) {
      val id = change.id.value
      val fresh = change.pressed && !change.previousPressed
      val lifted = !change.pressed && change.previousPressed
      when {
        fresh -> armed = if (inert && armed == null && changes.size == 1 && hit(change.position)) id else null
        lifted && id == armed -> {
          armed = null
          if (inert && hit(change.position)) tapped = true
        }
        !inert -> armed = null
      }
    }
    return tapped
  }
}

/**
 * The host's half of `Modifier.revealBack()`: draws and lays out nothing; it reports where the widget is, to the nearest container
 * ([LocalRevealHost]), for as long as the widget is in the composition. Outside a retained container: nothing.
 */
// `composed` reads the container from the composition once per marked widget (one back button a screen), which the generated
// applier, a plain function with no composition of its own, cannot do; the lint's cost argument is for many widgets.
@Suppress("UNUSED_PARAMETER", "ktlint:compose:modifier-composed-check")
internal fun Modifier.applyExtraRevealBack(e: ExtraRevealBack, owner: GeneratedWidget?): Modifier = composed {
  val host = LocalRevealHost.current
  if (host == null) {
    Modifier
  } else {
    val token = remember { Any() }
    DisposableEffect(host, token) { onDispose { host.revealBackTarget(token, null) } }
    Modifier.onGloballyPositioned { host.revealBackTarget(token, it) }
  }
}
