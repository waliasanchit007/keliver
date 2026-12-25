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
package dev.keliver.compose.wire

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * The wire plumbing among the public types a screen can see is `@KeliverGeneratedApi`: a screen that picks one from autocompletion
 * does not compile, and it can change after the API freeze. A type is plumbing by its name ([plumbing]), so a new one with such a name
 * fails here until it is marked, or until it is listed in [schemaTypes] with the reason. So is a function that makes a list's window.
 *
 * Read from the sources (the marker is not kept for reflection), this library's and those of [otherLibraries]; build.gradle declares
 * them as this test's input.
 */
class WirePlumbingIsMarkedTest {
  private val plumbing = Regex(".*(Codec|Wire|Command|Report|Refs|Members|Serializer|Form|Window)")
  private val declaration = Regex("""\s*public (?:(?:abstract|open|sealed|data|value|enum|fun) )*(?:class|object|interface) (\w+).*""")
  private val windowFunction = Regex("""\s*public fun (remember\w*Window)\(.*""")

  /**
   * keliver-nav does not depend on this library: its own marker says the same of its reveal's wire. An error stub (`BackspaceCommand`,
   * a Compose class the generated API does not have) needs none: using it is a compile error already.
   */
  private val marker =
    Regex("""@(?:(?:dev\.keliver\.compose\.wire\.)?KeliverGeneratedApi|ExperimentalKeliverNavApi|(?:dev\.keliver\.compose\.)?KeliverErrorStub)\b""")

  /** What else is on a screen's classpath and has code written by hand. The same list as in build.gradle. */
  private val otherLibraries = listOf(
    "keliver-compose-calls",
    "keliver-compose-coil-compose",
    "keliver-compose-core-compose",
    "keliver-compose-icons-core-compose",
    "keliver-compose-icons-extended-compose",
    "keliver-compose-material3-overlays-compose",
    "keliver-compose-material3-pickers-compose",
    "keliver-nav",
    "keliver-nav-core-frame",
  )

  /**
   * Property types of Keliver's schemas. The Redwood generator writes them into the widget interfaces, and an app that has a schema
   * of its own (app components) generates and compiles such code itself: marked, every such app would have to opt in.
   */
  private val schemaTypes = setOf(
    "AnimationSpecWire",
    "AnnotatedStringWire",
    "CallRecordWire",
    "FloatRangeWire",
    "ImageStateWire",
    "KeyboardActionsWire",
    "LazyListStateWire",
    "PerFrameForm",
    "RemoteObjectWire",
    "RemoteReport",
    "ScrollStateWire",
    "TextFieldValueWire",
    "TransformedTextWire",
  )

  /** The public types in [text] whose name says plumbing, with whether each is marked. */
  private fun plumbingTypes(text: String): List<Pair<String, Boolean>> {
    val found = mutableListOf<Pair<String, Boolean>>()
    var marked = false
    for (line in text.lines()) {
      val name = (declaration.matchEntire(line) ?: windowFunction.matchEntire(line))?.groupValues?.get(1)
      when {
        name != null -> {
          if (plumbing.matches(name)) found += name to (marked || marker.containsMatchIn(line.substringBefore("public ")))
          marked = false
        }
        line.trimStart().startsWith("@") -> if (marker.containsMatchIn(line)) marked = true
        else -> marked = false
      }
    }
    return found
  }

  private fun inThisLibrary() = under(File("src/commonMain/kotlin"))

  private fun under(root: File): List<Pair<String, Boolean>> {
    assertTrue(root.isDirectory, "$root")
    // GeneratedCalls.kt mirrors Compose's own functions and types (`CommitTextCommand`), which are a screen's to use.
    return root.walkTopDown().filter { it.extension == "kt" && it.name != "GeneratedCalls.kt" }.sortedBy { it.path }.toList().flatMap { f ->
      plumbingTypes(f.readText()).map { (name, marked) -> (if (name == "Codec") "${f.name}: Codec" else name) to marked }
    }
  }

  @Test fun everyPlumbingTypeIsMarked() {
    val types = inThisLibrary()
    assertTrue(types.size > 80, "the scan found only ${types.size} plumbing types")
    val unmarked = types.filter { !it.second }.map { it.first }.filter { it !in schemaTypes }
    assertEquals(emptyList(), unmarked, "public wire plumbing without @KeliverGeneratedApi")
  }

  @Test fun everyPlumbingTypeOfTheOtherLibrariesIsMarked() {
    val types = otherLibraries.flatMap { under(File("../$it/src/commonMain/kotlin")) }
    assertTrue("LazyWindow" in types.map { it.first } && "KeliverNavRevealWire" in types.map { it.first }, "$types")
    assertEquals(emptyList(), types.filter { !it.second }.map { it.first }, "public wire plumbing without its marker")
  }

  /** An entry whose type was renamed, removed or marked since would hide the next one with that name. */
  @Test fun everyExemptionIsStillAnUnmarkedType() {
    assertEquals(schemaTypes, inThisLibrary().filter { !it.second }.map { it.first }.filter { it in schemaTypes }.toSet())
  }

  @Test fun aNewUnmarkedTypeIsFound() {
    val source = """
      |@KeliverGeneratedApi
      |public object OldCodec : JsonCodec<Old>("old") {
      |}
      |
      |/** Not marked. */
      |@Serializable
      |public data class NewCommand(val id: Int)
      |
      |public class Holder {
      |  @dev.keliver.compose.wire.KeliverGeneratedApi
      |  public object Codec
      |  public object NestedRefs
      |}
    """.trimMargin()
    assertEquals(listOf("OldCodec" to true, "NewCommand" to false, "Codec" to true, "NestedRefs" to false), plumbingTypes(source))
  }
}
