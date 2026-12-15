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

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** MS4-29c: what the Kotlin compiler does with `Modifier.animateContentSize()`, the call the recognizer must resolve the same way. */
class OverloadResolutionProbeTest {
  private fun probe(declarations: String, call: String): String? = KotlinCompileCheck.errors(
    mapOf(
      "P.kt" to """
        package probe
        class M
        class R1
        class R2
        class R3
        class R4
        $declarations
        fun use(m: M) { $call }
      """.trimIndent() + "\n",
    ),
  )

  private val plain = """
    fun M.f(spec: Int = 0): R1 = R1()
    fun M.f(spec: Int = 0, alignment: String = ""): R2 = R2()
  """.trimIndent()

  private val withStubs = plain + "\n" + """
    @Deprecated("no", level = DeprecationLevel.ERROR)
    fun M.f(spec: Int = 0, listener: (() -> Unit)? = null): R3 = R3()
    @Deprecated("no", level = DeprecationLevel.ERROR)
    fun M.f(spec: Int = 0, alignment: String = "", listener: (() -> Unit)? = null): R4 = R4()
  """.trimIndent()

  @Test fun animateContentSizeShapedOverloadsResolveAsTheRecognizerDoes() {
    // Recorded from the compiler (2026-12-10): the call compiles and takes the overload that leaves fewer defaults unused,
    // the one with the fewest parameters, with or without the error-level stubs the generator adds.
    for ((label, declarations) in listOf("two" to plain, "withStubs" to withStubs)) {
      assertEquals(null, probe(declarations, "val x: R1 = M().f()"), "$label: `f()` is the one-parameter overload")
      assertTrue(probe(declarations, "val x: R2 = M().f()") != null, "$label: `f()` is not the two-parameter overload")
    }
  }

  /**
   * Kotlin 2 also accepts a `padding()`-shaped pair (`g(h, v)` against `g(s, t, e, b)`: the one with fewer unused defaults wins).
   * MS4-29d: the recognizer follows it (ComposeIngestTest pins `padding()` as the one with fewer unused defaults, #2) where the
   * candidates' shared parameter names have equal types. Recorded so a change shows here.
   */
  /** MS4-29d: the `AsyncImage` shape: two required parameters, then the overloads differ by an inserted `placeholder`/`error` pair. */
  @Test fun anAsyncImageShapedPairTakesTheOverloadWithFewerUnusedDefaults() {
    val declarations = """
      class P
      fun M.a(model: Any?, cd: String?, modifier: Int = 0, alignment: Int = 0, scale: Int = 0, alpha: Float = 1f): R1 = R1()
      fun M.a(model: Any?, cd: String?, modifier: Int = 0, placeholder: P? = null, error: P? = null, alignment: Int = 0, scale: Int = 0, alpha: Float = 1f): R2 = R2()
    """.trimIndent()
    assertEquals(null, probe(declarations, "val x: R1 = M().a(\"m\", null)"))
    assertTrue(probe(declarations, "val x: R2 = M().a(\"m\", null)") != null)
    assertEquals(null, probe(declarations, "val x: R1 = M().a(\"m\", null, modifier = 1, scale = 2)"))
  }

  @Test fun aPaddingShapedPairAlsoCompilesWithTheCallInTheCompiler() {
    assertEquals(
      null,
      probe("fun M.g(h: Int = 0, v: Int = 0): R1 = R1()\nfun M.g(s: Int = 0, t: Int = 0, e: Int = 0, b: Int = 0): R2 = R2()", "val x: R1 = M().g()"),
    )
  }
}
