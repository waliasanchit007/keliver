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

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject

/**
 * MS4-17h (design §40): a call record is a `*Defaults` factory's argument (`TooltipDefaults.rememberTooltipPositionProvider(positioning)`),
 * and the object that holds such a factory is declared by the values owner's guest module, which sees the call-record mirrors.
 * Read from the checked-in generated files (checkComposeApi keeps them fresh).
 */
class CallRecordFactoryArgTest {
  private val guest = File("../keliver-compose-core-compose/src/commonMain/kotlin/dev/keliver/compose/material3/Generated.kt").readText()
  private val values = File("../keliver-compose-values/src/commonMain/kotlin/dev/keliver/compose/material3/GeneratedDefaults.kt").readText()
  private val host = File("../keliver-compose-core-composeui/src/commonMain/kotlin/dev/keliver/compose/core/composeui/Generated.kt").readText()
  private val aliases = File("../keliver-compose-calls/src/commonMain/kotlin/dev/keliver/compose/material3/GeneratedCallAliases.kt").readText()
  private val lock = Json { ignoreUnknownKeys = true }.parseToJsonElement(File("core.lock.json").readText())

  @Test fun theModernProviderTakesTheRecordAsComposeDoes() {
    val fn = guest.substringAfter("public fun rememberTooltipPositionProvider(\n    positioning: dev.keliver.compose.material3.TooltipAnchorPosition,")
    assertTrue(fn.startsWith("\n    spacingBetweenTooltipAndAnchor:"), fn.take(200))
    // It sends the record the guest's mirror holds, as a widget's call-record parameter does (§30).
    assertTrue("args[1] = dev.keliver.compose.wire.defaultsArg(dev.keliver.compose.internal.callRecordWire(positioning))" in fn)
    // The widget API names it: Compose's name under dev.keliver, an alias of the mirror.
    assertTrue("public typealias TooltipAnchorPosition = " in aliases)
    assertTrue("public typealias ExposedDropdownMenuAnchorType = " in aliases)
  }

  @Test fun theHostReplaysTheRecordIntoComposesFactory() {
    assertTrue(
      "call.arg<dev.keliver.compose.wire.CallRecordWire>(1)?.replayAs<androidx.compose.material3.TooltipAnchorPosition>()" in host,
      "the host's branch for the factory replays the guest's record",
    )
    // A record this host cannot make is not a crash: the factory is not made and Compose's default applies where the provider renders.
    val branch = host.lines().first { "replayAs<androidx.compose.material3.TooltipAnchorPosition>()" in it }
    assertTrue("reportMismatchOnce(\"TooltipDefaults.rememberTooltipPositionProvider: 'positioning' not sent" in branch, branch)
  }

  /** The object lives in the guest module (the values module cannot see the mirrors); Compose's own deprecation stays on the three old ones. */
  @Test fun theObjectIsTheGuestModulesAndTheSpacingOnlyProvidersKeepComposesDeprecation() {
    assertTrue("public object TooltipDefaults {" in guest)
    assertFalse("object TooltipDefaults" in values, "values must not declare it a second time")
    val deprecated = Regex("""@Deprecated\("Compose: [^\n]*\n  @androidx\.compose\.runtime\.Composable\n  public fun (remember\w+PositionProvider)\(\n    spacing""").findAll(guest).map { it.groupValues[1] }.toList()
    assertEquals(listOf("rememberPlainTooltipPositionProvider", "rememberRichTooltipPositionProvider", "rememberTooltipPositionProvider"), deprecated)
    // The modern overload is not deprecated.
    val modernAt = guest.indexOf("    positioning: dev.keliver.compose.material3.TooltipAnchorPosition,")
    assertFalse("@Deprecated" in guest.substring(guest.lastIndexOf("/** ", modernAt), modernAt))
  }

  /** The factory is one appended entry in the values owner's lock, after the three existing ones; no tag moved. */
  @Test fun theLockAppendsOneFactoryAndKeepsTheOthers() {
    val factories = lock.jsonObject.getValue("factories").jsonObject
    val keys = factories.keys.filter { "TooltipDefaults#rememberTooltipPositionProvider" in it }
    assertEquals(2, keys.size, keys.toString())
    val modern = keys.single { "positioning" in it }
    assertEquals(101, factories.getValue(modern).jsonObject.getValue("tag").toString().toInt())
    assertEquals("95", factories.getValue("androidx.compose.material3/TooltipDefaults#rememberPlainTooltipPositionProvider(spacingBetweenTooltipAndAnchor:androidx.compose.ui.unit.Dp)").jsonObject.getValue("tag").toString())
  }
}
