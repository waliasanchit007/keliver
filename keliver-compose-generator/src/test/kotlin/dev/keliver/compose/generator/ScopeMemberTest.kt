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
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject

/**
 * MS4-17h (design §40): `ExposedDropdownMenuBox` needs a member widget (`ExposedDropdownMenuBoxScope.ExposedDropdownMenu`, a member of
 * the scope class, not an extension) and a scoped modifier of a group based on core (`Modifier.menuAnchor`, whose `type` is a call
 * record). Read from Compose's API and from the checked-in generated files (checkComposeApi keeps them fresh).
 */
class ScopeMemberTest {
  private val classpath = (System.getProperty("keliver.composeApi") ?: error("the test task passes keliver.composeApi")).split(File.pathSeparator).map(::File)
  private val api = ApiReader(classpath)
  private val guest = File("../keliver-compose-material3-overlays-compose/src/commonMain/kotlin/dev/keliver/compose/material3/GeneratedOverlays.kt").readText()
  private val host = File("../keliver-compose-material3-overlays-composeui/src/commonMain/kotlin/dev/keliver/compose/material3overlays/composeui/Generated.kt").readText()
  private val coreHost = File("../keliver-compose-core-composeui/src/commonMain/kotlin/dev/keliver/compose/core/composeui/Generated.kt").readText()
  private val coreGuest = File("../keliver-compose-core-compose/src/commonMain/kotlin/dev/keliver/compose/material3/Generated.kt").readText()
  private val schema = File("../keliver-compose-material3-overlays-schema/src/main/kotlin/dev/keliver/compose/material3overlays/Generated.kt").readText()
  private val overlaysLock = Json.parseToJsonElement(File("material3-overlays.lock.json").readText()).jsonObject

  /** The reader tells a member widget of a scope class from an extension and from a scoped modifier. */
  @Test fun theReaderKnowsAMemberWidget() {
    val menu = api.find("androidx.compose.material3.ExposedDropdownMenuBoxScope#ExposedDropdownMenu(expanded,onDismissRequest,modifier,scrollState,matchAnchorWidth,shape,containerColor,tonalElevation,shadowElevation,border,content)")
    assertTrue(menu.isScopeMember)
    assertEquals(DeclKind.WIDGET, menu.kind)
    assertEquals("androidx.compose.material3.ExposedDropdownMenuBoxScope", menu.scopeReceiver?.fq, "it is called on the real scope")
    assertNull(menu.owner, "a widget, not a scoped modifier")
    val anchor = api.find("androidx.compose.material3.ExposedDropdownMenuBoxScope#menuAnchor(type,enabled)")
    assertEquals(DeclKind.SCOPED_MODIFIER, anchor.kind)
    assertFalse(anchor.isScopeMember)
    // An extension widget is not a member.
    assertFalse(api.find("androidx.compose.material3.PlainTooltip@TooltipScope(modifier,caretShape,maxWidth,shape,contentColor,containerColor,tonalElevation,shadowElevation,content)").isScopeMember)
  }

  /** Review fix (Low 3): Compose's `ExposedDropdownMenuBoxScope` carries no DSL marker, so a based group's own scope needs none. */
  @Test fun composesBoxScopeHasNoDslMarker() {
    assertNull(api.dslMarker("androidx.compose.material3.ExposedDropdownMenuBoxScope"))
  }

  /** Review fix (Low 5): the deprecated no-argument `menuAnchor()` is (not) in Compose's API; U62 says which. */
  @Test fun theDeprecatedNoArgumentMenuAnchorIsInComposesApi() {
    val found = runCatching { api.find("androidx.compose.material3.ExposedDropdownMenuBoxScope#menuAnchor()") }
    assertTrue(found.isSuccess, "U62 must not list the no-argument menuAnchor() if Compose dropped it: ${found.exceptionOrNull()?.message}")
  }

  /** The guest's scope mirror has Compose's members, so a screen needs no import for them. */
  @Test fun theGuestDeclaresTheMembersInTheScopesMirror() {
    val scope = guest.substringAfter("public interface ExposedDropdownMenuBoxScope {").substringBefore("\n}\n")
    assertTrue("  public fun ExposedDropdownMenu(" in scope, "the menu is a member")
    assertTrue("@androidx.compose.runtime.Composable\n  public fun ExposedDropdownMenu(" in scope)
    assertTrue("public fun dev.keliver.compose.ui.Modifier.menuAnchor(\n    type: dev.keliver.compose.material3.ExposedDropdownMenuAnchorType," in scope, "the anchor is a member extension of Modifier")
    assertFalse("fun dev.keliver.compose.material3.ExposedDropdownMenuBoxScope.ExposedDropdownMenu(" in guest, "not an extension (it would need an import)")
    // The anchor type crosses as a call record; the guest sends the record its mirror holds.
    assertTrue("dev.keliver.compose.internal.callRecordWire(type)" in scope)
    // Core declares none of it any more: the group's guest owns the names (core's error stubs skip a sibling's names).
    assertFalse("class ExposedDropdownMenuBoxScope" in coreGuest)
    assertFalse("fun ExposedDropdownMenuBox(" in coreGuest)
  }

  /** The host renderer calls the member on the real scope, and the base's `applyScoped` reaches the group's modifier through a handler. */
  @Test fun theHostCallsTheMemberAndRegistersTheModifierHandler() {
    assertTrue("receiver.ExposedDropdownMenu(" in host)
    assertFalse("OnScopeExposedDropdownMenu" in host, "a member needs no aliased import")
    assertTrue("ScopedModifiers.register(KeliverComposeMaterial3OverlaysScopedModifiers)" in host)
    assertTrue("nearestScope(scope, androidx.compose.material3.ExposedDropdownMenuBoxScope::class) as? androidx.compose.material3.ExposedDropdownMenuBoxScope" in host, "the box's scope is the nearest enclosing one, not the direct parent's")
    assertTrue("reportMissingModifierScope(\"ExposedDropdownMenuBoxScope.menuAnchor\"" in host, "no scope at all is reported, never dropped silently")
    assertTrue(".replayAs<androidx.compose.material3.ExposedDropdownMenuAnchorType>() ?: return@run m" in host, "a record this host cannot make leaves the modifier off")
    assertTrue("else -> ScopedModifiers.apply(e, scope, m)" in coreHost, "core's applyScoped asks the registered handlers about an element it does not know")
    assertTrue("ScopeChain.need(androidx.compose.material3.ExposedDropdownMenuBoxScope::class" in host || "ExposedDropdownMenuBoxScope::class" in host)
  }

  /** The schema has the group's own scope marker and the modifier, scoped to it. */
  @Test fun theSchemaHasTheScopedModifier() {
    assertTrue("public object GenExposedDropdownMenuBoxScope" in schema)
    assertTrue(Regex("""@Modifier\(\d+, GenExposedDropdownMenuBoxScope::class\)\npublic data class \w*menuAnchor\w*\(\n\s+(@StyleToken )?val type: dev.keliver.compose.wire.CallRecordWire""", RegexOption.IGNORE_CASE).containsMatchIn(schema), schema.substringAfter("menuAnchor").take(300))
  }

  /** One new level of the overlays group, appended: the three widgets and the modifier; the existing tags are untouched. */
  @Test fun theOverlaysLockAppendsOneLevel() {
    // MS4-17h2: level 5 appended `exposedDropdownSize` (modifier tag 2); level 4's entries keep their tags.
    assertTrue(overlaysLock.getValue("level").toString().toInt() >= 5, "a later level only adds (this item's levels are the first five)")
    val size = overlaysLock.getValue("modifiers").jsonObject.entries.single { "exposedDropdownSize" in it.key }.value.jsonObject
    assertEquals(2, size.getValue("tag").toString().toInt())
    assertEquals(5, size.getValue("since").toString().toInt())
    val widgets = overlaysLock.getValue("widgets").jsonObject
    for (k in listOf("ExposedDropdownMenuBox", "ExposedDropdownMenu")) assertTrue(widgets.keys.any { k in it }, "$k has a tag")
    assertTrue(overlaysLock.getValue("modifiers").jsonObject.keys.any { "menuAnchor" in it })
    // Every entry that exists since level 3 keeps its tag: the new ones are all `since` 4.
    val oldTags = widgets.filterValues { it.jsonObject.getValue("since").toString().toInt() < 4 }.map { it.value.jsonObject.getValue("tag").toString().toInt() }
    assertTrue(oldTags.isNotEmpty())
    assertEquals(oldTags.size, oldTags.toSet().size)
    assertTrue(widgets.filterValues { it.jsonObject.getValue("since").toString().toInt() == 4 }.all { (_, v) -> v.jsonObject.getValue("tag").toString().toInt() > oldTags.max() })
  }
}
