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
import dev.keliver.portal.cycleDiagnostic
import dev.keliver.portal.onDependencyCycle
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/**
 * U33: ingest now decodes escapes, so a component default can hold a real
 * newline. The hand-written /components JSON must stay valid: the editor parses
 * it in one piece and drops EVERY project component when it fails.
 */
class ComponentsJsonTest {
  @Test fun defaultsWithControlCharactersStayValidJson() {
    val dir = Files.createTempDirectory("components-json").toFile()
    try {
      dir.resolve("Note.kt").writeText(
        """
        import androidx.compose.runtime.Composable
        import dev.keliver.material.compose.StyledText

        @Composable
        fun Note(
          title: String = "two\nlines \"quoted\"",
          tags: List<String> = listOf("a\tb"),
        ) {
          StyledText(text = title)
        }
        """.trimIndent(),
      )
      Components.rebuild("json-test", dir)
      val json = Json.parseToJsonElement(Components.toJson("json-test")).jsonArray
      val defaults = json.single().jsonObject.getValue("defaults").jsonObject
      assertEquals("two\nlines \"quoted\"", defaults.getValue("title").jsonPrimitive.content)
      // A list default is not recorded today (null); a non-primitive default is written
      // as an escaped JSON string if it ever is.
    } finally {
      dir.deleteRecursively()
    }
  }

  /**
   * MS4-30 follow-up (decision 8): a transparent component of Compose-shaped code ships its recognized body (`docBody`,
   * a DocNode tree with the parameter as a binding) for the generated canvas; an opaque one (here: a Color parameter its
   * body reads) ships none, with the recognizer's diagnostic; a component of the legacy grammar ships none either.
   */
  @Test fun composeComponentsShipTheirDocBodyAndOpaqueOnesTheirDiagnostic() {
    val dir = Files.createTempDirectory("components-json").toFile()
    try {
      val imports = """
        import androidx.compose.runtime.Composable
        import dev.keliver.compose.foundation.layout.Box
        import dev.keliver.compose.material3.Text
        import dev.keliver.compose.ui.graphics.Brush
        import dev.keliver.compose.ui.graphics.Color
      """.trimIndent()
      dir.resolve("CountPill.kt").writeText(
        """
        $imports

        @Composable
        fun CountPill(label: String) {
          Box {
            Text(text = label)
          }
        }
        """.trimIndent(),
      )
      dir.resolve("Tinted.kt").writeText(
        """
        $imports

        @Composable
        fun Tinted(label: String, tint: Brush) {
          Box {
            Text(text = label, color = tint)
          }
        }
        """.trimIndent(),
      )
      dir.resolve("Colored.kt").writeText(
        """
        $imports

        @Composable
        fun Colored(label: String, tint: Color = Color(0xFF112233)) {
          Box {
            Text(text = label, color = tint)
          }
        }
        """.trimIndent(),
      )
      Components.rebuild("json-doc", dir)
      val byName = Json.parseToJsonElement(Components.toJson("json-doc")).jsonArray.associateBy { it.jsonObject.getValue("name").jsonPrimitive.content }
      val pill = byName.getValue("CountPill").jsonObject
      assertTrue("docBody" in pill, pill.toString())
      val doc = pill.getValue("docBody").jsonObject
      assertTrue(doc.getValue("type").jsonPrimitive.content.contains("Box#"), doc.toString())
      assertTrue(doc.toString().contains("\"field\":\"label\""), "the parameter is a binding: $doc")
      val tinted = byName.getValue("Tinted").jsonObject
      val colored = byName.getValue("Colored").jsonObject
      assertTrue("docBody" in colored, "a Color parameter is a binding now (MS4-30): $colored")
      assertTrue(colored.getValue("defaults").jsonObject.getValue("tint").jsonPrimitive.content.isNotEmpty(), "its default is the wire JSON: $colored")
      assertFalse("docBody" in tinted, "an opaque body is not shipped")
      assertFalse(tinted.getValue("transparent").jsonPrimitive.content.toBoolean(), tinted.toString())
      assertTrue(tinted.getValue("diagnostic").jsonPrimitive.content.contains("opaque"), tinted.toString())
    } finally {
      dir.deleteRecursively()
    }
  }

  /**
   * A component that declares `modifier: Modifier` is expanded by the canvas (its docBody ships) when its body does not
   * forward it; the instance's modifiers then wrap the expansion. A body that FORWARDS it to one widget
   * (`Box(modifier = modifier)`) is expanded too (MS4-30: the widget carries `portal.forwardsModifier` and the canvas puts the
   * instance's modifiers on it); one that forwards it to two widgets is opaque, ships a diagnostic and no body, and the canvas
   * draws the placeholder (with the instance's modifiers on it).
   */
  @Test fun aModifierParameterIsExpandedWhenNotForwardedAndOpaqueWhenForwarded() {
    val dir = Files.createTempDirectory("components-json").toFile()
    try {
      val imports = """
        import androidx.compose.runtime.Composable
        import dev.keliver.compose.foundation.layout.Box
        import dev.keliver.compose.material3.Text
        import dev.keliver.compose.ui.Modifier
      """.trimIndent()
      dir.resolve("Plain.kt").writeText(
        """
        $imports

        @Composable
        fun Plain(label: String, modifier: Modifier = Modifier) {
          Box {
            Text(text = label)
          }
        }
        """.trimIndent(),
      )
      dir.resolve("Forwarding.kt").writeText(
        """
        $imports

        @Composable
        fun Forwarding(label: String, modifier: Modifier = Modifier) {
          Box(modifier = modifier) {
            Text(text = label)
          }
        }
        """.trimIndent(),
      )
      dir.resolve("ForwardingTwice.kt").writeText(
        """
        $imports

        @Composable
        fun ForwardingTwice(label: String, modifier: Modifier = Modifier) {
          Box(modifier = modifier) {
            Text(text = label, modifier = modifier)
          }
        }
        """.trimIndent(),
      )
      Components.rebuild("json-modifier", dir)
      val byName = Json.parseToJsonElement(Components.toJson("json-modifier")).jsonArray.associateBy { it.jsonObject.getValue("name").jsonPrimitive.content }
      val plain = byName.getValue("Plain").jsonObject
      assertTrue("docBody" in plain, "a component that takes a modifier and does not forward it is expanded: $plain")
      assertTrue(plain.getValue("paramTypes").jsonObject.containsKey("modifier"), plain.toString())
      val forwarding = byName.getValue("Forwarding").jsonObject
      assertTrue("docBody" in forwarding, "a modifier forwarded to one widget is expanded (MS4-30): $forwarding")
      assertTrue(forwarding.getValue("docBody").toString().contains("portal.forwardsModifier"), "the widget that receives it is marked: $forwarding")
      val twice = byName.getValue("ForwardingTwice").jsonObject
      assertFalse("docBody" in twice, "a modifier forwarded to two widgets is opaque (a placeholder): $twice")
      assertTrue(twice.getValue("diagnostic").jsonPrimitive.content.contains("forwarded to two widgets"), twice.toString())
    } finally {
      dir.deleteRecursively()
    }
  }

  @Test fun parameterTypesAreListed() {
    val dir = Files.createTempDirectory("components-json").toFile()
    try {
      dir.resolve("InfoCard.kt").writeText(
        """
        import androidx.compose.runtime.Composable
        import dev.keliver.Modifier
        import dev.keliver.layout.compose.Column

        @Composable
        fun InfoCard(title: String, modifier: Modifier = Modifier) {
          Column(modifier = modifier) {}
        }
        """.trimIndent(),
      )
      Components.rebuild("json-types", dir)
      val card = Json.parseToJsonElement(Components.toJson("json-types")).jsonArray.single().jsonObject
      val types = card.getValue("paramTypes").jsonObject
      assertEquals("String", types.getValue("title").jsonPrimitive.content)
      assertEquals("Modifier", types.getValue("modifier").jsonPrimitive.content)
      assertEquals(true, card.getValue("transparent").jsonPrimitive.content.toBoolean())
    } finally {
      dir.deleteRecursively()
    }
  }

  /** Round-2 nit 2: the cycle flag is one shared spelling (portal-core), read back structurally. */
  @Test fun componentsOnACycleCarryTheSharedCycleFlag() {
    val dir = Files.createTempDirectory("components-cycle").toFile()
    try {
      fun comp(name: String, calls: String?) = dir.resolve("$name.kt").writeText(
        """
        import androidx.compose.runtime.Composable
        import dev.keliver.layout.compose.Column
        import dev.keliver.material.compose.StyledText

        @Composable
        fun $name(label: String) {
          Column {
            StyledText(text = label)
            ${calls?.let { "$it(label = label)" } ?: ""}
          }
        }
        """.trimIndent(),
      )
      comp("Ping", "Pong")
      comp("Pong", "Ping")
      comp("Solo", null)
      val reg = Components.rebuild("cycle-test", dir)
      assertTrue(reg.spec("Ping")!!.onDependencyCycle, reg.spec("Ping").toString())
      assertTrue(reg.spec("Pong")!!.onDependencyCycle)
      assertFalse(reg.spec("Solo")!!.onDependencyCycle)
      // What the editor receives in /components is the same spelling.
      val ping = Json.parseToJsonElement(Components.toJson("cycle-test")).jsonArray
        .single { it.jsonObject.getValue("name").jsonPrimitive.content == "Ping" }
      assertEquals(cycleDiagnostic("Ping"), ping.jsonObject.getValue("diagnostic").jsonPrimitive.content)
    } finally {
      dir.deleteRecursively()
    }
  }
}
