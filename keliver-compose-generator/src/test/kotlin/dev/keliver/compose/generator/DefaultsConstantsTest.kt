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
    for (o in listOf(
      "SwitchDefaults.colors(",
      "TooltipDefaults.caretSize",
      "ButtonDefaults.shape",
      "InputChipDefaults.shape",
      "FloatingActionButtonDefaults.shape",
      "ProgressIndicatorDefaults.LinearTrackStopIndicatorSize",
      "TextFieldDefaults.colors(",
      "SearchBarDefaults.colors(",
      "SliderDefaults.colors(",
    )) {
      m.resolve(o, emptyMap(), pkg)
    }
    m.resolve("PullToRefreshDefaults.indicatorColor", emptyMap(), "$pkg.pulltorefresh")
    m.resolve("PagerDefaults.BeyondViewportPageCount", emptyMap(), "androidx.compose.foundation.pager")
    m.mirrorConstants()
  }

  private fun anyMember(ownerFq: String, name: String) = mirror.all.single { it.ownerFq == ownerFq && it.name == name }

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
    val ltr = loader.loadClass("androidx.compose.ui.unit.LayoutDirection").getField("Ltr").get(null)
    fun edge(prefix: String, vararg args: Any) = padding.javaClass.methods.first { it.name.startsWith(prefix) }.invoke(padding, *args) as Float
    fun dp(f: Float) = "dev.keliver.compose.ui.unit.Dp(${if (f == f.toInt().toFloat()) f.toInt().toString() else f.toString()}f)"
    // rv-417 L4: all four edges (the asymmetric start and end are what tell this padding from a symmetric one).
    val expected = "start = ${dp(edge("calculateLeftPadding", ltr))}, top = ${dp(edge("calculateTopPadding"))}, end = ${dp(edge("calculateRightPadding", ltr))}, bottom = ${dp(edge("calculateBottomPadding"))}"
    assertTrue(expected in m.literal, "$expected in ${m.literal}")
  }

  @Test fun `a constant shape keeps Compose's getter kind`() {
    // rv-417 M1: `PullToRefreshDefaults.indicatorShape` is a plain val in Compose, so the reference is not composable; a colour's is.
    val shape = assertIs<DefaultsMirror.Member.Reference>(anyMember("$pkg.pulltorefresh.PullToRefreshDefaults", "indicatorShape"))
    assertEquals(false, shape.composable)
    assertEquals(true, assertIs<DefaultsMirror.Member.Reference>(anyMember("$pkg.pulltorefresh.PullToRefreshDefaults", "indicatorColor")).composable)
  }

  @Test fun `Compose's deprecation WARNING is carried with its message and ReplaceWith`() {
    val old = assertIs<DefaultsMirror.Member.Snapshot>(anyMember("$pkg.TextFieldDefaults", "FocusedBorderThickness"))
    assertEquals("WARNING", old.deprecated?.level)
    assertTrue(old.deprecated?.message.orEmpty().startsWith("Split into"), old.deprecated.toString())
    val elevation = assertIs<DefaultsMirror.Member.Snapshot>(anyMember("$pkg.SearchBarDefaults", "Elevation"))
    assertEquals("TonalElevation", elevation.deprecated?.replaceWith)
    val shape = assertIs<DefaultsMirror.Member.Reference>(anyMember("$pkg.pulltorefresh.PullToRefreshDefaults", "shape"))
    assertEquals("WARNING", shape.deprecated?.level)
    assertNull(assertIs<DefaultsMirror.Member.Snapshot>(member("SwitchDefaults", "IconSize")).deprecated)
  }

  /** Design §47: a member of a mirrored object the guest lacks is a described error, not "unresolved reference 'bottomAppBarFabColor'". */
  @Test fun `the rest of a mirrored object is described errors`() {
    val m = DefaultsMirror(ApiReader(classpath), SourceReader(sources), classpath, widgetMembers = setOf("$pkg.TabRowDefaults.PrimaryIndicator"))
    for (o in listOf("BottomAppBarDefaults.containerColor", "FloatingActionButtonDefaults.shape", "TabRowDefaults.primaryContainerColor", "TopAppBarDefaults.windowInsets")) m.resolve(o, emptyMap(), pkg)
    m.mirrorConstants()
    val before = m.all.associateBy { "${it.ownerFq.substringAfterLast('.')}.${it.name}" }
    m.describeRest(mapOf("$pkg.TopAppBarDefaults" to setOf("enterAlwaysScrollBehavior")))
    val after = m.all.associateBy { "${it.ownerFq.substringAfterLast('.')}.${it.name}" }
    assertEquals(before, after.filterKeys { it in before }, "what is mirrored stays as it was")
    val fabColor = assertIs<DefaultsMirror.Member.Unsupported>(after.getValue("BottomAppBarDefaults.bottomAppBarFabColor"))
    assertTrue(fabColor.rest && !fabColor.call && "the generated API does not name it yet" in fabColor.reason, fabColor.toString())
    val elevation = assertIs<DefaultsMirror.Member.Unsupported>(after.getValue("FloatingActionButtonDefaults.bottomAppBarFabElevation"))
    assertTrue(elevation.rest && elevation.call, elevation.toString())
    // What a widget of the config, or a hand-written supertype, gives the guest has no stub beside it.
    assertTrue("TabRowDefaults.PrimaryIndicator" !in after && "TabRowDefaults.SecondaryIndicator" in after, after.keys.filter { it.startsWith("TabRow") }.toString())
    assertTrue("TopAppBarDefaults.enterAlwaysScrollBehavior" !in after && "TopAppBarDefaults.pinnedScrollBehavior" in after, after.keys.filter { it.startsWith("TopAppBar") }.toString())
  }

  @Test fun `the members of a hand-written supertype are read from its file`() {
    val members = supertypeMembers(loadConfig(File("core.json")), listOf(File("../keliver-compose-core-compose/src/commonMain/kotlin")))
    assertEquals(setOf("pinnedScrollBehavior", "enterAlwaysScrollBehavior", "exitUntilCollapsedScrollBehavior"), members["androidx.compose.material3.TopAppBarDefaults"])
  }

  @Test fun `each deprecation level is followed as a function's is`() {
    val found = DefaultsMirror.Member.Snapshot("o.D", "X", TypeRef("androidx.compose.ui.unit.Dp"), "dev.keliver.compose.ui.unit.Dp(1f)")
    fun apply(level: String?) = DefaultsMirror.applyDeprecation(level?.let { PropertyDeprecation(it, "gone", "Y") }, "o.D", "X", found)
    assertEquals(found, apply(null))
    assertEquals(PropertyDeprecation("WARNING", "gone", "Y"), (apply("WARNING") as DefaultsMirror.Member.Snapshot).deprecated)
    assertEquals("Compose: gone", (apply("ERROR") as DefaultsMirror.Member.Unsupported).reason)
    assertNull(apply("HIDDEN"), "a hidden constant is not mirrored")
  }

  @Test fun `the source reader reads a property's deprecation at each level`() {
    val jar = File.createTempFile("deprecated-props", ".jar").also { it.deleteOnExit() }
    java.util.zip.ZipOutputStream(jar.outputStream()).use { z ->
      z.putNextEntry(java.util.zip.ZipEntry("commonMain/test/pkg/Sample.kt"))
      z.write(
        """
        package test.pkg
        object SampleDefaults {
          @Deprecated("w", ReplaceWith("B"))
          val A: Int = 1
          @Deprecated(message = "e", level = DeprecationLevel.ERROR)
          val E: Int = 2
          @Deprecated("h", level = DeprecationLevel.HIDDEN)
          val H: Int = 3
          val P: Int = 4
        }
        """.trimIndent().toByteArray(),
      )
      z.closeEntry()
    }
    val reader = SourceReader(listOf(jar))
    assertEquals(PropertyDeprecation("WARNING", "w", "B"), reader.property("test.pkg.SampleDefaults", "A")!!.deprecated)
    assertEquals(PropertyDeprecation("ERROR", "e", null), reader.property("test.pkg.SampleDefaults", "E")!!.deprecated)
    assertEquals("HIDDEN", reader.property("test.pkg.SampleDefaults", "H")!!.deprecated?.level)
    assertNull(reader.property("test.pkg.SampleDefaults", "P")!!.deprecated)
  }

  @Test fun `a constant an object cannot load is read from its design token`() {
    // rv-417 L1: `SliderDefaults` needs Skiko for a field, so its class cannot be initialised here; the token's value stands.
    assertTrue(Regex("""Dp\(\d+(\.\d+)?f\)""").containsMatchIn(assertIs<DefaultsMirror.Member.Snapshot>(member("SliderDefaults", "TickSize")).literal))
    assertIs<DefaultsMirror.Member.Snapshot>(member("SliderDefaults", "TrackStopIndicatorSize"))
  }

  @Test fun `a const val a parameter's default names says why it is not read`() {
    val m = assertIs<DefaultsMirror.Member.Unsupported>(anyMember("androidx.compose.foundation.pager.PagerDefaults", "BeyondViewportPageCount"))
    assertEquals(DefaultsMirror.DEFERRED, m.reason)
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

  @Test fun `a constant of a hand-written value type says the mirror exists`() {
    val m = assertIs<DefaultsMirror.Member.Unsupported>(member("TooltipDefaults", "caretSize"))
    assertTrue("has a mirror" in m.reason, m.reason)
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
