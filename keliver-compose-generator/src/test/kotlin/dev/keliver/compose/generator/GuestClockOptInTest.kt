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
import kotlin.test.assertTrue
import org.jetbrains.kotlin.cli.jvm.K2JVMCompiler

/**
 * MS4-21: the guest-clock `Animatable` sits behind an opt-in at ERROR. The compile-fail half, in the
 * ErrorStubsTest style: the marker's own source file (it needs only the stdlib) is compiled with a
 * fixture declaration it marks, and with snippets that use the fixture with and without the opt-in.
 * That the real `Animatable` class and both factories carry the marker is checked on their source.
 * (The guest modules themselves compile with the marker in the build, so a missing opt-in in a
 * module fails there.)
 */
class GuestClockOptInTest {
  private val values = File("../keliver-compose-values/src/commonMain/kotlin/dev/keliver/compose")
  private val marker = File(values, "animation/core/GuestClockedAnimation.kt")

  private fun compile(snippets: String): List<String> {
    val dir = Files.createTempDirectory("keliver-optin").toFile()
    try {
      val fixture = File(dir, "fixture.kt").also {
        it.writeText(
          "package dev.keliver.compose.animation.core\n" +
            "@KeliverGuestClockedAnimation class Animatable<T>(val initial: T)\n" +
            "@KeliverGuestClockedAnimation fun Animatable(initial: Float): Animatable<Float> = Animatable<Float>(initial)\n",
        )
      }
      val use = File(dir, "snippets.kt").also { it.writeText(snippets) }
      val stdlib = kotlin.Unit::class.java.protectionDomain.codeSource.location.path
      val err = ByteArrayOutputStream()
      K2JVMCompiler().exec(
        PrintStream(err), "-no-stdlib", "-no-reflect", "-nowarn", "-classpath", stdlib, "-d", File(dir, "out").path,
        marker.path, fixture.path, use.path,
      )
      return err.toString().lines().filter { ": error: " in it }
    } finally {
      dir.deleteRecursively()
    }
  }

  @Test fun withoutTheOptInTheGuestClockedAnimatableDoesNotCompileAndNamesTheHostClockedAlternative() {
    val errors = compile(
      "package snippets\nimport dev.keliver.compose.animation.core.Animatable\n" +
        "fun factory() { val a = Animatable(0f) }\n" +
        "fun typed(a: Animatable<Float>) {}\n",
    )
    assertTrue(errors.size >= 2, "both the factory and the class must be refused:\n" + errors.joinToString("\n"))
    for (e in errors) {
      assertTrue("animateFloatAsState" in e && "host" in e && "KeliverGuestClockedAnimation" in e, "the message must name the alternative and the opt-in: $e")
    }
  }

  @Test fun withTheOptInItCompiles() {
    assertEquals(
      emptyList(),
      compile(
        "package snippets\nimport dev.keliver.compose.animation.core.Animatable\n" +
          "import dev.keliver.compose.animation.core.KeliverGuestClockedAnimation\n" +
          "@OptIn(KeliverGuestClockedAnimation::class) fun factory() { val a = Animatable(0f) }\n" +
          "@OptIn(KeliverGuestClockedAnimation::class) fun typed(a: Animatable<Float>) {}\n",
      ),
    )
  }

  @Test fun theRealAnimatableAndBothFactoriesCarryTheMarker() {
    val core = File(values, "animation/core/Animatable.kt").readText()
    assertTrue(Regex("""@KeliverGuestClockedAnimation\s+@Stable\s+public class Animatable<""").containsMatchIn(core), "the class")
    assertTrue(Regex("""@KeliverGuestClockedAnimation\s+public fun Animatable\(initialValue: Float""").containsMatchIn(core), "the Float factory")
    val color = File(values, "animation/Animation.kt").readText()
    assertTrue(Regex("""@KeliverGuestClockedAnimation\s+public fun Animatable\(initialValue: Color\)""").containsMatchIn(color), "the Color factory")
    assertTrue("level = RequiresOptIn.Level.ERROR" in marker.readText(), "at ERROR")
  }

  /**
   * The parameters the opt-in's message and the untracked-value report name as animated (the marker
   * file's `ANIMATED_PARAMETERS`) are core.json's `animated` set, by function name: no generated list
   * reaches the guest, so this holds the hand-written one to the configuration.
   */
  @Test fun theNamedAnimatedParametersAreCoreJsonsAnimatedSet() {
    val core = File("core.json").readText()
    val animated = Regex(""""animated"\s*:\s*\[([^\]]*)]""").find(core)!!.groupValues[1]
    val configured = Regex(""""[\w.]+\.(\w+)\(""").findAll(animated).map { it.groupValues[1] }.toSortedSet()
    val source = marker.readText().substringAfter("const val ANIMATED_PARAMETERS")
    val named = Regex("""Modifier\.(\w+)""").findAll(source.substringBefore("\n\n")).map { it.groupValues[1] }.toSortedSet()
    assertTrue(configured.size >= 9, "core.json's animated set was read: $configured")
    assertEquals(configured, named)
  }
}
