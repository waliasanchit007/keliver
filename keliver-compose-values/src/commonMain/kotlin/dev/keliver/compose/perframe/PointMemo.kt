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
package dev.keliver.compose.perframe

/*
 * MS4-51b (docs/COMPOSE_GENERATOR_DESIGN.md §37.5): a map from up to three `Float` inputs, by their bits. The probe's memos were
 * keyed by a `Long` (emulated, so slow on Kotlin/JS) or a `Triple` (an allocation and a data-class hash per lookup, 10 µs a
 * call in QuickJS): this one hashes three `Int`s into one `Int` and keeps the exact bits in a chain, so a collision is a
 * miss, never a wrong answer.
 */
internal class PointMemo<V : Any> {
  private class Node<V>(val a: Int, val b: Int, val c: Int, var value: V, val next: Node<V>?)

  private val table = HashMap<Int, Node<V>>()

  private fun hash(a: Int, b: Int, c: Int): Int = (a * 31 + b) * 31 + c

  operator fun get(x: Float, y: Float = 0f, z: Float = 0f): V? = find(x.toRawBits(), y.toRawBits(), z.toRawBits())?.value

  private fun find(a: Int, b: Int, c: Int): Node<V>? {
    var n = table[hash(a, b, c)]
    while (n != null) {
      if (n.a == a && n.b == b && n.c == c) return n
      n = n.next
    }
    return null
  }

  operator fun set(x: Float, y: Float, z: Float, value: V) {
    val a = x.toRawBits()
    val b = y.toRawBits()
    val c = z.toRawBits()
    val found = find(a, b, c)
    if (found != null) {
      found.value = value
    } else {
      val h = hash(a, b, c)
      table[h] = Node(a, b, c, value, table[h])
    }
  }

  inline fun getOrPut(x: Float, y: Float = 0f, z: Float = 0f, make: () -> V): V {
    get(x, y, z)?.let { return it }
    val v = make()
    set(x, y, z, v)
    return v
  }

  fun clear() = table.clear()
}

/**
 * The lambda's results at the probe's inputs, kept across the components of one probe (MS4-51b §37.5). A probe recognises each
 * output component on its own (a layer block's eight setters, an offset's two axes), and every component used to run the lambda
 * again at the same inputs. The lambda's result holds all of its components, so the n-th call at a point within one component's
 * pass is answered by the n-th result an earlier pass kept: a first pass asks the lambda exactly as before (its repeat at one
 * input, which catches a read the guest cannot observe, is its own second result), and a later pass reuses both.
 */
internal class ProbeResults {
  private class Entry {
    val results = ArrayList<Any>()
    var pass = -1
    var used = 0
  }

  // One hash operation per request: the pass counter lives in the entry (a hash operation costs about as much as a cheap lambda
  // call in QuickJS, so a second map for the counters took back what the cache saved).
  private val byPoint = PointMemo<Entry>()
  private var pass = 0
  private var last: Entry? = null

  /** A component's recognition starts: its calls count from the first again. */
  fun startPass() {
    pass++
  }

  /** The result an earlier pass kept for this call, or null (the caller asks the lambda and then [store]s it). */
  fun next(x: Float, y: Float, z: Float): Any? {
    val e = byPoint.getOrPut(x, y, z) { Entry() }
    if (e.pass != pass) {
      e.pass = pass
      e.used = 0
    }
    last = e
    return e.results.getOrNull(e.used++)
  }

  /** Keeps the result of the lambda call that followed the [next] that answered null. */
  fun store(result: Any) {
    last!!.results.add(result)
  }
}
