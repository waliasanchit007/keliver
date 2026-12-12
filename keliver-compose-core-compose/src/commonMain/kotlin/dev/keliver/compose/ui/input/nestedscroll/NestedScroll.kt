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
@file:OptIn(ExperimentalSubclassOptIn::class, KeliverGeneratedApi::class)

package dev.keliver.compose.ui.input.nestedscroll

import androidx.compose.ui.geometry.Offset
import dev.keliver.compose.core.compose.ExtraNestedScrollImpl
import dev.keliver.compose.internal.ModifierGuestConnectionElement
import dev.keliver.compose.ui.Modifier
import dev.keliver.compose.wire.KeliverGeneratedApi
import kotlin.jvm.JvmInline

/*
 * MS4-47 (docs/COMPOSE_GENERATOR_DESIGN.md §41, review L3 and review-314b Low 5): nested scrolling stays on the host.
 * A connection's `onPreScroll` and `onPostScroll` return the Offset they consumed, in the same call, to a scroll that is
 * running on the host (K13), so a guest cannot implement one: an observe-only connection that consumed nothing would
 * compile and silently differ from Compose. Only IMPLEMENTING the interface is an error, not the type: a host-resolved
 * connection (Material's scroll behaviours: `scrollBehavior.nestedScrollConnection`) still passes through guest code to
 * `Modifier.nestedScroll`, which sends only those.
 */

/**
 * Implementing [NestedScrollConnection] in a guest is an error (K13). Opting in is no escape: [nestedScroll] sends only
 * host-resolved connections, and a guest object fails at that call (debug builds throw; release builds report it once).
 */
@RequiresOptIn(
  level = RequiresOptIn.Level.ERROR,
  message = "Keliver: a guest cannot implement NestedScrollConnection: onPreScroll and onPostScroll return the consumed " +
    "Offset in the same call to a scroll that runs on the host (K13), and an observe-only connection that consumed nothing " +
    "would silently differ from Compose. Use a host-side connection: Material's scroll behaviours " +
    "(Modifier.nestedScroll(scrollBehavior.nestedScrollConnection), TopAppBarDefaults.pinnedScrollBehavior and the other " +
    "top app bar and bottom app bar behaviours), or, to observe a scroll, read a lazy list's " +
    "LazyListState.firstVisibleItemIndex and firstVisibleItemScrollOffset, or react to a drag with Modifier.draggable. " +
    "(docs/COMPOSE_GENERATOR_DESIGN.md §41)",
)
@Retention(AnnotationRetention.BINARY)
@Target(AnnotationTarget.CLASS)
public annotation class KeliverGuestNestedScrollConnection

/** Compose's `NestedScrollSource` (the guest's own copy; the same values by name). */
@JvmInline
public value class NestedScrollSource internal constructor(private val value: Int) {
  override fun toString(): String = when (value) {
    1 -> "UserInput"
    2 -> "SideEffect"
    else -> "Invalid"
  }

  public companion object {
    public val UserInput: NestedScrollSource = NestedScrollSource(1)
    public val SideEffect: NestedScrollSource = NestedScrollSource(2)
  }
}

/**
 * Compose's `NestedScrollConnection`, as far as a guest sees it: a host-resolved connection is a value to pass to
 * [nestedScroll]; implementing it is an error ([KeliverGuestNestedScrollConnection]). Compose's fling callbacks
 * (`onPreFling`, `onPostFling`, on `Velocity`) are not on the guest's interface.
 */
@SubclassOptInRequired(KeliverGuestNestedScrollConnection::class)
public interface NestedScrollConnection {
  public fun onPreScroll(available: Offset, source: NestedScrollSource): Offset = Offset.Zero

  public fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset = Offset.Zero
}

/**
 * A connection the HOST made (a Material scroll behaviour's), named by [key]: the host resolves it in its own registry
 * when it applies `Modifier.nestedScroll`. The only [NestedScrollConnection] [nestedScroll] sends. Made by the guest
 * mirrors of the host objects that have one; a screen never writes it.
 */
@OptIn(KeliverGuestNestedScrollConnection::class)
@KeliverGeneratedApi
public class HostNestedScrollConnection(internal val key: String) : NestedScrollConnection {
  override fun equals(other: Any?): Boolean = other is HostNestedScrollConnection && other.key == key
  override fun hashCode(): Int = key.hashCode()
}

private const val GUEST_CONNECTION =
  "Keliver: Modifier.nestedScroll was given a NestedScrollConnection the guest implemented, which cannot work: its " +
    "onPreScroll and onPostScroll would have to return the consumed Offset in the same call to a scroll that runs on the " +
    "host (K13). It was left out, so it receives nothing. Use a host-side connection (Material's " +
    "scrollBehavior.nestedScrollConnection) or read LazyListState.firstVisibleItemIndex. " +
    "(docs/COMPOSE_GENERATOR_DESIGN.md §41)"

/**
 * Compose's `Modifier.nestedScroll(connection, dispatcher)` for a host-resolved [connection]. A guest object fails here:
 * in a debug build (a host that declares `keliver.animationAudit@1`) the composition that writes the modifier throws; in a
 * release build it is reported once and the modifier is left out. [dispatcher] is not in the guest (a dispatcher
 * is another object the guest would have to implement against).
 */
public fun Modifier.nestedScroll(connection: NestedScrollConnection): Modifier = then(
  if (connection is HostNestedScrollConnection) {
    ExtraNestedScrollImpl(connection = connection.key)
  } else {
    ModifierGuestConnectionElement(GUEST_CONNECTION)
  },
)
