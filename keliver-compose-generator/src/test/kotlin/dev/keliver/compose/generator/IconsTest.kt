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
import java.io.FileOutputStream
import java.util.jar.JarEntry
import java.util.jar.JarOutputStream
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

  /** `Icons.Outlined.Lock` and `Icons.Default.ArrowBack` are ordinary lines: the error says what to write, not "unresolved reference 'outlined'". */
  @Test fun anIconTheGroupDoesNotListIsACompileErrorThatNamesTheListedOne() {
    val entries = listOf("filled/Lock", "outlined/Lock", "twotone/Lock", "filled/ArrowBack", "automirrored/filled/ArrowBack", "automirrored/sharp/ArrowBack", "outlined/Rare")
      .map { "androidx/compose/material/icons/${it}Kt.class" }.toSet() + "androidx/compose/material/icons/Icons\$Outlined.class"
    val listed = listOf("Filled.Lock", "AutoMirrored.Filled.ArrowBack")
    val config = IconsConfig("icons-core", "IconsCore", "dev.example.icons", "material-icons-core", listed, stubs = true)
    assertEquals(listOf("AutoMirrored.Sharp.ArrowBack", "Filled.ArrowBack", "Outlined.Lock", "Outlined.Rare", "TwoTone.Lock"), iconsNotListed(config, entries))
    val out = generateIcons(config, entries)
    val outlined = out.guest.getValue("dev/keliver/compose/material/icons/outlined/GeneratedIconsCore.kt")
    val lock = outlined.substringBefore("Icons.Outlined.Lock:").substringAfterLast("@Deprecated(")
    assertTrue("Use `Icons.Filled.Lock`." in lock && "level = DeprecationLevel.ERROR" in lock && "KeliverErrorStub" in lock, outlined)
    assertTrue("docs/agent/icons-core.md" in outlined.substringBefore("Icons.Outlined.Rare:").substringAfterLast("@Deprecated("), outlined)
    val filled = out.guest.getValue("dev/keliver/compose/material/icons/filled/GeneratedIconsCore.kt")
    assertTrue("ImageVector(\"Filled.Lock\")" in filled && "Use `Icons.AutoMirrored.Filled.ArrowBack`." in filled, filled)
    // The host resolves the listed ones only, and a group without the flag writes no stub.
    assertTrue("Outlined" !in out.host.values.single())
    assertEquals(
      setOf("dev/keliver/compose/material/icons/filled/GeneratedIconsCore.kt", "dev/keliver/compose/material/icons/automirrored/filled/GeneratedIconsCore.kt"),
      generateIcons(config("icons-core", "Filled.Lock", "AutoMirrored.Filled.ArrowBack"), entries).guest.keys,
    )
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
    val jars = mapOf(
      "icons-core" to System.getProperty("keliver.iconJarsCore"),
      "icons-extended" to System.getProperty("keliver.iconJarsExtended"),
    )
    for (file in listOf("icons-core.json", "icons-extended.json")) {
      val config = loadIconsConfig(File(file))
      val entries = iconJarEntries(listOf(File(jars.getValue(config.group))))
      assertEquals(emptyList(), iconsMissing(config, entries), file)
    }
  }

  @Test fun theGeneratorTaskRefusesATypoWithAClearMessage() {
    val dir = kotlin.io.path.createTempDirectory("icons-typo").toFile()
    try {
      val cfg = File(dir, "icons-core.json")
      cfg.writeText("""{"group":"icons-core","resolver":"IconsCore","hostPackage":"dev.example.icons","artifact":"material-icons-core","icons":["Filled.NoSuchIcon"]}""")
      val jars = System.getProperty("keliver.iconJarsCore")
      val problems = runIcons(listOf("--config", cfg.path, "--icon-jars", jars, "--out-guest", File(dir, "g").path, "--out-host", File(dir, "h").path, "--check"))
      assertTrue(problems.single().contains("Filled.NoSuchIcon: no such icon"), problems.toString())
    } finally {
      dir.deleteRecursively()
    }
  }

  @Test fun anExtendedOnlyIconInTheCoreAllowlistIsRefused() {
    val dir = kotlin.io.path.createTempDirectory("icons-wrong-artifact").toFile()
    try {
      val core = File(dir, "icons-core.json").apply {
        writeText("""{"group":"icons-core","resolver":"IconsCore","hostPackage":"dev.example.icons","artifact":"material-icons-core","icons":["Filled.History"]}""")
      }
      val other = File(dir, "icons-extended.json").apply {
        writeText("""{"group":"icons-extended","resolver":"IconsExtended","hostPackage":"dev.example.icons","artifact":"material-icons-extended","icons":["Filled.Close"]}""")
      }
      val coreJar = File(dir, "material-icons-core.jar")
      JarOutputStream(FileOutputStream(coreJar)).use { jar ->
        jar.putNextEntry(JarEntry("androidx/compose/material/icons/filled/CloseKt.class"))
        jar.closeEntry()
      }
      val problems = runIcons(
        listOf(
          "--config", core.path,
          "--icon-jars", coreJar.path,
          "--others", other.path,
          "--out-guest", File(dir, "g").path,
          "--out-host", File(dir, "h").path,
          "--check",
        ),
      )
      assertTrue(problems.single().contains("icons-core: Filled.History: no such icon"), problems.toString())
    } finally {
      dir.deleteRecursively()
    }
  }

  @Test fun iconGenerationRequiresItsArtifactJar() {
    val dir = kotlin.io.path.createTempDirectory("icons-no-artifact").toFile()
    try {
      val cfg = File(dir, "icons-core.json")
      cfg.writeText("""{"group":"icons-core","resolver":"IconsCore","hostPackage":"dev.example.icons","artifact":"material-icons-core","icons":["Filled.Close"]}""")
      val problems = runIcons(listOf("--config", cfg.path, "--out-guest", File(dir, "g").path, "--out-host", File(dir, "h").path, "--check"))
      assertTrue(problems.single().contains("--icon-jars <path> is required"), problems.toString())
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
