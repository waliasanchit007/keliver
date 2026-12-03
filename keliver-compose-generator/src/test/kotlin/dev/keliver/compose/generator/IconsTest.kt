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
import kotlin.test.assertTrue

/** MS4-19: the icon groups' generation, and the checked-in allowlists. */
class IconsTest {
  private fun config(group: String, vararg icons: String) = IconsConfig(
    group = group,
    resolver = "Icons" + group.removePrefix("icons-").replaceFirstChar { it.uppercase() },
    hostPackage = "dev.example.icons.$group",
    artifact = "material-$group",
    icons = icons.toList(),
  )

  @Test fun aGroupWritesAGuestStubPerNameAndAHostTableForExactlyThoseNames() {
    val out = generateIcons(config("icons-core", "Filled.Close", "AutoMirrored.Filled.ArrowBack", "Filled.ArrowBack"))
    assertEquals(
      setOf(
        "dev/keliver/compose/material/icons/filled/GeneratedIconsCore.kt",
        "dev/keliver/compose/material/icons/automirrored/filled/GeneratedIconsCore.kt",
      ),
      out.guest.keys,
    )
    val filled = out.guest.getValue("dev/keliver/compose/material/icons/filled/GeneratedIconsCore.kt")
    assertTrue("ImageVector(\"Filled.Close\")" in filled)
    assertTrue("Icons.Filled.ArrowBack" in filled)
    val host = out.host.getValue("dev/example/icons/icons-core/Generated.kt")
    for (n in listOf("Filled.Close", "AutoMirrored.Filled.ArrowBack", "Filled.ArrowBack")) assertTrue("\"$n\" -> Icons.$n" in host, n)
    assertTrue("else -> null" in host)
    assertTrue("public object IconsCore : IconResolver" in host)
  }

  @Test fun theOutputIsDeterministicWhateverTheListOrder() {
    val a = generateIcons(config("icons-core", "Filled.Close", "Filled.Add"))
    val b = generateIcons(config("icons-core", "Filled.Add", "Filled.Close"))
    assertEquals(a.guest, b.guest)
    assertEquals(a.host, b.host)
  }

  @Test fun aBadThemeNameOrRepeatIsRefused() {
    assertTrue(iconsProblems(config("icons-core", "Sharp.Close")).single().contains("theme"))
    assertTrue(iconsProblems(config("icons-core", "Filled.close")).single().contains("not an icon name"))
    assertTrue(iconsProblems(config("icons-core", "Filled.Close", "Filled.Close")).single().contains("twice"))
    assertEquals(emptyList(), iconsProblems(config("icons-core", "Filled.Close", "AutoMirrored.Filled.ArrowBack")))
  }

  @Test fun aNameThatIsNotInTheMaterialIconsJarsIsRefused() {
    val entries = setOf("androidx/compose/material/icons/filled/CloseKt.class")
    assertEquals(emptyList(), iconsMissing(config("icons-core", "Filled.Close"), entries))
    val missing = iconsMissing(config("icons-core", "Filled.Close", "Filled.NoSuchIcon"), entries).single()
    assertTrue("Filled.NoSuchIcon: no such icon" in missing, missing)
  }

  @Test fun theCheckedInAllowlistsNameRealIconsInTheMaterialIconsJars() {
    val jars = System.getProperty("keliver.iconJars").split(File.pathSeparator).map { File(it) }
    val entries = iconJarEntries(jars)
    for (file in listOf("icons-core.json", "icons-extended.json")) {
      assertEquals(emptyList(), iconsMissing(loadIconsConfig(File(file)), entries), file)
    }
  }

  @Test fun theGeneratorTaskRefusesATypoWithAClearMessage() {
    val dir = kotlin.io.path.createTempDirectory("icons-typo").toFile()
    try {
      val cfg = File(dir, "icons-core.json")
      cfg.writeText("""{"group":"icons-core","resolver":"IconsCore","hostPackage":"dev.example.icons","artifact":"material-icons-core","icons":["Filled.NoSuchIcon"]}""")
      val jars = System.getProperty("keliver.iconJars")
      val problems = runIcons(listOf("--config", cfg.path, "--icon-jars", jars, "--out-guest", File(dir, "g").path, "--out-host", File(dir, "h").path, "--check"))
      assertTrue(problems.single().contains("Filled.NoSuchIcon: no such icon"), problems.toString())
    } finally {
      dir.deleteRecursively()
    }
  }

  @Test fun aNameBelongsToOneGroup() {
    val core = config("icons-core", "Filled.Close")
    val extended = config("icons-extended", "Filled.Close", "Filled.History")
    assertTrue(iconsProblems(extended, listOf(core)).single().contains("also in icons-core"))
  }

  @Test fun theCheckedInAllowlistsAreValidAndDisjoint() {
    val core = loadIconsConfig(File("icons-core.json"))
    val extended = loadIconsConfig(File("icons-extended.json"))
    assertEquals(emptyList(), iconsProblems(core, listOf(extended)))
    assertEquals(emptyList(), iconsProblems(extended, listOf(core)))
  }

  @Test fun theProductsCoreGroupListsNoIconsAnyMore() {
    assertEquals(emptyList(), loadConfig(File("core.json")).icons)
  }
}
