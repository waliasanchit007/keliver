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
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

/**
 * MS4-17d (docs/COMPOSE_GENERATOR_DESIGN.md §30): a G1 call record as a widget's own parameter. The guest's
 * value is the values module's mirror (named in the widget API by `GeneratedCallAliases.kt`), the wire its
 * record (`CallRecordWire`), and the host's renderer replays it into the real widget call.
 */
class CallRecordParamTest {
  private val schema = File("../keliver-compose-core-schema/src/main/kotlin/dev/keliver/compose/core/Generated.kt").readText()
  private val guest = listOf("material3", "foundation/text").joinToString("\n") {
    File("../keliver-compose-core-compose/src/commonMain/kotlin/dev/keliver/compose/$it/Generated.kt").readText()
  }
  private val host = File("../keliver-compose-core-composeui/src/commonMain/kotlin/dev/keliver/compose/core/composeui/Generated.kt").readText()
  private val aliasRoot = File("../keliver-compose-calls/src/commonMain/kotlin/dev/keliver/compose")

  @AfterTest fun reset() {
    TypeMap.callRecord.clear()
  }

  /** Each listed type has its widget-API name, a typealias of the mirror, and its constructors forward. */
  @Test fun widgetAliasesNameTheMirrorsInTheWidgetApi() {
    val text = aliasRoot.walk().filter { it.name == GENERATED_CALL_ALIASES }.joinToString("\n") { it.readText() }
    for (fq in loadValuesConfig(File("values.json")).widgetAliases) {
      val simple = fq.substringAfterLast('.')
      val mirror = "dev.keliver.calls." + fq.removePrefix("androidx.")
      assertTrue("public typealias $simple = $mirror\n" in text, "$fq: a typealias of its mirror")
    }
    // Both KeyboardOptions constructors the mirror has forward, with the mirror's parameters.
    assertEquals(2, Regex("""public fun KeyboardOptions\(""").findAll(text).count())
    // §59: an app writes its own VisualTransformation, so these four are classes by hand and have no recorded mirror.
    assertTrue("VisualTransformation" !in text)
    assertTrue("VisualTransformation" !in File("../keliver-compose-calls/src/commonMain/kotlin/dev/keliver/calls/compose/ui/text/input/GeneratedCalls.kt").readText())
    // The placeholders they replace are gone from the guest module.
    assertTrue("public class KeyboardOptions private constructor()" !in guest)
  }

  /** The six text fields carry `keyboardOptions`, the three `String` ones `visualTransformation`, as call records. */
  @Test fun theTextFieldsCarryTheRecordsOnTheWire() {
    // (the six, the two secure fields (MS4-17e) and the three `TextFieldValue` fields (U76))
    assertEquals(11, Regex("""val keyboardOptions: dev\.keliver\.compose\.wire\.CallRecordWire\?,""").findAll(schema).count())
    assertEquals(6, Regex("""val visualTransformation: dev\.keliver\.compose\.wire\.CallRecordWire\?,""").findAll(schema).count())
    // The guest sends the record only when it differs from Compose's default (design §5, case 3).
    assertEquals(11, Regex("""keyboardOptions = if \(keyboardOptions == default_keyboardOptions\) null else dev\.keliver\.compose\.internal\.callRecordWire\(keyboardOptions\),""").findAll(guest).count())
    // The host replays it, and passes Compose's own default when the guest sent none (or this host cannot replay it).
    assertEquals(
      9,
      Regex("""val keyboardOptions = \(p_keyboardOptions as dev\.keliver\.compose\.wire\.CallRecordWire\?\)\?\.replayAs<androidx\.compose\.foundation\.text\.KeyboardOptions>\(\) \?: KeyboardOptions\.Default""").findAll(host).count(),
    )
    assertEquals(6, Regex("""replayAs<androidx\.compose\.ui\.text\.input\.VisualTransformation>\(\) \?: VisualTransformation\.None""").findAll(host).count())
    // §59: an app's own transformation crosses as what it gave: a late property, null by default, never in a stored frame.
    assertEquals(6, Regex("""@NeverCached val visualTransformationResult: dev\.keliver\.compose\.wire\.TransformedTextWire\? = null,""").findAll(schema).count())
    assertEquals(6, Regex("""visualTransformation = dev\.keliver\.compose\.internal\.visualTransformationWire\(visualTransformation\),\n +visualTransformationResult = dev\.keliver\.compose\.internal\.rememberTransformedText\(value, visualTransformation\),""").findAll(guest).count())
    assertEquals(3, Regex("""val visualTransformation = p_visualTransformationResult\?\.let \{ rememberHostVisualTransformation\(it, value\) } \?: """).findAll(host).count())
    assertEquals(3, Regex("""val visualTransformation = p_visualTransformationResult\?\.let \{ rememberHostVisualTransformation\(it, value\.text\) } \?: """).findAll(host).count())
    // The secure fields' own default (Compose's is private to material3): a password keyboard without auto-correct.
    assertEquals(
      2,
      Regex("""replayAs<androidx\.compose\.foundation\.text\.KeyboardOptions>\(\) \?: KeyboardOptions\(autoCorrectEnabled = false, keyboardType = KeyboardType\.Password\)""").findAll(host).count(),
    )
  }

  /**
   * MS4-17e (§30.2): `SecureTextField` and `OutlinedSecureTextField` are generated widgets. `TextObfuscationMode` is a call
   * record (an alias, like `KeyboardType`) and the obfuscation `Char` a wire primitive, a one-character string in a record.
   */
  @Test fun theSecureFieldsAreGeneratedWithTheObfuscationParameters() {
    for (name in listOf("SecureTextField", "OutlinedSecureTextField")) {
      assertTrue(Regex("""public fun $name\(\n {2}state: dev\.keliver\.compose\.foundation\.text\.input\.TextFieldState,""").containsMatchIn(guest), "$name: a generated guest function")
    }
    assertEquals(2, Regex("""val textObfuscationMode: dev\.keliver\.compose\.wire\.CallRecordWire\?,""").findAll(schema).count())
    assertEquals(2, Regex("""val textObfuscationCharacter: kotlin\.Char\?,""").findAll(schema).count())
    // Compose's `DefaultObfuscationCharacter` is private to its file: the default is the bullet itself, in the guest and on the host.
    // (each field's function and its error overload)
    assertEquals(4, Regex("""textObfuscationCharacter: kotlin\.Char = '\\u2022',""").findAll(guest).count())
    assertEquals(2, Regex("""\(p_textObfuscationCharacter as kotlin\.Char\?\) \?: '\\u2022'""").findAll(host).count())
    assertEquals(2, Regex("""replayAs<androidx\.compose\.foundation\.text\.input\.TextObfuscationMode>\(\) \?: TextObfuscationMode\.RevealLastTyped""").findAll(host).count())
    // The mirror and its producers, in the values lock (an append: Hidden, RevealLastTyped, System, Visible).
    val lock = File("values.lock.json").readText()
    for (c in listOf("Hidden", "RevealLastTyped", "System", "Visible")) {
      assertTrue("androidx.compose.foundation.text.input.TextObfuscationMode.Companion#$c" in lock, c)
    }
    assertTrue(
      """androidx.compose.ui.text.input.PasswordVisualTransformation#<init>(mask:Char)": {
      "tag": 641,
      "since": 1,
      "wire": {
        "mask": """ in lock,
      "PasswordVisualTransformation's mask is on the wire, at its old tag",
    )
  }

  /**
   * `keyboardActions` (the three `String` fields) is bound to its widget: the guest sends which actions have a
   * handler, the host's action comes back as the widget's own event (a synthetic lock name), and the host makes
   * Compose's `KeyboardActions` from the binding.
   */
  @Test fun keyboardActionsAreBoundToTheirWidget() {
    // The three `String` fields and the three `TextFieldValue` ones (U76).
    assertEquals(6, Regex("""val keyboardActions: dev\.keliver\.compose\.wire\.KeyboardActionsWire\?,""").findAll(schema).count())
    assertEquals(6, Regex("""val keyboardActionsEvent: \(\(kotlin\.Int\) -> Unit\)\?,""").findAll(schema).count())
    assertEquals(6, Regex("""val keyboardActionsBinding = dev\.keliver\.compose\.internal\.rememberKeyboardActionsBinding\(keyboardActions\)""").findAll(guest).count())
    assertEquals(6, Regex("""keyboardActions = keyboardActionsBinding\.wire,\n {4}keyboardActionsEvent = keyboardActionsBinding::onEvent,""").findAll(guest).count())
    assertEquals(6, Regex("""val keyboardActions = rememberHostKeyboardActions\(p_keyboardActions as dev\.keliver\.compose\.wire\.KeyboardActionsWire\?\) \{ code -> flushHeld\(mayEmptyField\(code\)\); p_keyboardActionsEvent\?\.invoke\(code\) \}""").findAll(host).count())
    // A modifier's event (a size, the focus) is not a key of the keyboard: it sends the held text, and says nothing of a Send.
    // (Seven: the search field of design §58 holds text too, and has no `keyboardActions`.)
    assertEquals(7, Regex("""\{ handle -> flushHeld\(false\); send\(handle\) \}""").findAll(host).count())
    // No `String` field's stub fails on it any more, and the placeholder class is gone (the hand-written one replaces it).
    assertTrue("'keyboardActions': a androidx.compose.foundation.text.KeyboardActions cannot cross" !in guest)
    assertTrue("public class KeyboardActions private constructor()" !in guest)
    // The event is appended to the lock (the parameter's own tag is Compose's index): a tag and a level for each field.
    val lock = File("core.lock.json").readText()
    assertEquals(12, Regex(""""keyboardActions\.event": \d+""").findAll(lock).count())
    // `onKeyboardAction` (the three TextFieldState fields and the two secure ones (MS4-17e), nullable) is bound the same way; the host passes null without a handler.
    assertEquals(5, Regex("""val onKeyboardAction: dev\.keliver\.compose\.wire\.KeyboardActionsWire\?,""").findAll(schema).count())
    assertEquals(5, Regex("""val onKeyboardActionEvent: \(\(kotlin\.Int\) -> Unit\)\?,""").findAll(schema).count())
    assertEquals(5, Regex("""val onKeyboardActionBinding = dev\.keliver\.compose\.internal\.rememberKeyboardActionHandlerBinding\(onKeyboardAction\)""").findAll(guest).count())
    assertEquals(5, Regex("""val onKeyboardAction = rememberHostKeyboardActionHandler\(p_onKeyboardAction as dev\.keliver\.compose\.wire\.KeyboardActionsWire\?\) \{ code -> p_onKeyboardActionEvent\?\.invoke\(code\) \}""").findAll(host).count())
    assertEquals(10, Regex(""""onKeyboardAction\.event": \d+""").findAll(lock).count())
    val record = TypeRef("androidx.compose.foundation.text.KeyboardActions")
    val modifier = DeclInfo("x.m(a)", "x", "m", null, null, listOf(ParamInfo("a", record, hasDefault = true, defaultText = "KeyboardActions.Default")), TypeRef(MODIFIER), false)
    assertEquals(ParamKind.DROP, classify(modifier).single().kind)
  }

  /**
   * `inputTransformation` and `outputTransformation` stay out (they run synchronously on every keystroke or draw):
   * every overload that takes one says so and names the guest's own filter instead.
   */
  @Test fun transformationsSayWhyTheyDoNotCrossAndWhatToDo() {
    val input = Regex("""Keliver: 'inputTransformation': an InputTransformation runs synchronously on every keystroke[^"]*onValueChange""")
    val output = Regex("""Keliver: 'outputTransformation': an OutputTransformation runs synchronously every time the host draws the text[^"]*onValueChange""")
    // The three TextFieldState fields' error overloads: in the annotation and in the body.
    // (and the two secure fields', MS4-17e: they take no outputTransformation)
    assertEquals(10, input.findAll(guest).count())
    assertEquals(6, output.findAll(guest).count())
    assertTrue("cannot cross to the host in this version of the generated API" !in Regex("""'(in|out)putTransformation': [^.]*\.""").findAll(guest).joinToString { it.value })
  }

  /** A modifier's defaulted or a nullable call-record parameter is not generated: dropped, with its own message. */
  @Test fun onlyAWidgetsNonNullParameterCrosses() {
    TypeMap.callRecord += "androidx.compose.foundation.text.KeyboardOptions"
    val record = TypeRef("androidx.compose.foundation.text.KeyboardOptions")
    fun decl(returns: String, type: TypeRef) = DeclInfo(
      spec = "x.Foo(a)",
      pkg = "androidx.compose.foundation.text",
      name = "Foo",
      owner = null,
      receiver = null,
      params = listOf(ParamInfo("a", type, hasDefault = true, defaultText = "KeyboardOptions.Default")),
      returns = TypeRef(returns),
      isInline = false,
    )
    val widget = classify(decl("kotlin.Unit", record)).single()
    assertEquals(ParamKind.VALUE, widget.kind)
    assertEquals(DefaultCase.EXPRESSION, widget.defaultCase)
    assertEquals("dev.keliver.compose.wire.CallRecordWire?", TypeMap.wireType(record, nullable = true))
    assertEquals("dev.keliver.compose.internal.callRecordWire(a)", TypeMap.sendExpr(record, "a"))
    // §52: a modifier's REQUIRED one crosses (`paddingFrom(alignmentLine)`); the host leaves the modifier off when it cannot make it.
    val required = decl(MODIFIER, record).copy(params = listOf(ParamInfo("a", record, hasDefault = false, defaultText = null)))
    assertEquals(ParamKind.VALUE, classify(required).single().kind)
    for (c in listOf(classify(decl(MODIFIER, record)).single(), classify(decl("kotlin.Unit", record.copy(nullable = true))).single())) {
      assertEquals(ParamKind.DROP, c.kind)
      assertEquals(CALL_RECORD_ELSEWHERE, c.reason)
      assertTrue("§30" in dropMessage(loadConfig(File("core.json")), c), dropMessage(loadConfig(File("core.json")), c))
    }
  }

  /** A `callRecordTypes` entry without its alias fails the generation (the stubs would not compile). */
  @Test fun aCallRecordTypeNeedsItsAlias() {
    val e = assertFailsWith<IllegalArgumentException> {
      generate(
        Config(
          group = "g",
          schemaPackage = "p",
          schemaName = "S",
          dependencies = emptyList(),
          declarations = emptyList(),
          errors = emptyList(),
          typeMessages = emptyMap(),
          icons = emptyList(),
          extras = emptyList(),
          callRecordTypes = listOf("androidx.compose.foundation.text.KeyboardActions"),
        ),
        Lock("g"),
        classpath = emptyList(),
        sources = emptyList(),
        callsRoots = listOf(File("../keliver-compose-calls/src/commonMain/kotlin")),
      )
    }
    assertTrue("no widgetAliases entry" in e.message.orEmpty(), e.message)
  }

  /**
   * A group with a base may list them since MS4-17h (§40): the replay helper is core's runtime, public for generated code, and the
   * group's scoped modifiers and `*Defaults` factories take call records. The `*Defaults` objects core writes into its guest are the
   * values owner's alone.
   */
  @Test fun aBasedGroupMayListCallRecordTypesButNotGuestDefaultsOwners() {
    val f = File.createTempFile("cfg", ".json").also {
      it.deleteOnExit()
      it.writeText("""{"group":"g","schemaPackage":"p","schemaName":"S","declarations":[],"base":"dev.keliver.compose.core","callRecordTypes":["x.Y"]}""")
    }
    assertEquals(listOf("x.Y"), loadConfig(f).callRecordTypes)
    val g = File.createTempFile("cfg", ".json").also {
      it.deleteOnExit()
      it.writeText("""{"group":"g","schemaPackage":"p","schemaName":"S","declarations":[],"base":"dev.keliver.compose.core","guestDefaultsOwners":["x.YDefaults"]}""")
    }
    val e = assertFailsWith<IllegalArgumentException> { loadConfig(g) }
    assertTrue("guestDefaultsOwners is the values owner's" in e.message.orEmpty(), e.message)
  }
}
