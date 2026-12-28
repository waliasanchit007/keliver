/*
 * Copyright 2019 The Android Open Source Project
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

package dev.keliver

import androidx.compose.runtime.Stable
import kotlin.native.ObjCName

/**
 * An ordered, immutable collection of elements that change how a widget is laid out.
 */
@Stable
@ObjCName("Modifier", exact = true)
public interface Modifier {
  /**
   * Iterates over all [Element]s in this [Modifier].
   */
  public fun forEach(block: (Element) -> Unit)

  /**
   * Iterates over all [ScopedElement]s in this [Modifier].
   */
  public fun forEachScoped(block: (ScopedElement) -> Unit)

  /**
   * Iterates over all [UnscopedElement]s in this [Modifier].
   */
  public fun forEachUnscoped(block: (UnscopedElement) -> Unit)

  /**
   * Concatenates this modifier with another.
   *
   * Returns a [Modifier] representing this modifier followed by [other] in sequence.
   */
  public infix fun then(other: Modifier): Modifier =
    if (other === Modifier) {
      this
    } else if (other is CombinedModifier) {
      // Normalize the element chain to be left-associative when multiple are added on the right.
      var result: Modifier = this
      other.forEach { element -> result = CombinedModifier(result, element) }
      result
    } else {
      CombinedModifier(this, other)
    }

  /**
   * A single element contained within a [Modifier] chain.
   */
  public sealed interface Element : Modifier {
    override fun forEach(block: (Element) -> Unit): Unit = block(this)
  }

  /**
   * An [Element] whose usage is scoped to a parent widget.
   *
   * For example, a `Column` widget may provide a `HorizontalAlignment` element for its children.
   *
   * @see UnscopedElement
   */
  public interface ScopedElement : Element {
    override fun forEachScoped(block: (ScopedElement) -> Unit): Unit = block(this)
    override fun forEachUnscoped(block: (UnscopedElement) -> Unit) {}
  }

  /**
   * An [Element] whose usage is available on any widget.
   *
   * For example, a `BackgroundColor` element is applicable to all widgets.
   *
   * @see ScopedElement
   */
  public interface UnscopedElement : Element {
    override fun forEachScoped(block: (ScopedElement) -> Unit) {}
    override fun forEachUnscoped(block: (UnscopedElement) -> Unit): Unit = block(this)
  }

  /**
   * The companion object `Modifier` is the empty, default, or starter [Modifier]
   * that contains no [elements][Element]. Use it to create a new [Modifier] using
   * modifier extension factory functions or as the default value for [Modifier] parameters.
   */
  // The companion object implements `Modifier` so that it may be used as the start of a
  // modifier extension factory expression.
  @ObjCName("EmptyModifier", exact = true)
  public companion object : Modifier {
    override fun forEach(block: (Element) -> Unit) {}
    override fun forEachScoped(block: (ScopedElement) -> Unit) {}
    override fun forEachUnscoped(block: (UnscopedElement) -> Unit) {}
    override infix fun then(other: Modifier): Modifier = other
    override fun toString(): String = "Modifier"
  }
}

/**
 * [then] keeps a chain left-nested: `outer` may be another [CombinedModifier], `inner` never is. Every walk below follows a
 * spine longer than [SHORT_SPINE] in a loop, not by recursion: a chain's length is chosen by whoever built it (on a host, a guest's
 * modifier change), and one stack frame per element would let a long chain overflow the stack.
 */
private class CombinedModifier(
  private val outer: Modifier,
  private val inner: Modifier,
) : Modifier {
  /** The parts of this chain in order: the innermost `outer`, then every `inner` from the inside out. */
  private fun parts(): List<Modifier> {
    val parts = ArrayList<Modifier>()
    var at: Modifier = this
    while (at is CombinedModifier) {
      parts += at.inner
      at = at.outer
    }
    parts += at
    parts.reverse()
    return parts
  }

  /** Whether the spine is short enough to walk by recursion, which allocates nothing (walks run on every frame). */
  private fun isShort(): Boolean {
    var length = 0
    var at: Modifier = this
    while (at is CombinedModifier) {
      if (++length > SHORT_SPINE) return false
      at = at.outer
    }
    return true
  }

  override fun forEach(block: (Modifier.Element) -> Unit) {
    if (isShort()) shortForEach(block) else for (part in parts()) part.forEach(block)
  }

  override fun forEachScoped(block: (Modifier.ScopedElement) -> Unit) {
    if (isShort()) shortForEachScoped(block) else for (part in parts()) part.forEachScoped(block)
  }

  override fun forEachUnscoped(block: (Modifier.UnscopedElement) -> Unit) {
    if (isShort()) shortForEachUnscoped(block) else for (part in parts()) part.forEachUnscoped(block)
  }

  private fun shortForEach(block: (Modifier.Element) -> Unit) {
    val outer = outer
    if (outer is CombinedModifier) outer.shortForEach(block) else outer.forEach(block)
    inner.forEach(block)
  }

  private fun shortForEachScoped(block: (Modifier.ScopedElement) -> Unit) {
    val outer = outer
    if (outer is CombinedModifier) outer.shortForEachScoped(block) else outer.forEachScoped(block)
    inner.forEachScoped(block)
  }

  private fun shortForEachUnscoped(block: (Modifier.UnscopedElement) -> Unit) {
    val outer = outer
    if (outer is CombinedModifier) outer.shortForEachUnscoped(block) else outer.forEachUnscoped(block)
    inner.forEachUnscoped(block)
  }

  override fun equals(other: Any?): Boolean =
    other is CombinedModifier && parts() == other.parts()

  // The same value as `outer.hashCode() + 31 * inner.hashCode()` taken down the spine.
  override fun hashCode(): Int {
    val parts = parts()
    var hash = parts[0].hashCode()
    for (i in 1 until parts.size) hash += 31 * parts[i].hashCode()
    return hash
  }

  override fun toString(): String = buildString {
    append('[')

    var first = true
    val appendElement: (Modifier.Element) -> Unit = { element ->
      if (!first) append(", ")
      first = false
      append(element)
    }
    forEach(appendElement)

    append(']')
  }
}

/** The longest spine [CombinedModifier] walks by recursion: a few stack frames each, a bounded few KB. */
private const val SHORT_SPINE = 32
