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
package dev.keliver.compose.googlesamples

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class EmitTest {
  private val a = """
    /*
     * Copyright 2021 The Android Open Source Project
     */
    @file:OptIn(ExperimentalFoundationApi::class)

    package androidx.compose.foundation.samples

    import androidx.annotation.Sampled
    import androidx.compose.foundation.ExperimentalFoundationApi
    import androidx.compose.foundation.layout.Column
    import androidx.compose.foundation.layout.Layout
    import androidx.compose.material.Text
    import androidx.compose.material.icons.Icons
    import androidx.compose.runtime.Composable
    import androidx.compose.runtime.getValue
    import androidx.compose.runtime.mutableStateOf
    import androidx.compose.runtime.remember
    import androidx.compose.ui.unit.times
    import androidx.compose.ui.util.fastForEach

    @Sampled
    @Composable
    fun Good() {
      val v by remember { mutableStateOf(1) }
      Column { Label("x${'$'}v") }
    }

    @Sampled
    @Composable
    fun Bad(modifier: Modifier) {
      Layout()
    }

    @Sampled
    fun NotComposable() = Unit

    @Composable
    private fun Label(text: String) = Text(text)

    private fun unused() = Icons
  """.trimIndent()

  private val b = """
    package androidx.compose.foundation.samples

    @Composable
    private fun Label(text: String) = Unit

    @Composable
    fun Shared() = Unit
  """.trimIndent()

  private val samples = Samples.of(
    listOf(
      Triple("foundation", "androidx/compose/foundation/samples/A.kt", a),
      Triple("foundation", "androidx/compose/foundation/samples/B.kt", b),
    ),
  )

  private fun decl(name: String, file: String = "A.kt") = samples.declarations.single { it.name == name && it.file.fileName == file }

  @Test fun readsTheSamplesAndWhichARunnable() {
    assertEquals(listOf("Good", "Bad", "NotComposable"), samples.samples.map { it.name })
    assertEquals(listOf("foundation/A.kt/Good", "foundation/A.kt/Bad", "foundation/A.kt/NotComposable"), samples.samples.map { it.key })
    assertTrue(decl("Good").runnable)
    assertFalse(decl("Bad").runnable, "a required parameter")
    assertFalse(decl("NotComposable").runnable, "not @Composable")
    assertEquals(21, decl("Good").line)
  }

  @Test fun theClosureFollowsNamesAndPrivacy() {
    val closure = samples.closure(listOf(decl("Good")))
    // Label from its own file, never B.kt's private one; nothing unreferenced.
    assertEquals(setOf(decl("Good"), decl("Label")), closure)
  }

  @Test fun anEmittedCopyKeepsOnlyWhatTheKeptDeclarationsUse() {
    val kept = samples.closure(listOf(decl("Good")))
    val guest = Emit.files(samples, kept, Copy.Guest).single()
    assertEquals("guest/foundation/androidx/compose/foundation/samples/A.kt", guest.relativePath)
    val text = guest.text
    assertTrue("package dev.keliver.compose.foundation.samples" in text, text)
    assertTrue("@file:OptIn(ExperimentalFoundationApi::class)" in text, text)
    assertTrue("import dev.keliver.compose.foundation.ExperimentalFoundationApi" in text, text)
    assertTrue("import dev.keliver.compose.material3.Text" in text, "Material 2 swapped to 3, then rewritten: $text")
    assertTrue("import androidx.compose.runtime.getValue" in text, "a delegate's operator import stays: $text")
    assertFalse("Layout" in text, "an import only the dropped sample used goes: $text")
    assertFalse("times" in text, "an operator import no kept declaration uses goes: $text")
    assertFalse("Icons" in text, "unreachable declarations go: $text")
    assertFalse("fastForEach" in text, text)
    // Every line has its owner.
    val lines = text.split('\n')
    val goodLine = lines.indexOfFirst { it.startsWith("fun Good") } + 1
    assertEquals(decl("Good"), (guest.ownerOf(goodLine) as LineOwner.Of).declaration)
    val importLine = lines.indexOfFirst { "material3.Text" in it } + 1
    assertEquals("Text", (guest.ownerOf(importLine) as LineOwner.ImportOf).import.visibleName)
  }

  @Test fun theNativeCopyOnlySwapsMaterial2() {
    val native = Emit.files(samples, setOf(decl("Good"), decl("Label")), Copy.Native).single().text
    assertTrue("package androidx.compose.foundation.samples" in native)
    assertTrue("import androidx.compose.material3.Text" in native)
    assertTrue("import androidx.compose.foundation.layout.Column" in native)
  }

  @Test fun theRewrite() {
    assertEquals("import dev.keliver.compose.ui.Modifier", Rewrite.apply("import androidx.compose.ui.Modifier", Copy.Guest))
    assertEquals("import androidx.compose.runtime.remember", Rewrite.apply("import androidx.compose.runtime.remember", Copy.Guest))
    assertEquals("import androidx.compose.ui.util.fastForEach", Rewrite.apply("import androidx.compose.ui.util.fastForEach", Copy.Guest))
    assertEquals("import androidx.compose.ui.geometry.Offset", Rewrite.apply("import androidx.compose.ui.geometry.Offset", Copy.Guest))
    assertEquals("import dev.keliver.compose.material.icons.Icons", Rewrite.apply("import androidx.compose.material.icons.Icons", Copy.Guest))
    assertEquals("import dev.keliver.compose.material3.Button", Rewrite.apply("import androidx.compose.material.Button", Copy.Guest))
    assertEquals("import androidx.compose.material3.Button", Rewrite.apply("import androidx.compose.material.Button", Copy.Native))
    assertEquals("androidx.annotation.Sampled", Rewrite.apply("androidx.annotation.Sampled", Copy.Guest))
  }

  @Test fun theRegistryListsBothCopiesInOrder() {
    val text = Emit.registry(listOf(decl("Good")), "a.b", "a.Entry")
    assertTrue("internal val nativeGoogleSamples: List<a.Entry> = listOf(\n  a.Entry(\"google:foundation/Good\") { androidx.compose.foundation.samples.Good() },\n)" in text, text)
    assertTrue("internal val guestGoogleSamples: List<a.Entry> = listOf(\n  a.Entry(\"google:foundation/Good\") { dev.keliver.compose.foundation.samples.Good() },\n)" in text, text)
  }
}
