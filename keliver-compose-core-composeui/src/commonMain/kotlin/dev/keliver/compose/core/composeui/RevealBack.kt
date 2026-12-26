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

import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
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

/** The places of the back buttons under one container (marked widgets and a top bar's navigation icon), and the tap on one of them. */
internal class RevealBackTargets {
  private class Target(val owner: Any?, val coordinates: LayoutCoordinates)

  private val targets = LinkedHashMap<Any, Target>()

  /** The container's own coordinates (the pointer handler's), set by the container. */
  var container: LayoutCoordinates? = null

  /** The finger that went down on a target while inert, and has not lifted, moved past the slop or been joined by another. */
  private var armed: Long? = null
  private var downAt: Offset = Offset.Zero

  fun set(token: Any, owner: Any?, coordinates: LayoutCoordinates?) {
    if (coordinates == null) targets.remove(token) else targets[token] = Target(owner, coordinates)
  }

  /** A target of the [displayed] entry (a hidden entry stays composed, with the places it had) that holds [position]. */
  private fun hit(position: Offset, displayed: Any?): Boolean {
    val container = container ?: return false
    if (!container.isAttached) return false
    for (target in targets.values) {
      if (target.owner !== displayed || !target.coordinates.isAttached) continue
      if (!container.sharesLayoutTreeWith(target.coordinates)) continue // in a window of the shell, which hears its own taps
      if (container.localBoundingBoxOf(target.coordinates, clipBounds = true).contains(position)) return true
    }
    return false
  }

  /**
   * One pointer event, seen on the Initial pass: true if it completes a tap on a target: one finger, down and up on a target of the
   * [displayed] entry, while what is drawn is an inert shell ([inert]) at both moments, and the finger never moved more than
   * [slop] from where it went down. A second finger, or a drag (even one that comes back), is no tap.
   */
  fun onEvent(changes: List<PointerInputChange>, inert: Boolean, displayed: Any?, slop: Float): Boolean {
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
        fresh -> {
          armed = if (inert && armed == null && changes.size == 1 && hit(change.position, displayed)) id else null
          downAt = change.position
        }
        lifted && id == armed -> {
          armed = null
          if (inert && (change.position - downAt).getDistance() <= slop && hit(change.position, displayed)) tapped = true
        }
        !inert -> armed = null
        id == armed && change.pressed && (change.position - downAt).getDistance() > slop -> armed = null
      }
    }
    return tapped
  }
}

/**
 * The host's half of `Modifier.revealBack()`: draws and lays out nothing; it reports where the widget is, to the nearest container
 * ([LocalRevealHost]), for as long as the widget is in the composition. Outside a retained container, or with `enabled = false`:
 * nothing.
 */
// `composed` reads the container from the composition once per marked widget (one back button a screen), which the generated
// applier, a plain function with no composition of its own, cannot do; the lint's cost argument is for many widgets.
@Suppress("ktlint:compose:modifier-composed-check")
internal fun Modifier.applyExtraRevealBack(e: ExtraRevealBack, @Suppress("UNUSED_PARAMETER") owner: GeneratedWidget?): Modifier = composed {
  val host = LocalRevealHost.current
  if (host == null || !e.enabled) Modifier else reportsBackTarget(host)
}

@Composable
private fun reportsBackTarget(host: RevealHost): Modifier {
  val entry = LocalRevealEntry.current
  val token = remember { Any() }
  DisposableEffect(host, token) { onDispose { host.revealBackTarget(token, null, null) } }
  return Modifier.onGloballyPositioned { host.revealBackTarget(token, entry, it) }
}

/**
 * A top bar's `navigationIcon` slot (core's `TopAppBar` family): in an inert shell a tap on what the slot holds is the reveal's back,
 * decided here by the host, with nothing written by the app and no wire of its own. Whatever the slot holds counts, a back arrow or
 * a menu icon alike. Once the entry is live the slot is the app's ordinary button. Outside a retained container: the slot as it is.
 */
// Whether there is a container above never changes for a slot in place, so the two branches never swap (no state is lost).
@Suppress("ktlint:compose:content-slot-reused")
@Composable
internal fun RevealNavigationIcon(content: @Composable () -> Unit) {
  val host = LocalRevealHost.current
  if (host == null) {
    content()
    return
  }
  Box(reportsBackTarget(host)) { content() }
}
