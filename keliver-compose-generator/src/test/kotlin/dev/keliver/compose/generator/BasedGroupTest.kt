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

/**
 * MS4-18, design §29: what a group with a base (the optional material3 groups, coil) writes into a guest package it shares with
 * core, and the generator fixes the pickers family needed. Read from the checked-in generated files (checkComposeApi keeps them fresh).
 */
class BasedGroupTest {
  private val pickers = File("../keliver-compose-material3-pickers-compose/src/commonMain/kotlin/dev/keliver/compose/material3/GeneratedPickers.kt").readText()
  private val values = File("../keliver-compose-values/src/commonMain/kotlin/dev/keliver/compose/material3/GeneratedDefaults.kt").readText()

  /** The group writes only into `dev.keliver.compose.material3`: no scope interface or placeholder in another package. */
  @Test fun theGroupWritesNoScopeOrPlaceholderOfItsOwnInComposesMirrorSpace() {
    val files = File("../keliver-compose-material3-pickers-compose/src/commonMain/kotlin").walk().filter { it.isFile && it.name.startsWith("Generated") }.map { it.relativeTo(File("../keliver-compose-material3-pickers-compose/src/commonMain/kotlin")).path }.toSet()
    assertEquals(
      setOf(
        "dev/keliver/compose/material3/GeneratedPickers.kt",
        "dev/keliver/compose/material3/GeneratedRemotePickers.kt",
        // MS4-23: the group's own ComposeApi constants, in its own package (not Compose's mirror space).
        "dev/keliver/compose/material3pickers/api/GeneratedPickers.kt",
      ),
      files,
    )
    assertFalse("public interface" in pickers, "a scope interface is the base's")
    assertFalse("Placeholder: Compose's" in pickers, "a placeholder in Compose's mirror space is the base's (or the parameter is Any?)")
  }

  /** The base's `<Scope>Instance` is internal to core: the group implements the base's scope in a file-private object of its own. */
  @Test fun aSlotsScopeIsAFilePrivateObjectNamedWithTheGroupsSuffix() {
    assertTrue("private object ColumnScopeInstancePickers : dev.keliver.compose.foundation.layout.ColumnScope" in pickers, pickers)
    // A date picker dialog is a window: its slot is a place (design §51) whose content is the window's (§55).
    assertTrue("{ f -> windowBack.Content { f(ColumnScopeInstancePickers) } }" in pickers)
    assertFalse("import dev.keliver.compose.foundation.layout.ColumnScopeInstance" in pickers)
  }

  /**
   * A parameter of a type the base declares keeps it: `FocusRequester`, and `DialogProperties` since the values module has it (design §55;
   * it was `Any?`, "a type the base lacks", which the next test still covers).
   */
  @Test fun aParameterIsTypedByWhatTheBaseDeclares() {
    assertTrue("focusRequester: dev.keliver.compose.ui.focus.FocusRequester? = null," in pickers)
    assertTrue(Regex("""properties: [\w.]*\bDialogProperties\b""").containsMatchIn(pickers))
    assertFalse("properties: Any? = null," in pickers)
  }

  /**
   * A type the base declares only as an error stub (`@KeliverErrorStub`, deprecated at ERROR level: `ModalWideNavigationRailProperties`)
   * cannot be named in a signature, so a group's parameter of it is `Any?`. `ModalBottomSheetProperties` and `DpOffset` are classes of
   * the values module, and the overlays declare `BottomSheetScaffoldState` themselves (§58): the base has no stub of any of them.
   */
  @Test fun aTypeTheBaseDeclaresOnlyAsAnErrorStubIsAnyInTheGroup() {
    val overlays = File("../keliver-compose-material3-overlays-compose/src/commonMain/kotlin/dev/keliver/compose/material3/GeneratedOverlays.kt").readText()
    assertTrue("scaffoldState: dev.keliver.compose.material3.BottomSheetScaffoldState = rememberBottomSheetScaffoldState()," in overlays)
    assertTrue("offset: dev.keliver.compose.ui.unit.DpOffset = DpOffset(0.dp, 0.dp)," in overlays)
    assertTrue("properties: dev.keliver.compose.material3.ModalBottomSheetProperties = ModalBottomSheetProperties()," in overlays)
    val stubs = baseErrorStubClasses(BASE_GUEST.split(File.pathSeparator).map(::File))
    assertTrue("ModalWideNavigationRailProperties" in stubs["dev.keliver.compose.material3"].orEmpty(), stubs.keys.toString())
    assertFalse("BottomSheetScaffoldState" in stubs["dev.keliver.compose.material3"].orEmpty(), "the group's own class has no stub in the base")
    assertFalse("ModalBottomSheetProperties" in stubs["dev.keliver.compose.material3"].orEmpty(), "a values class has no stub")
    assertFalse("Text" in stubs["dev.keliver.compose.material3"].orEmpty(), "a generated widget is not an error stub")
  }

  /**
   * rv-395 M1: core skips every name a sibling guest declares, so an overload of a group's widget that the group does not generate
   * was an "unresolved reference". The group stubs its own widgets' other overloads (the stub sits beside the widget that owns
   * the name; core would need the group's overload list). Each is an ERROR-level stub with the Keliver reason, and a Compose
   * overload the group generates gets none.
   */
  @Test fun aGroupStubsTheOverloadsOfItsWidgetsItDoesNotGenerate() {
    val overlays = File("../keliver-compose-material3-overlays-compose/src/commonMain/kotlin/dev/keliver/compose/material3/GeneratedOverlays.kt").readText()
    val stubs = overlays.split("@Deprecated(").drop(1).map { it.substringBefore("\n\n") }
    fun stub(signature: String) = stubs.singleOrNull { signature in it } ?: error("no stub $signature in ${stubs.size}")
    for (sig in listOf("fun SearchBar(state: Any?, inputField: Any?,", "fun SearchBar(query: Any?,", "fun DockedSearchBar(query: Any?,", "fun AlertDialog(onDismissRequest: Any?, modifier: Any? = null, properties: Any? = null, content: Any?)")) {
      val s = stub(sig)
      assertTrue("level = DeprecationLevel.ERROR" in s && "@dev.keliver.compose.KeliverErrorStub" in s && "is not in the generated API" in s, s)
    }
    // The generated overload (inputField, expanded, onExpandedChange) is a widget, not also a stub.
    assertEquals(0, stubs.count { "fun SearchBar(inputField:" in it })
    assertTrue("public fun SearchBar(\n  inputField:" in overlays || "fun SearchBar(\n  inputField" in overlays, "the generated overload stays")
  }

  /** §50: a library's value that an event carries (`eventValues`) crosses as its wire class, both ways only when the screen passes a handler. */
  @Test fun coilsStatesCrossAsTheirWireAndHaveNoPlaceholder() {
    val coil = File("../keliver-compose-coil-compose/src/commonMain/kotlin/dev/keliver/coil3/compose/Generated.kt").readText()
    assertFalse("class AsyncImagePainter" in coil, "the guest's own AsyncImagePainter is written by hand")
    val success = "if (onSuccess == null) null else ({ w -> w.toEventValue<dev.keliver.coil3.compose.AsyncImagePainter.State.Success>(request_model)?.let(onSuccess) })"
    assertTrue("    onSuccess = $success,\n" in coil, coil)
    assertTrue("    onState = if (onState == null) null else (" in coil, coil)
    val schema = File("../keliver-compose-coil-schema/src/main/kotlin/dev/keliver/compose/coil/Generated.kt").readText()
    assertTrue("val onSuccess: ((dev.keliver.compose.wire.ImageStateWire) -> Unit)?" in schema, schema)
    val host = File("../keliver-compose-coil-composeui/src/commonMain/kotlin/dev/keliver/compose/coil/composeui/Generated.kt").readText()
    assertTrue("{ a: coil3.compose.AsyncImagePainter.State.Success -> modelReports.send(a, send) }" in host, host)
    // The number of the model's request: sent only for a handler, never stored in a frame, and null from a bundle built before it.
    assertTrue("    modelRequest = if (onState == null) null else request_model,\n" in coil, coil)
    assertTrue("    modelRequest = if (onLoading == null && onSuccess == null && onError == null) null else request_model,\n" in coil, coil)
    assertEquals(2, Regex("@Property\\(\\d+\\) @NeverCached val modelRequest: kotlin.Int\\? = null,").findAll(schema).count(), schema)
    assertTrue("val modelReports = rememberReports(model, p_modelRequest)" in host, host)
    // The canvas has no state to give them, and still draws the image.
    val canvas = File("../portal-compose-render/src/commonMain/kotlin/dev/keliver/portal/compose/render/GeneratedEditorRender_Coil.kt").readText()
    assertTrue("\"dev.keliver.coil3.compose.AsyncImage#2\" -> {" in canvas && "onSuccess" !in canvas && "K11 event" !in canvas, canvas)
  }

  /** A `*Defaults` function that returns Unit draws (DatePicker's default `title`): it is an error stub, not a factory of `kotlin.Unit`. */
  @Test fun aDefaultsFunctionThatDrawsIsNotAFactory() {
    assertFalse(File("../keliver-compose-values/src/commonMain/kotlin/dev/keliver/kotlin").exists(), "no mirror of kotlin.Unit")
    assertTrue("`DatePickerDefaults.DatePickerTitle`: it is a composable that draws, not a value" in values)
  }

  /** A factory default naming a member of its own `*Defaults` object is snapshotted (`YearMonthSkeleton` is `"yMMMM"`). */
  @Test fun aFactoryDefaultNamingItsOwnersMemberIsSnapshotted() {
    assertTrue("yearSelectionSkeleton: kotlin.String = \"yMMMM\"," in values, values.substringAfter("fun dateFormatter(").take(400))
    // MS4-45c: the object's public constant is the guest's too, with the same value (design §39).
    assertTrue("public val YearMonthSkeleton: kotlin.String = \"yMMMM\"" in values)
  }

  /** rv-395 L5: the host's replay names the public constants (so a Compose that changes one is followed), the guest's mirror keeps the snapshot. */
  @Test fun theHostReplayNamesAPublicOwnerMemberInsteadOfItsValue() {
    val host = File("../keliver-compose-core-composeui/src/commonMain/kotlin/dev/keliver/compose/core/composeui/Generated.kt").readText()
    val replay = host.lines().first { l -> "?: androidx.compose.material3.DatePickerDefaults.YearMonthSkeleton" in l }
    assertTrue("call.arg<kotlin.String>(1) ?: androidx.compose.material3.DatePickerDefaults.YearMonthSkeleton" in replay, replay)
    assertFalse("\"yMMMM\"" in host, "no snapshot of the skeleton in the host")
    assertTrue("yearSelectionSkeleton: kotlin.String = \"yMMMM\"," in values, "the guest's mirror keeps the snapshot")
  }

  /**
   * A slot whose default names a `*Defaults` member the guest has not got (`DatePicker`'s `title`: `{ DatePickerDefaults.DatePickerTitle(…) }`)
   * is left to Compose's default when the screen leaves it out, which the stand-in says (MS4-08's presence split, [HostOnlyDefaultsTest]);
   * a screen's own title, or null, crosses.
   */
  @Test fun aSlotWhoseDefaultTheGuestCannotWriteIsLeftToTheHost() {
    val generated = pickers.substringAfter("public fun DatePicker(\n").substringBefore("\n) {")
    for (slot in listOf("title", "headline")) {
      assertTrue(Regex("""$slot: \(?@androidx\.compose\.runtime\.Composable .*\? = dev\.keliver\.compose\.wire\.HostDefaultSlot,""").containsMatchIn(generated), generated)
    }
    assertFalse("'title': its default:" in pickers, "no error stub for it")
  }

  /** The base's factory-made types are read from its values (so the group's plan of `DatePickerDefaults.colors(…, dateTextFieldColors)` is the owner's). */
  @Test fun theBasesFactoryMadeTypesAreReadFromItsValues() {
    val made = baseFactoryMadeTypes(listOf(File("../keliver-compose-values/src/commonMain/kotlin")))
    assertTrue("androidx.compose.material3.TextFieldColors" in made && "androidx.compose.material3.ButtonColors" in made, made.toString())
    assertFalse(made.any { it.endsWith("Defaults") }, "the `*Defaults` objects are not factory-made types")
  }
}
