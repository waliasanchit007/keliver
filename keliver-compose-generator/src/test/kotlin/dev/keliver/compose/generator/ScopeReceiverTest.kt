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
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * MS4-17b (design §31): a widget that is an extension of its parent's scope, with no receiver-less overload, keeps Compose's
 * shape in the guest (the extension receiver) and its renderer is called on the parent's real scope (`ScopeReceiving`).
 * Read from Compose's API and from the checked-in generated files (checkComposeApi keeps them fresh).
 */
class ScopeReceiverTest {
  private val classpath = (System.getProperty("keliver.composeApi") ?: error("the test task passes keliver.composeApi")).split(File.pathSeparator).map(::File)
  private val sources = (System.getProperty("keliver.composeSources") ?: error("the test task passes keliver.composeSources")).split(File.pathSeparator).map(::File)
  private val api = ApiReader(classpath)
  private val guest = File("../keliver-compose-core-compose/src/commonMain/kotlin/dev/keliver/compose/material3/Generated.kt").readText()
  private val host = File("../keliver-compose-core-composeui/src/commonMain/kotlin/dev/keliver/compose/core/composeui/Generated.kt").readText()

  /** Which extension widgets need the real scope: those whose plain overload does not exist. */
  @Test fun anExtensionWidgetWithoutAReceiverlessTwinNeedsItsScope() {
    val segmented = api.find("androidx.compose.material3.SegmentedButton@SingleChoiceSegmentedButtonRowScope(selected,onClick,shape,modifier,enabled,colors,border,contentPadding,interactionSource,icon,label)")
    assertEquals("androidx.compose.material3.SingleChoiceSegmentedButtonRowScope", segmented.scopeReceiver?.fq)
    val item = api.find("androidx.compose.material3.NavigationBarItem@RowScope(selected,onClick,icon,modifier,enabled,label,alwaysShowLabel,colors,interactionSource)")
    assertEquals("androidx.compose.foundation.layout.RowScope", item.scopeReceiver?.fq)
    // `ColumnScope.AnimatedVisibility` has a plain twin, whose renderer it calls with its own defaults (Gate B-e): unchanged.
    val animated = api.find("androidx.compose.animation.AnimatedVisibility@ColumnScope(visible,modifier,enter,exit,label,content)")
    assertEquals("ColumnScope", animated.widgetReceiver?.simpleName)
    assertEquals(null, animated.scopeReceiver)
    // A plain widget and a modifier have none.
    assertEquals(null, api.find("androidx.compose.material3.NavigationBar(modifier,containerColor,contentColor,tonalElevation,windowInsets,content)").scopeReceiver)
    assertEquals(null, api.find("androidx.compose.foundation.layout.RowScope#weight(weight,fill)").scopeReceiver)
  }

  /** The guest keeps Compose's exact shape, so same-source code (`SingleChoiceSegmentedButtonRow { SegmentedButton(…) }`) compiles. */
  @Test fun theGuestStubIsAnExtensionOfTheScopeMirror() {
    assertTrue("public fun dev.keliver.compose.material3.SingleChoiceSegmentedButtonRowScope.SegmentedButton(\n" in guest)
    assertTrue("public fun dev.keliver.compose.material3.MultiChoiceSegmentedButtonRowScope.SegmentedButton(\n" in guest)
    assertTrue("public fun dev.keliver.compose.foundation.layout.RowScope.NavigationBarItem(\n" in guest)
    // The row's scope extends the guest's RowScope (Compose's does), so `Modifier.weight` resolves inside it.
    assertTrue("public interface SingleChoiceSegmentedButtonRowScope : dev.keliver.compose.foundation.layout.RowScope {" in guest)
    assertTrue("{ f -> f(SingleChoiceSegmentedButtonRowScopeInstance) }" in guest, "the row's stub calls its content on the scope's instance")
  }

  /** The renderer implements `ScopeReceiving` and calls Compose's extension on the scope `ScopedChildren.Render` passed. */
  @Test fun theRendererIsCalledOnTheParentsRealScope() {
    for ((widget, scope) in listOf(
      "GenSingleChoiceSegmentedButtonRowScopeSegmentedButton1" to "androidx.compose.material3.SingleChoiceSegmentedButtonRowScope",
      "GenMultiChoiceSegmentedButtonRowScopeSegmentedButton1" to "androidx.compose.material3.MultiChoiceSegmentedButtonRowScope",
      "GenRowScopeNavigationBarItem1" to "androidx.compose.foundation.layout.RowScope",
    )) {
      val cls = host.substringAfter("internal class ComposeUi$widget : ").substringBefore("\n}\n")
      assertTrue(cls.startsWith("$widget<@Composable (Modifier) -> Unit>, GeneratedWidget, FrameReporting, ScopeReceiving {"), cls.take(200))
      assertTrue("override val value: @Composable (Modifier) -> Unit = { incoming -> RenderIn(null, incoming) }" in cls)
      assertTrue("override fun RenderIn(scope: Any?, incoming: Modifier) {" in cls)
      assertTrue("val receiver = nearestScope(scope, $scope::class) as? $scope\n" in cls, cls)
      assertTrue(Regex("""if \(receiver == null\) reportMissingScope\("[\w.]+", "$scope", scope\) else receiver\.OnScope\w+\(""").containsMatchIn(cls), cls)
    }
    assertTrue("import androidx.compose.material3.SegmentedButton as OnScopeSegmentedButton\n" in host)
    assertTrue("import androidx.compose.material3.NavigationBarItem as OnScopeNavigationBarItem\n" in host)
    // AnimatedVisibility's scoped overloads still call the plain one, and nothing else receives a scope.
    assertEquals(3, Regex(""", ScopeReceiving \{""").findAll(host).count())
    // The factory registers the scopes its widgets need, so their slots provide them to nested widgets.
    assertTrue(
      "ScopeChain.need(androidx.compose.animation.AnimatedVisibilityScope::class, androidx.compose.foundation.layout.RowScope::class, androidx.compose.foundation.lazy.LazyItemScope::class, androidx.compose.material3.MultiChoiceSegmentedButtonRowScope::class, " +
        // MS4-50b: and the scopes of the in-place modifiers (the carousel's masks, a list item's fillParentMax*), found through the chain (§35).
        "androidx.compose.material3.SingleChoiceSegmentedButtonRowScope::class, androidx.compose.material3.carousel.CarouselItemScope::class)" in host,
    )
  }

  /** L2: `extraFactories` entries must look like `<package>.<Owner>Defaults.<function>`. */
  @Test fun extraFactoriesMustNameADefaultsFunction() {
    fun config(entry: String): File = File.createTempFile("cfg", ".json").also {
      it.deleteOnExit()
      it.writeText("""{"group":"g","schemaPackage":"p","schemaName":"S","declarations":[],"extraFactories":["$entry"], "x":0}""")
    }
    val bad = assertFailsWith<IllegalArgumentException> { loadConfig(config("androidx.compose.material3.Foo.bar")) }
    assertTrue("<package>.<Owner>Defaults.<function>" in bad.message.orEmpty(), bad.message)
    assertEquals(listOf("androidx.compose.material3.TooltipDefaults.rememberTooltipPositionProvider"), loadConfig(config("androidx.compose.material3.TooltipDefaults.rememberTooltipPositionProvider")).extraFactories)
  }

  /** L2: `nonPublicOwner` finds a Compose token class a default names, and only a non-public one. */
  @Test fun nonPublicOwnerNamesOnlyANonPublicClass() {
    val defaults = DefaultsMirror(api, SourceReader(sources), classpath)
    val imports = mapOf("ElevationTokens" to "androidx.compose.material3.tokens.ElevationTokens", "TooltipDefaults" to "androidx.compose.material3.TooltipDefaults")
    assertEquals("ElevationTokens", defaults.nonPublicOwner("ElevationTokens.Level0", imports, "androidx.compose.material3"))
    assertEquals(null, defaults.nonPublicOwner("TooltipDefaults.plainTooltipMaxWidth", imports, "androidx.compose.material3"))
    assertEquals(null, defaults.nonPublicOwner("0.dp", imports, "androidx.compose.material3"))
  }

  /** L2/L1: core's guest declares `TooltipScope` (a `factoriesOf` widget's slot receiver) and the tooltip box still draws its anchor. */
  @Test fun theFactoriesOfScopeIsDeclaredInCoreAndTheTooltipBoxKeepsItsAnchor() {
    assertTrue("public interface TooltipScope {" in guest)
    assertTrue("internal object TooltipScopeInstance : TooltipScope" in guest)
    val overlays = File("../keliver-compose-material3-overlays-composeui/src/commonMain/kotlin/dev/keliver/compose/material3overlays/composeui/Generated.kt").readText()
    val box = overlays.substringAfter("internal class ComposeUiGenTooltipBox1 ").substringBefore("\n}\n")
    assertTrue("if (positionProvider != null)" in box && "else this@ComposeUiGenTooltipBox1.content.RenderPlace(null, window = false)" in box, box.takeLast(600))
  }

  /**
   * The editor's canvas keeps a chain of the receivers its slots give (MS4-30 slice 4): a scope-receiving widget finds the nearest
   * one of its type, and is reported (not drawn, not guessed) when no enclosing slot gives one.
   */
  @Test fun theCanvasFindsAScopeReceivingWidgetsReceiverInTheChain() {
    val pair = File.createTempFile("pair", ".json").also {
      it.deleteOnExit()
      it.writeText(
        """{"group":"pair","schemaPackage":"dev.keliver.compose.pair","schemaName":"Pair","declarations":[
        |"androidx.compose.material3.SingleChoiceSegmentedButtonRow(modifier,space,content)",
        |"androidx.compose.material3.SegmentedButton@SingleChoiceSegmentedButtonRowScope(selected,onClick,shape,modifier,enabled,colors,border,contentPadding,interactionSource,icon,label)"],
        |"dropParams":["androidx.compose.material3.SegmentedButton@SingleChoiceSegmentedButtonRowScope(selected,onClick,shape,modifier,enabled,colors,border,contentPadding,interactionSource,icon,label)#border"]}
        """.trimMargin(),
      )
    }
    val out = generate(loadConfig(pair), Lock("pair"), classpath, sources)
    val canvas = out.editorRender.values.single()
    assertTrue(Regex("\"[\\w.]*\\.SegmentedButton#\\d+\" -> \\{").containsMatchIn(canvas), "a canvas case for a scope-receiving widget")
    assertFalse("needs its parent's scope\"" in canvas, "no skip for it any more")
    assertTrue("val receiver = slots.find<dev.keliver.compose.material3.SingleChoiceSegmentedButtonRowScope>(null) ?: return slots.missingScope(" in canvas, "the nearest receiver of its type, or a report")
    assertTrue("\"dev.keliver.compose.material3.SingleChoiceSegmentedButtonRow#" in canvas, "the row itself is drawn on the canvas")
    // The group's own renderer receives the scope too.
    assertTrue(", ScopeReceiving {" in out.host.values.single())
  }

  /** The canvas draws a lazy list's block through `slots.lazyList` (MS4-30 slice 4); a grid, a pager or a carousel is still reported, not drawn. */
  @Test fun theCanvasDrawsALazyListAndReportsTheOtherLazyContainers() {
    val canvas = File("../portal-compose-render/src/commonMain/kotlin/dev/keliver/portal/compose/render/GeneratedEditorRender_Core.kt").readText()
    val list = canvas.substringAfter("\"dev.keliver.compose.foundation.lazy.LazyColumn#").substringBefore("\n    }\n")
    assertTrue("= { slots.lazyList(this) }" in list, list.take(800))
    // M2: the receiver search stops at an inner scope of the same DSL marker, which the group's scope table names.
    val markers = canvas.substringAfter("internal fun scopeMarkerCore(scope: Any): String? = when (scope) {").substringBefore("\n}\n")
    assertTrue("is dev.keliver.compose.foundation.layout.RowScope -> \"androidx.compose.foundation.layout.LayoutScopeMarker\"" in markers, markers)
    assertTrue("is dev.keliver.compose.foundation.layout.BoxScope -> \"androidx.compose.foundation.layout.LayoutScopeMarker\"" in markers, markers)
    assertFalse("AnimatedVisibilityScope" in markers, "a scope without a marker is not listed (the search never stops at it)")
    assertTrue("scopes.find<dev.keliver.compose.foundation.layout.ColumnScope>(\"androidx.compose.foundation.layout.LayoutScopeMarker\")" in canvas)
    assertTrue("\"dev.keliver.compose.foundation.lazy.grid.LazyVerticalGrid#35\" -> \"lazy grid, pager or carousel\"" in canvas)
    assertFalse("-> \"lazy list\"" in canvas, "no lazy list is skipped any more")
  }

  /** `SegmentedButtonDefaults.itemShape` is computed in the guest (no factory tag), with `baseShape` the full-corner shape. */
  @Test fun itemShapeIsComputedInTheGuest() {
    val values = File("../keliver-compose-values/src/commonMain/kotlin/dev/keliver/compose/material3/GeneratedDefaults.kt").readText()
    val owner = values.substringAfter("public object SegmentedButtonDefaults {").substringBefore("\n}\n")
    assertTrue("public fun itemShape(\n" in owner && "get() = dev.keliver.compose.foundation.shape.CircleShape" in owner, owner)
    val lock = File("core.lock.json").readText()
    assertFalse("SegmentedButtonDefaults#itemShape" in lock, "no factory tag: the shape crosses as an ordinary Shape")
  }

  @Test fun guestComputedDefaultsMustBeKnownAndTheValuesOwners() {
    fun config(extra: String): File = File.createTempFile("cfg", ".json").also {
      it.deleteOnExit()
      it.writeText("""{"group":"g","schemaPackage":"p","schemaName":"S","declarations":[],$extra "x":0}""")
    }
    val unknown = assertFailsWith<IllegalArgumentException> { loadConfig(config("\"guestComputedDefaults\":[\"androidx.compose.material3.SegmentedButtonDefaults.nope\"],")) }
    assertTrue("not known to the generator" in unknown.message.orEmpty(), unknown.message)
    val based = assertFailsWith<IllegalArgumentException> {
      loadConfig(config("\"base\":\"core\",\"guestComputedDefaults\":[\"androidx.compose.material3.SegmentedButtonDefaults.itemShape\"],"))
    }
    assertTrue("values owner" in based.message.orEmpty(), based.message)
  }

  /** A scope-receiving widget whose scope no generated slot gives cannot be called by any guest code: the generation fails. */
  @Test fun aScopeNoSlotGivesFailsTheGeneration() {
    val lonely = File.createTempFile("lonely", ".json").also {
      it.deleteOnExit()
      it.writeText(
        """{"group":"lonely","schemaPackage":"dev.keliver.compose.lonely","schemaName":"Lonely","declarations":[
        |"androidx.compose.material3.SegmentedButton@SingleChoiceSegmentedButtonRowScope(selected,onClick,shape,modifier,enabled,colors,border,contentPadding,interactionSource,icon,label)"],
        |"dropParams":["androidx.compose.material3.SegmentedButton@SingleChoiceSegmentedButtonRowScope(selected,onClick,shape,modifier,enabled,colors,border,contentPadding,interactionSource,icon,label)#border"]}
        """.trimMargin(),
      )
    }
    val failure = runCatching { generate(loadConfig(lonely), Lock("lonely"), classpath, sources) }.exceptionOrNull()?.message.orEmpty()
    assertTrue("SingleChoiceSegmentedButtonRowScope is the receiver of a scope-receiving widget, but no generated slot" in failure, failure)
  }
}
