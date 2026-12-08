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
import java.net.URLClassLoader
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * MS4-45c, design §39: [DefaultsMirror.mirrorConstants] mirrors every public constant of a mirrored `*Defaults` object whose type
 * crosses, with the value Compose has. The expected values here are read from the jar by this test's own reflection, never written
 * out: a Compose that changes `ButtonDefaults.IconSize` changes the expectation with it.
 */
class DefaultsConstantsTest {
  private val classpath = (System.getProperty("keliver.composeApi") ?: error("the test task passes keliver.composeApi")).split(File.pathSeparator).map(::File)
  private val sources = (System.getProperty("keliver.composeSources") ?: error("the test task passes keliver.composeSources")).split(File.pathSeparator).map(::File)
  private val loader = URLClassLoader(classpath.map { it.toURI().toURL() }.toTypedArray(), ClassLoader.getPlatformClassLoader())
  private val pkg = "androidx.compose.material3"

  /** A mirror that has been asked, as a default would, for one member of each object the tests look at. */
  private val mirror = DefaultsMirror(ApiReader(classpath), SourceReader(sources), classpath).also { m ->
    for (o in listOf("SwitchDefaults.colors(", "ButtonDefaults.shape", "InputChipDefaults.shape", "FloatingActionButtonDefaults.shape", "ProgressIndicatorDefaults.LinearTrackStopIndicatorSize")) {
      m.resolve(o, emptyMap(), pkg)
    }
    m.mirrorConstants()
  }

  private fun member(owner: String, name: String) = mirror.all.single { it.ownerFq == "$pkg.$owner" && it.name == name }

  /** Compose's own value of `owner.name`, read through the JVM: the getter's float (a `Dp`), or the `PaddingValues`' edge. */
  private fun compose(owner: String, name: String): Any {
    val cls = loader.loadClass("$pkg.$owner")
    val getter = (cls.methods.asSequence() + cls.declaredMethods).first { it.parameterCount == 0 && it.name.startsWith("get$name") && !it.name.endsWith("\$annotations") }
    getter.isAccessible = true
    return getter.invoke(cls.getField("INSTANCE").get(null))
  }

  private fun dp(owner: String, name: String): String {
    val f = compose(owner, name) as Float
    return "dev.keliver.compose.ui.unit.Dp(${if (f == f.toInt().toFloat()) f.toInt().toString() else f.toString()}f)"
  }

  @Test fun `a Dp constant nothing named is the guest's, with Compose's value`() {
    for ((owner, name) in listOf("SwitchDefaults" to "IconSize", "ButtonDefaults" to "IconSize", "ButtonDefaults" to "IconSpacing", "InputChipDefaults" to "AvatarSize", "FloatingActionButtonDefaults" to "LargeIconSize")) {
      val m = assertIs<DefaultsMirror.Member.Snapshot>(member(owner, name), "$owner.$name")
      assertEquals(dp(owner, name), m.literal, "$owner.$name")
    }
  }

  @Test fun `a PaddingValues constant is written edge by edge`() {
    val m = assertIs<DefaultsMirror.Member.Snapshot>(member("ButtonDefaults", "ButtonWithIconContentPadding"))
    val padding = compose("ButtonDefaults", "ButtonWithIconContentPadding")
    val top = padding.javaClass.methods.first { it.name.startsWith("calculateTopPadding") }.invoke(padding) as Float
    assertTrue("top = dev.keliver.compose.ui.unit.Dp(${top.toInt()}f)" in m.literal, m.literal)
  }

  @Test fun `a design-token constant resolves to its number`() {
    // `SwitchDefaults.IconSize` is `SwitchTokens.IconHandleSize` in Compose's source; the guest's is the number.
    val m = assertIs<DefaultsMirror.Member.Snapshot>(member("SwitchDefaults", "IconSize"))
    assertTrue(Regex("""Dp\(\d+(\.\d+)?f\)""").containsMatchIn(m.literal), m.literal)
  }

  @Test fun `a composable getter is not a constant and stays a reference`() {
    assertIs<DefaultsMirror.Member.Reference>(member("ButtonDefaults", "shape"))
  }

  @Test fun `a constant whose type does not cross is left out with its reason`() {
    val m = assertIs<DefaultsMirror.Member.Unsupported>(member("ProgressIndicatorDefaults", "ProgressAnimationSpec"))
    assertTrue("has no mirror" in m.reason, m.reason)
    assertTrue(mirror.excludedConstants.any { it.startsWith("$pkg.ProgressIndicatorDefaults.ProgressAnimationSpec: ") }, mirror.excludedConstants.toString())
  }

  @Test fun `a composable getter nothing named is not mirrored by the sweep`() {
    // `ButtonDefaults.buttonColors` is a function; a `@Composable` property no default names (`ButtonDefaults.outlinedShape`) is not swept.
    assertNull(mirror.all.firstOrNull { it.ownerFq == "$pkg.ButtonDefaults" && it.name == "outlinedShape" })
  }

  @Test fun `the sweep adds nothing to an object no default names`() {
    assertNull(mirror.all.firstOrNull { it.ownerFq == "$pkg.BadgeDefaults" })
  }

  @Test fun `a TextUnit is written as Compose packs it`() {
    val unitKt = loader.loadClass("androidx.compose.ui.unit.TextUnitKt")
    // (Not the synthetic `getSp$annotations`, which returns void.)
    fun read(prefix: String, v: Float) = unitKt.methods.first {
      it.name.startsWith(prefix) && it.returnType == java.lang.Long.TYPE && it.parameterTypes.singleOrNull() == java.lang.Float.TYPE
    }.invoke(null, v) as Long
    val sp = read("getSp", 14f)
    assertEquals("dev.keliver.compose.ui.unit.TextUnit(14f, dev.keliver.compose.ui.unit.TextUnitType.Sp)", DefaultsMirror.textUnitLiteral(sp))
    val em = read("getEm", 1.5f)
    assertEquals("dev.keliver.compose.ui.unit.TextUnit(1.5f, dev.keliver.compose.ui.unit.TextUnitType.Em)", DefaultsMirror.textUnitLiteral(em))
  }
}
