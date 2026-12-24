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
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/** MS4-23 (design §33): the ComposeApi constants each generation writes, and the checked-in ones. */
class ComposeApiTest {
  private val root = File("root.json")

  private fun lockLevel(file: String) = Json.parseToJsonElement(File(file).readText()).jsonObject.getValue("level").jsonPrimitive.int

  private val constant = Regex("""const val (\w+): \w+ = "?([^"\n]+)"?""")

  /** The constants of [file]'s `ComposeApi` (core's file also holds `ExtrasApi`, read by [extrasConstants]). */
  private fun constants(file: String) = constantsIn(File(file).readText().substringBefore("public object ExtrasApi"))

  private fun extrasConstants(file: String) = constantsIn(File(file).readText().substringAfter("public object ExtrasApi", ""))

  private fun constantsIn(text: String) = constant.findAll(text).associate { it.groupValues[1] to it.groupValues[2] }

  @Test fun aProductGroupIsKeyedByItsTagInTheRootAndThePrototypeGetsNone() {
    val tags = listOf("core", "coil", "material3-pickers", "material3-overlays", "rich").associateWith { group ->
      val config = loadConfig(configFile("$group.json"))
      composeApiFiles(config, 7, root).guest.values.singleOrNull()?.let { text -> constant.findAll(text).associate { it.groupValues[1] to it.groupValues[2] }["KEY"] }
    }
    assertEquals(mapOf("core" to "10", "coil" to "17", "material3-pickers" to "18", "material3-overlays" to "19", "rich" to null), tags)
    assertTrue(composeApiFiles(loadConfig(File("core.json")), 7, null).guest.isEmpty(), "no root config, no constants")
  }

  @Test fun theFilesTakeNamesTheirRunsAlreadyOwn() {
    val pickers = composeApiFiles(loadConfig(File("material3-pickers.json")), 2, root)
    assertEquals(setOf("dev/keliver/compose/material3pickers/api/GeneratedPickers.kt"), pickers.guest.keys)
    assertEquals(setOf("dev/keliver/compose/material3pickers/composeui/api/Generated.kt"), pickers.host.keys)
    val guest = pickers.guest.values.single()
    assertTrue("package dev.keliver.compose.material3pickers.api\n" in guest)
    assertTrue("public const val MANIFEST_ITEM: String = \"keliver.compose[18@2]\"" in guest, guest)
    assertTrue("MANIFEST_ITEM" !in pickers.host.values.single(), "the host needs no manifest item")
  }

  @Test fun theCheckedInConstantsCarryEachLocksLevel() {
    val modules = mapOf(
      "core" to "keliver-compose-core",
      "coil" to "keliver-compose-coil",
      "material3-pickers" to "keliver-compose-material3-pickers",
      "material3-overlays" to "keliver-compose-material3-overlays",
    )
    for ((group, module) in modules) {
      val config = loadConfig(File("$group.json"))
      val dir = ComposeApiEmit.dir(config.schemaPackage)
      val level = "${lockLevel("$group.lock.json")}"
      val guest = constants("../$module-compose/src/commonMain/kotlin/$dir/api/Generated${config.guestFileSuffix}.kt")
      val host = constants("../$module-composeui/src/commonMain/kotlin/$dir/composeui/api/Generated.kt")
      assertEquals(level, guest["LEVEL"], group)
      assertEquals(level, host["LEVEL"], group)
      assertEquals(ComposeApiEmit.manifestItem(guest.getValue("KEY"), level.toInt()), guest["MANIFEST_ITEM"], group)
    }
    val values = "${lockLevel("values.lock.json")}"
    assertEquals(mapOf("KEY" to "values", "LEVEL" to values, "MANIFEST_ITEM" to "keliver.compose[values@$values]"), constants("../keliver-compose-calls/src/commonMain/kotlin/dev/keliver/calls/api/GeneratedCalls.kt"))
    assertEquals(mapOf("KEY" to "values", "LEVEL" to values), constants("../keliver-compose-calls-composeui/src/commonMain/kotlin/dev/keliver/calls/composeui/api/GeneratedReplay.kt"))
    // An app's components group, at tag 100 and its own lock's level (the §27 hook).
    val app = "${lockLevel("../app-components-fixture/components/keliver-app.lock.json")}"
    assertEquals("keliver.compose[100@$app]", constants("../app-components-fixture/compose/src/commonMain/kotlin/example/app/schema/api/Generated.kt")["MANIFEST_ITEM"])
    assertEquals(app, constants("../app-components-fixture/composeui/src/commonMain/kotlin/example/app/schema/composeui/api/Generated.kt")["LEVEL"])
  }

  @Test fun aKeyIsATagExtrasOrValues() {
    for (ok in listOf("1", "10", "100", "2000", "values", "extras")) ComposeApiEmit.checkKey(ok)
    for (bad in listOf("0", "010", "2001", "core", "", "-1", "extra", "Extras")) assertFailsWith<IllegalArgumentException>(bad) { ComposeApiEmit.checkKey(bad) }
    assertFailsWith<IllegalArgumentException> { ComposeApiEmit.guest("", "p", "p", "w", "10", 0) }
    assertFailsWith<IllegalArgumentException> { ComposeApiEmit.guestExtras(0) }
  }

  /** MS4-23 (design §33.2): core's run (and only core's) writes `ExtrasApi` beside `ComposeApi`, in the same two files. */
  @Test fun coresFilesCarryTheExtrasLevel() {
    val core = composeApiFiles(loadConfig(File("core.json")), 27, root, extrasLevel = 3)
    val guest = core.guest.values.single()
    assertTrue("public object ComposeApi {" in guest && "public object ExtrasApi {" in guest, guest)
    assertEquals(mapOf("KEY" to "extras", "LEVEL" to "3", "MANIFEST_ITEM" to "keliver.compose[extras@3]"), constantsIn(guest.substringAfter("public object ExtrasApi")))
    assertEquals("keliver.compose[10@27]", constantsIn(guest.substringBefore("public object ExtrasApi"))["MANIFEST_ITEM"])
    val host = core.host.values.single()
    assertEquals(mapOf("KEY" to "extras", "LEVEL" to "3"), constantsIn(host.substringAfter("public object ExtrasApi")))
    // Without an extras level (every other group) the files are as before.
    assertTrue("ExtrasApi" !in composeApiFiles(loadConfig(File("core.json")), 27, root).guest.values.single())
    assertTrue("ExtrasApi" !in composeApiFiles(loadConfig(File("coil.json")), 2, root).guest.values.single())
  }

  @Test fun theCheckedInExtrasConstantsCarryTheExtrasLocksLevel() {
    val level = "${lockLevel("core-extras.lock.json")}"
    assertEquals(
      mapOf("KEY" to "extras", "LEVEL" to level, "MANIFEST_ITEM" to "keliver.compose[extras@$level]"),
      extrasConstants("../keliver-compose-core-compose/src/commonMain/kotlin/dev/keliver/compose/core/api/Generated.kt"),
    )
    assertEquals(
      mapOf("KEY" to "extras", "LEVEL" to level),
      extrasConstants("../keliver-compose-core-composeui/src/commonMain/kotlin/dev/keliver/compose/core/composeui/api/Generated.kt"),
    )
  }
}
