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
package dev.keliver.compose.generator

import java.io.ByteArrayOutputStream
import java.io.File
import java.io.PrintStream
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import org.jetbrains.kotlin.cli.jvm.K2JVMCompiler

/**
 * MS4-17g (design §31): each generated guest scope carries the DSL marker its Compose scope has, read from Compose's class
 * files, so an outer receiver used behind an inner scope of the same marker fails in the guest as it does in Compose.
 */
class ScopeMarkerTest {
  private val classpath = (System.getProperty("keliver.composeApi") ?: error("the test task passes keliver.composeApi")).split(File.pathSeparator).map(::File)
  private val api by lazy { ApiReader(classpath) }
  private val guestRoot = File("../keliver-compose-core-compose/src/commonMain/kotlin")

  /** Every `public interface <Name>` of a generated guest file, with the marker annotation line above it (or null), by package. */
  private data class GuestScope(val fq: String, val marker: String?)

  private fun guestScopes(): List<GuestScope> = guestRoot.walkTopDown().filter { it.name == "Generated.kt" }.flatMap { f ->
    val text = f.readText()
    val pkg = Regex("""^package (\S+)""", RegexOption.MULTILINE).find(text)!!.groupValues[1]
    // Only the scopes the generator writes (the doc line `The guest's …`), not the placeholders of unrelated scopes.
    Regex("""/\*\* The guest's `[\w.]+`[^\n]*\n((?:@[\w.]+\n)*)public interface (\w+Scope)\b""").findAll(text).map { m ->
      val marker = Regex("""@([\w.]*ScopeMarker)\n""").find(m.groupValues[1])?.groupValues?.get(1)
      GuestScope("$pkg.${m.groupValues[2]}", marker)
    }
  }.toList()

  @Test fun everyGeneratedScopeHasComposesOwnMarkerOrNone() {
    // Every scope the generator writes, in every package (layout, lazy, animation, material3's rows, labels and tooltips, …).
    val scopes = guestScopes()
    assertTrue(scopes.size >= 12, "found the generated scopes: ${scopes.map { it.fq }}")
    assertTrue(scopes.any { it.fq.startsWith("dev.keliver.compose.material3.") }, "the material3 scopes are checked too")
    for (s in scopes) {
      val composeFq = s.fq.removePrefix("dev.keliver.compose.").let { "androidx.compose.$it" }
      val expected = api.dslMarker(composeFq)?.let { "dev.keliver.compose." + it.removePrefix("androidx.compose.") }
      assertEquals(expected, s.marker, "${s.fq}: the guest's marker equals Compose's (${api.dslMarker(composeFq)})")
    }
    // The expectations written out, so a marker jar that dropped off the classpath (both sides null) cannot pass: Compose's layout scopes
    // carry the layout marker; each lazy item scope its own family's.
    fun marker(suffix: String) = scopes.first { it.fq.endsWith(suffix) }.marker
    assertEquals("dev.keliver.compose.foundation.layout.LayoutScopeMarker", marker(".layout.RowScope"))
    assertEquals("dev.keliver.compose.foundation.layout.LayoutScopeMarker", marker(".layout.ColumnScope"))
    assertEquals("dev.keliver.compose.foundation.layout.LayoutScopeMarker", marker(".layout.BoxScope"))
    assertEquals("dev.keliver.compose.foundation.lazy.LazyScopeMarker", marker(".lazy.LazyItemScope"))
    assertEquals("dev.keliver.compose.foundation.lazy.grid.LazyGridScopeMarker", marker(".grid.LazyGridItemScope"))
    assertEquals("dev.keliver.compose.foundation.lazy.staggeredgrid.LazyStaggeredGridScopeMarker", marker(".staggeredgrid.LazyStaggeredGridItemScope"))
  }

  /** The hand-written `PagerScope` and `KeyboardActionScope` carry a marker exactly when Compose's do (neither does today). */
  @Test fun theOtherHandWrittenScopesCarryAMarkerExactlyWhenComposesDo() {
    val hand = mapOf(
      "foundation/pager/PagerDsl.kt" to ("androidx.compose.foundation.pager.PagerScope" to "PagerScope"),
      "foundation/text/KeyboardActions.kt" to ("androidx.compose.foundation.text.KeyboardActionScope" to "KeyboardActionScope"),
    )
    for ((path, scopeAndName) in hand) {
      val (scope, name) = scopeAndName
      val text = File(guestRoot, "dev/keliver/compose/$path").readText()
      val annotated = Regex("""@\w*ScopeMarker[^\n]*\npublic interface $name\b""").containsMatchIn(text)
      assertEquals(api.dslMarker(scope) != null, annotated, "$path: $name carries a marker exactly when Compose's does (${api.dslMarker(scope)})")
    }
  }

  @Test fun aScopeComposeGivesNoMarkerIsGeneratedWithNone() {
    assertNull(api.dslMarker("androidx.compose.animation.AnimatedVisibilityScope"), "Compose's AnimatedVisibilityScope has no DSL marker")
    val s = guestScopes().first { it.fq == "dev.keliver.compose.animation.AnimatedVisibilityScope" }
    assertNull(s.marker, "so the guest's has none")
  }

  @Test fun theHandWrittenLazyScopesCarryComposesMarkers() {
    val hand = mapOf(
      "foundation/lazy/LazyDsl.kt" to ("androidx.compose.foundation.lazy.LazyListScope" to "LazyScopeMarker"),
      "foundation/lazy/grid/LazyGridDsl.kt" to ("androidx.compose.foundation.lazy.grid.LazyGridScope" to "LazyGridScopeMarker"),
      "foundation/lazy/staggeredgrid/LazyStaggeredGridDsl.kt" to ("androidx.compose.foundation.lazy.staggeredgrid.LazyStaggeredGridScope" to "LazyStaggeredGridScopeMarker"),
    )
    for ((path, scopeAndMarker) in hand) {
      val (scope, marker) = scopeAndMarker
      assertEquals(marker, api.dslMarker(scope)?.substringAfterLast('.'), "$scope's marker in Compose")
      val text = File(guestRoot, "dev/keliver/compose/$path").readText()
      assertTrue(Regex("""@$marker[^\n]*\npublic interface ${scope.substringAfterLast('.')}\b""").containsMatchIn(text), "$path annotates ${scope.substringAfterLast('.')} with @$marker")
    }
  }

  /**
   * The fixture: the generated marker declaration and the generated annotation line of `RowScope` and `ColumnScope` on two
   * minimal scopes. An outer receiver's member used inside an inner scope's lambda fails; the same call through an explicit
   * label, and a member of the innermost scope, compile (as in Compose).
   */
  @Test fun anOuterReceiverBehindAnInnerScopeOfTheSameMarkerFailsAndAnExplicitOneCompiles() {
    val layout = File(guestRoot, "dev/keliver/compose/foundation/layout/Generated.kt").readText()
    val markerDecl = Regex("""@DslMarker\npublic annotation class LayoutScopeMarker""").find(layout)?.value
    assertTrue(markerDecl != null, "the generated guest declares LayoutScopeMarker as a @DslMarker")
    fun annotationOf(scope: String) = Regex("""@(dev\.keliver\.compose\.foundation\.layout\.LayoutScopeMarker)\npublic interface $scope\b""").find(layout)?.groupValues?.get(1)
      ?: error("the generated $scope has no marker")

    fun compile(body: String): List<String> {
      val dir = Files.createTempDirectory("keliver-marker").toFile()
      try {
        val src = File(dir, "fixture.kt")
        src.writeText(
          """
          package dev.keliver.compose.foundation.layout
          ${markerDecl!!.replace("public ", "")}
          @${annotationOf("RowScope")}
          interface RowScope { fun rowOnly() }
          @${annotationOf("ColumnScope")}
          interface ColumnScope { fun colOnly() }
          fun Row(content: RowScope.() -> Unit) {}
          fun Column(content: ColumnScope.() -> Unit) {}
          $body
          """.trimIndent(),
        )
        val stdlib = kotlin.Unit::class.java.protectionDomain.codeSource.location.path
        val err = ByteArrayOutputStream()
        K2JVMCompiler().exec(PrintStream(err), "-no-stdlib", "-no-reflect", "-nowarn", "-classpath", stdlib, "-d", File(dir, "out").path, src.path)
        return err.toString().lines().filter { ": error: " in it }
      } finally {
        dir.deleteRecursively()
      }
    }

    // What Compose allows: each scope's own member, and an outer member through its label.
    assertEquals(emptyList(), compile("fun ok() { Column { colOnly(); Row { rowOnly(); this@Column.colOnly() } } }"), "allowed in Compose, so in the guest")
    // What Compose refuses: the outer ColumnScope's member from inside Row.
    val errors = compile("fun bad() { Column { Row { colOnly() } } }")
    // The DSL-marker error is the one about the implicit receiver ("cannot be called in this context with an implicit receiver"): an
    // unresolved reference to `colOnly` would also mention it, so the wording is what ties the failure to the marker.
    assertTrue(errors.any { "cannot be called in this context with an implicit receiver" in it }, "the outer receiver is refused as a DSL violation behind Row: $errors")
    assertTrue(errors.none { "Unresolved reference" in it }, "not an unresolved reference: $errors")
  }
}
