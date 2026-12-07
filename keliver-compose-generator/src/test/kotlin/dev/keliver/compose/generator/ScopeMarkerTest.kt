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
    val scopes = guestScopes().filter { it.fq.startsWith("dev.keliver.compose.foundation.layout.") || it.fq.startsWith("dev.keliver.compose.foundation.lazy") }
    assertTrue(scopes.size >= 6, "found the layout and lazy scopes: $scopes")
    for (s in scopes) {
      val composeFq = s.fq.removePrefix("dev.keliver.compose.").let { "androidx.compose.$it" }
      val expected = api.dslMarker(composeFq)?.let { "dev.keliver.compose." + it.removePrefix("androidx.compose.") }
      assertEquals(expected, s.marker, "${s.fq}: the guest's marker equals Compose's (${api.dslMarker(composeFq)})")
    }
    // Compose's layout scopes carry the layout marker; its lazy item scope the lazy one, not the layout one.
    assertEquals("dev.keliver.compose.foundation.layout.LayoutScopeMarker", scopes.first { it.fq.endsWith(".layout.RowScope") }.marker)
    assertEquals("dev.keliver.compose.foundation.lazy.LazyScopeMarker", scopes.first { it.fq.endsWith(".lazy.LazyItemScope") }.marker)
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
    val markerDecl = Regex("""@DslMarker\n(?:@Target\([^\n]*\)\n)?public annotation class LayoutScopeMarker""").find(layout)?.value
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
    assertTrue(errors.any { "colOnly" in it || "DSL" in it || "implicit receiver" in it }, "the outer receiver is refused behind Row: $errors")
  }
}
