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
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject

/** NF5 A1: the frame-rule emitter (FrameRules.kt) on synthetic declarations and on the frozen fixture config. */
class FrameRuleEmitterTest {
  private val unit = TypeRef("kotlin.Unit")
  private val onClick = TypeRef("kotlin.Function0", args = listOf(unit))

  private val label = DeclInfo(
    "androidx.compose.material3.Label(text,color,enabled,shape,onClick,modifier)",
    "androidx.compose.material3",
    "Label",
    null,
    null,
    listOf(
      ParamInfo("text", TypeRef("kotlin.String"), false),
      ParamInfo("color", TypeRef("androidx.compose.ui.graphics.Color"), false),
      ParamInfo("enabled", TypeRef("kotlin.Boolean"), false),
      ParamInfo("shape", TypeRef("androidx.compose.ui.graphics.Shape"), false),
      ParamInfo("onClick", onClick, false),
      ParamInfo("modifier", TypeRef(MODIFIER), true, "Modifier"),
    ),
    unit,
    false,
    isComposable = true,
  )

  private val tap = DeclInfo(
    "androidx.compose.foundation.tap(enabled,tint,onClick)",
    "androidx.compose.foundation",
    "tap",
    null,
    TypeRef(MODIFIER),
    listOf(
      ParamInfo("enabled", TypeRef("kotlin.Boolean"), false),
      ParamInfo("tint", TypeRef("androidx.compose.ui.graphics.Color"), true, "LocalTint.current"),
      ParamInfo("onClick", onClick, false),
    ),
    TypeRef(MODIFIER),
    false,
  )

  private fun config(frameRules: FrameRulesConfig?, scrollContainers: List<String> = emptyList()) = Config(
    "g", "dev.example.schema", "S", emptyList(), listOf(label.spec, tap.spec), emptyList(), emptyMap(), emptyList(), emptyList(),
    scrollContainers = scrollContainers,
    frameRules = frameRules,
  )

  private fun schemaOf(config: Config): String =
    Emitter(config, plan(config, listOf(label, tap), LockBuilder(Lock("g")))).schema().second

  private fun rules(vararg exceptions: FrameRuleException) = FrameRulesConfig(exceptions.toList())

  @Test fun aGroupWithoutFrameRulesIsUnannotated() {
    val schema = schemaOf(config(null))
    assertFalse("@Replayable" in schema, schema)
    assertFalse("@NotData" in schema)
    assertFalse("import dev.keliver.schema.NotData" in schema)
    assertTrue("  @Property(1) val text: kotlin.String,\n" in schema, schema)
    // The import block is as before the frame rules.
    assertTrue("import dev.keliver.schema.Widget\n\n" in schema)
  }

  @Test fun eachValueGetsItsCategorysAnnotation() {
    val schema = schemaOf(config(rules()))
    assertTrue("@Replayable\n@Widget(1)\npublic data class GenLabel1(\n" in schema, schema)
    assertTrue("  @Property(1) val text: kotlin.String,\n" in schema, "text: none, so Shell replaces it")
    assertTrue("  @Property(2) @NotData val color: dev.keliver.compose.ui.graphics.Color,\n" in schema)
    assertTrue("  @Property(3) val enabled: kotlin.Boolean,\n" in schema, "a primitive: left for the review list")
    assertTrue("  @Property(4) @StyleToken val shape: dev.keliver.compose.ui.graphics.Shape,\n" in schema)
    assertTrue("  @Property(5) val onClick: (() -> Unit)?,\n" in schema, "an event: no value")
    assertTrue("import dev.keliver.schema.NotData\nimport dev.keliver.schema.Replayable\nimport dev.keliver.schema.StyleToken\n\n" in schema, schema)
  }

  @Test fun anImageModelIsAUrl() {
    val image = DeclInfo(
      "androidx.compose.ui.Image(model,contentDescription)",
      "androidx.compose.ui",
      "Image",
      null,
      null,
      listOf(
        ParamInfo("model", TypeRef(TypeMap.IMAGE_MODEL), false),
        ParamInfo("contentDescription", TypeRef("kotlin.String"), false),
      ),
      unit,
      false,
      isComposable = true,
    )
    val config = Config(
      "g", "dev.example.schema", "S", emptyList(), listOf(image.spec), emptyList(), emptyMap(), emptyList(), emptyList(),
      frameRules = rules(),
    )
    val schema = Emitter(config, plan(config, listOf(image), LockBuilder(Lock("g")))).schema().second
    assertTrue("  @Property(1) @Url val model: kotlin.String?,\n" in schema, schema)
    assertTrue("  @Property(2) val contentDescription: kotlin.String,\n" in schema, "text: none")
    assertTrue("import dev.keliver.schema.Url\n" in schema, schema)
    assertTrue("@Replayable\n@Widget(1)" in schema, schema)
  }

  @Test fun aModifiersBookkeepingIsNotData() {
    val schema = schemaOf(config(rules()))
    assertTrue("@Replayable\n@Modifier(1)\npublic data class GenTap1(\n" in schema, schema)
    assertTrue("  val enabled: kotlin.Boolean,\n" in schema)
    assertTrue("  @NotData val tint: dev.keliver.compose.ui.graphics.Color,\n" in schema)
    assertTrue("  @NotData val tintIsDefault: kotlin.Boolean,\n" in schema, "a case-2 default's flag")
    assertTrue("  @NotData val onClick: kotlin.Int,\n" in schema, "an event's handle")
  }

  /** MS4-36 slice 2: a modifier the config lists under `hostReports` is `@HostReport` (its events are the host's own reports). */
  @Test fun aHostReportModifierIsAnnotatedAndAnUnknownSpecFailsGeneration() {
    val reporting = FrameRulesConfig(emptyList(), hostReports = setOf(tap.spec))
    val schema = schemaOf(config(reporting))
    assertTrue("@Replayable\n@HostReport\n@Modifier(1)\npublic data class GenTap1(" in schema, schema)
    assertTrue("import dev.keliver.schema.HostReport\n" in schema)
    assertFalse("@HostReport\n@Widget" in schema)

    val c = config(FrameRulesConfig(emptyList(), hostReports = setOf("androidx.compose.foundation.nothing()")))
    val p = plan(c, listOf(label, tap), LockBuilder(Lock("g")))
    val failure = assertFailsWith<IllegalArgumentException> { FrameRuleEmitter(c, p.filterIsInstance<Plan.Generated>()).checkExceptions() }
    assertTrue("hostReports names no generated modifier" in failure.message.orEmpty(), failure.message)
  }

  @Test fun exceptionsClassifyByParameterOrByDeclaration() {
    val schema = schemaOf(
      config(
        rules(
          FrameRuleException(null, "enabled", "NotData", false, "everywhere in the group"),
          FrameRuleException(label.spec, "text", "StyleToken", false, "this text is a code"),
        ),
      ),
    )
    assertTrue("  @Property(3) @NotData val enabled: kotlin.Boolean,\n" in schema, schema)
    assertTrue("  @NotData val enabled: kotlin.Boolean,\n" in schema)
    assertTrue("  @Property(1) @StyleToken val text: kotlin.String,\n" in schema)
  }

  @Test fun anExceptionCanTakeADeclarationOffReplayable() {
    val schema = schemaOf(config(rules(FrameRuleException(label.spec, null, null, true, "a dialog"))))
    assertTrue("/\n@Widget(1)\npublic data class GenLabel1(" in schema, schema)
    assertTrue("@Replayable\n@Modifier(1)" in schema, "the other declarations keep theirs")
  }

  @Test fun aScrollContainerScrolls() {
    val schema = schemaOf(config(rules(), scrollContainers = listOf(label.spec)))
    assertTrue("@Replayable\n@AtOrigin\n@Widget(1)\n" in schema, schema)
  }

  @Test fun anUnclassifiedTypeFailsClosed() {
    val unknown = Classified(ParamInfo("thing", TypeRef("com.example.Unknown"), false), ParamKind.VALUE, DefaultCase.NONE)
    val p = Plan.Generated(label, LockEntry(1, "GenLabel1", mapOf("thing" to 1), 1), listOf(unknown))
    val emitter = FrameRuleEmitter(config(rules()), listOf(p))
    assertEquals("", emitter.memberAnnotations(p), "no @Replayable: nothing is replayable by default")
    assertEquals("", emitter.valueAnnotation(p, unknown))
  }

  @Test fun anExceptionThatMatchesNothingIsRefused() {
    val config = config(rules(FrameRuleException(null, "nope", "NotData", false, "stale")))
    val plans = plan(config, listOf(label, tap), LockBuilder(Lock("g"))).filterIsInstance<Plan.Generated>()
    val message = runCatching { FrameRuleEmitter(config, plans).checkExceptions() }.exceptionOrNull()?.message.orEmpty()
    assertTrue("g.json frameRules: this exception matches no generated parameter: *#nope" in message, message)
    // One that matches passes. Each generation runs this check over the whole group, so
    // checkComposeApi fails on a stale exception in a group's config.
    FrameRuleEmitter(config(rules(FrameRuleException(label.spec, "text", "StyleToken", false, "x"))), plans).checkExceptions()
  }

  @Test fun theConfigSaysWhyForEachException() {
    val o = Json.parseToJsonElement("""{"exceptions": [{"param": "alpha", "rule": "NotData"}]}""").jsonObject
    val message = runCatching { loadFrameRules(o) }.exceptionOrNull()?.message.orEmpty()
    assertTrue("every exception says why" in message, message)
    val bad = Json.parseToJsonElement("""{"exceptions": [{"param": "alpha", "rule": "Data", "why": "x"}]}""").jsonObject
    assertNotNull(runCatching { loadFrameRules(bad) }.exceptionOrNull())
  }

  @Test fun everyGeneratedGroupHasFrameRules() {
    // MS4_PLAN 2.2: A1 classified the prototype's group; MS4-36 carries the rules to the product's groups.
    // icons-core has no schema (an icon resolver, not a widget group: loadConfig does not read it), so it has none.
    for (group in listOf("rich", "core", "coil", "material3-pickers", "material3-overlays")) {
      assertNotNull(loadConfig(configFile("$group.json")).frameRules, "$group.json has frameRules")
    }
    assertFalse("frameRules" in File("icons-core.json").readText())
  }

  @Test fun aControlsOwnStateIsAReviewedValueNotAnAnnotation() {
    val state = Classified(ParamInfo("state", TypeRef("androidx.compose.ui.state.ToggleableState"), false), ParamKind.VALUE, DefaultCase.NONE)
    val p = Plan.Generated(label, LockEntry(1, "GenLabel1", mapOf("state" to 1), 1), listOf(state))
    val emitter = FrameRuleEmitter(config(rules()), listOf(p))
    assertEquals("@Replayable\n", emitter.memberAnnotations(p), "the type has a category, so the member stays replayable")
    assertEquals("", emitter.valueAnnotation(p, state), "no annotation: it goes to the review list, as `checked`")
  }

  @Test fun aCallRecordIsAStyleTokenAndALayoutRuleIsNotData() {
    val record = "androidx.compose.material3.SomeAnchor"
    TypeMap.callRecord += record
    try {
      val call = Classified(ParamInfo("anchor", TypeRef(record), false), ParamKind.VALUE, DefaultCase.NONE)
      val rule = Classified(ParamInfo("size", TypeRef("androidx.compose.foundation.layout.IntrinsicSize"), false), ParamKind.VALUE, DefaultCase.NONE)
      val p = Plan.Generated(label, LockEntry(1, "GenLabel1", mapOf("anchor" to 1, "size" to 2), 2), listOf(call, rule))
      val emitter = FrameRuleEmitter(config(rules()), listOf(p))
      assertEquals("@StyleToken ", emitter.valueAnnotation(p, call))
      assertEquals("@NotData ", emitter.valueAnnotation(p, rule))
      assertEquals("@Replayable\n", emitter.memberAnnotations(p))
    } finally {
      TypeMap.callRecord -= record
    }
  }

  @Test fun aNonNullHostStateHandleFailsClosedUntilItsOwnHookExists() {
    val handle = "androidx.compose.material3.SomeState"
    TypeMap.remoteState += handle
    try {
      val state = Classified(ParamInfo("state", TypeRef(handle), false), ParamKind.VALUE, DefaultCase.NONE)
      val p = Plan.Generated(label, LockEntry(1, "GenLabel1", mapOf("state" to 1), 1), listOf(state))
      assertEquals("", FrameRuleEmitter(config(rules()), listOf(p)).memberAnnotations(p), "a drawer's state: per-widget hooks are costed")
    } finally {
      TypeMap.remoteState -= handle
    }
  }

  /**
   * MS4-36 slice 2b: a non-null handle the config records at its origin (`origins`) is `@StyleToken`, its member `@Replayable`
   * and `@AtOrigin` (the recorder asks its renderer's `FrameOrigin`); an origin that names no such handle fails generation.
   */
  @Test fun aNonNullHostStateHandleTheConfigRecordsAtItsOriginIsReplayableAndScrolls() {
    val handle = "androidx.compose.material3.SomeState"
    TypeMap.remoteState += handle
    try {
      val state = Classified(ParamInfo("state", TypeRef(handle), false), ParamKind.VALUE, DefaultCase.NONE)
      val p = Plan.Generated(label, LockEntry(1, "GenLabel1", mapOf("state" to 1), 1), listOf(state))
      val origin = FrameRuleOrigin(label.spec, "state", "a closed drawer")
      val emitter = FrameRuleEmitter(config(FrameRulesConfig(emptyList(), origins = listOf(origin))), listOf(p))
      assertEquals("@StyleToken ", emitter.valueAnnotation(p, state))
      assertEquals("@Replayable\n@AtOrigin\n", emitter.memberAnnotations(p))
      assertEquals(listOf("state"), emitter.originParams(label.spec))
      emitter.checkExceptions()

      // The same handle, nullable, is not an origin: it is the handle that blocks while present.
      val nullable = Classified(ParamInfo("state", TypeRef(handle, nullable = true), true), ParamKind.VALUE, DefaultCase.NONE)
      val q = Plan.Generated(label, LockEntry(1, "GenLabel1", mapOf("state" to 1), 1), listOf(nullable))
      val failure = assertFailsWith<IllegalArgumentException> {
        FrameRuleEmitter(config(FrameRulesConfig(emptyList(), origins = listOf(origin))), listOf(q)).checkExceptions()
      }
      assertTrue("non-null host-state handle" in failure.message.orEmpty(), failure.message)

      // An origin on a member the config also takes off @Replayable, or on a parameter that is no handle, is refused.
      val off = FrameRuleException(label.spec, null, null, true, "a window")
      assertFailsWith<IllegalArgumentException> {
        FrameRuleEmitter(config(FrameRulesConfig(listOf(off), origins = listOf(origin))), listOf(p)).checkExceptions()
      }
      assertFailsWith<IllegalArgumentException> {
        FrameRuleEmitter(config(FrameRulesConfig(emptyList(), origins = listOf(FrameRuleOrigin(label.spec, "text", "no handle")))), listOf(p)).checkExceptions()
      }
    } finally {
      TypeMap.remoteState -= handle
    }
  }

  /**
   * MS4-36 slice 2c (NF5's decision 14): a text input the config replays empty (`replayEmpty`: a field's `String` value, or its
   * `TextFieldState` handle) is `@NeverCached` (the typed text is never stored) and its member stays `@Replayable`; an entry that
   * names no such parameter, or a member also taken off `@Replayable`, fails generation.
   */
  @Test fun aTextInputTheConfigReplaysEmptyIsNeverCachedAndItsMemberReplays() {
    val value = Classified(ParamInfo("value", TypeRef("kotlin.String"), false), ParamKind.VALUE, DefaultCase.NONE)
    val p = Plan.Generated(label, LockEntry(1, "GenLabel1", mapOf("value" to 1), 1), listOf(value))
    val entry = FrameRuleOrigin(label.spec, "value", "live text input")
    val emitter = FrameRuleEmitter(config(FrameRulesConfig(emptyList(), replayEmpty = listOf(entry))), listOf(p))
    assertEquals("@NeverCached ", emitter.valueAnnotation(p, value))
    assertEquals("@Replayable\n", emitter.memberAnnotations(p))
    assertTrue(emitter.replaysEmpty(label.spec, "value"))
    assertTrue(!emitter.replaysEmpty(label.spec, "other"))
    // The answered count (about one per keystroke) of such a field is `@NeverCached` too; without rules there is no annotation.
    assertEquals("@NeverCached ", emitter.neverCachedAnnotation())
    assertEquals("", FrameRuleEmitter(config(null), listOf(p)).neverCachedAnnotation())
    emitter.checkExceptions()

    // A parameter that is neither a String nor a TextFieldState, an unknown one, or a member that is also off: refused.
    val flag = Classified(ParamInfo("value", TypeRef("kotlin.Boolean"), false), ParamKind.VALUE, DefaultCase.NONE)
    val q = Plan.Generated(label, LockEntry(1, "GenLabel1", mapOf("value" to 1), 1), listOf(flag))
    assertFailsWith<IllegalArgumentException> { FrameRuleEmitter(config(FrameRulesConfig(emptyList(), replayEmpty = listOf(entry))), listOf(q)).checkExceptions() }
    assertFailsWith<IllegalArgumentException> {
      FrameRuleEmitter(config(FrameRulesConfig(emptyList(), replayEmpty = listOf(FrameRuleOrigin(label.spec, "missing", "x")))), listOf(p)).checkExceptions()
    }
    val off = FrameRuleException(label.spec, null, null, true, "a window")
    assertFailsWith<IllegalArgumentException> { FrameRuleEmitter(config(FrameRulesConfig(listOf(off), replayEmpty = listOf(entry))), listOf(p)).checkExceptions() }
  }

  /** MS4-36 slice 2b: an `AnnotatedString` is text: `Shell` replaces every string of its wire, so the member replays with no annotation. */
  @Test fun anAnnotatedStringIsTextAndItsMemberReplays() {
    val annotated = Classified(ParamInfo("text", TypeRef(TypeMap.ANNOTATED_STRING), false), ParamKind.VALUE, DefaultCase.NONE)
    val p = Plan.Generated(label, LockEntry(1, "GenLabel1", mapOf("text" to 1), 1), listOf(annotated))
    val emitter = FrameRuleEmitter(config(rules()), listOf(p))
    assertEquals("", emitter.valueAnnotation(p, annotated), "text: none, so Shell replaces it")
    assertEquals("@Replayable\n", emitter.memberAnnotations(p))
  }

  /** MS4-36 slice 2: a NULLABLE handle (a top bar's `scrollBehavior`) blocks the frame only while present: a bar without one replays. */
  @Test fun aNullableHostStateHandleBlocksTheFrameOnlyWhenPresent() {
    val handle = "androidx.compose.material3.SomeBehavior"
    TypeMap.remoteState += handle
    try {
      val behavior = Classified(ParamInfo("scrollBehavior", TypeRef(handle, nullable = true), true), ParamKind.VALUE, DefaultCase.NONE)
      val p = Plan.Generated(label, LockEntry(1, "GenLabel1", mapOf("scrollBehavior" to 1), 1), listOf(behavior))
      val emitter = FrameRuleEmitter(config(rules()), listOf(p))
      assertEquals("@BlocksFrameWhenPresent ", emitter.valueAnnotation(p, behavior))
      assertEquals("@Replayable\n", emitter.memberAnnotations(p), "the member replays when the handle is absent")
      assertTrue("import dev.keliver.schema.BlocksFrameWhenPresent\n" in emitter.imports())
    } finally {
      TypeMap.remoteState -= handle
    }
  }

  @Test fun theProductGroupsLeaveOffReplayableOnlyWhatThisReviewNames() {
    // MS4-36 slice 1. A member is off @Replayable for one of two reasons, and a new one must be a reviewed choice:
    // the config takes it off (`notReplayable`: a window, live text input), or one of its parameters has no
    // category yet (a host-state handle: slice 2's hook; structured text: slice 2's text paths).
    val schemas = mapOf(
      "core" to "../keliver-compose-core-schema/src/main/kotlin/dev/keliver/compose/core/Generated.kt",
      "coil" to "../keliver-compose-coil-schema/src/main/kotlin/dev/keliver/compose/coil/Generated.kt",
      "material3-pickers" to "../keliver-compose-material3-pickers-schema/src/main/kotlin/dev/keliver/compose/material3pickers/Generated.kt",
      "material3-overlays" to "../keliver-compose-material3-overlays-schema/src/main/kotlin/dev/keliver/compose/material3overlays/Generated.kt",
    )
    val unclassified = mapOf(
      // Slice 2b: the non-null handles are recorded at their origin (`origins`) and the AnnotatedString texts are text, so no
      // generated member of core is left unclassified; the picker `TimeInput` is taken off by the config (two live text fields).
      "core" to setOf(
        // The hand-written extras left unannotated (recorded blocks, host-object handles, a skeleton): slice 2.
        // (MS4-36 (8): the three draw scopes and `ExtraSemantics` are replayable, with text paths into their JSON blocks.)
        "ExtraShimmer", "ExtraInlineContent",
        "ExtraFocusRequester", "ExtraOnFocusChanged", "ExtraOnFocusEvent", "ExtraFocusProperties", "ExtraFocusRestorer",
        "ExtraFocusManager", "ExtraProgressSemantics", "ExtraDraggable", "ExtraNestedScroll",
        // Added to main after slice 1 was drafted (MS4-47 and the animated-content work): unannotated, so fail closed.
        "ExtraTransformable", "ExtraAnimatedContent", "ExtraCrossfade",
        // §58: a message on show is data, so no recorded frame has one (`ExtraSnackbarHost` is recorded with nothing showing).
        "ExtraSnackbar",
        // #455's anchoredDraggable and scrollable: hand-written, kept off like ExtraDraggable.
        "ExtraAnchoredDraggable", "ExtraScrollable",
        // MS4-48: shared elements are presentation, never replayable (design §42.1).
        "ExtraSharedTransitionLayout", "ExtraSharedElement",
        // NF5 B4c: the reveal's two markers (a row's `revealsPrepared`, an entry's kind) draw nothing and matter only to a LIVE click
        // the host turns into `reveal(t)` + click; a cached frame has no guest to answer, so they are never replayed.
        "ExtraRevealsPrepared", "ExtraEntryKind",
        // NF5 B4d: the shell's own back button's marker likewise (it matters only while a live reveal's shell is inert).
        "ExtraRevealBack",
        // The platform locals' commands (keyboard, links, clipboard, haptics) are live requests to the host: never replayed from a cached frame.
        "ExtraPlatformCommands",
      ),
      "coil" to emptySet(),
      "material3-pickers" to emptySet(),
      "material3-overlays" to emptySet(),
    )
    for ((group, path) in schemas) {
      // The generated schema and, for core, its hand-written extras (review L1 of #448); a scoped modifier
      // (`@Modifier(n, Scope::class)`) is a member too.
      val extras = File(path).resolveSibling("Extras.kt").takeIf { it.exists() }?.readText().orEmpty()
      val schema = File(path).readText() + "\n" + extras
      val off = Regex("""^(@Replayable\n(@AtOrigin\n)?(@HostReport\n)?)?(?://[^\n]*\n)*(?:@DrawingLayers\(\d+\)[^\n]*\n)?@(Widget|Modifier)\(\d+(?:, \w+::class)?\)\npublic data class (\w+)""", RegexOption.MULTILINE)
        .findAll(schema).filter { it.groupValues[1].isEmpty() }.map { it.groupValues[5] }.toSet()
      val takenOff = loadConfig(File("$group.json")).frameRules!!.exceptions.count { it.notReplayable }
      assertEquals(takenOff + unclassified.getValue(group).size, off.size, "$group: $off")
      assertTrue(off.containsAll(unclassified.getValue(group)), "$group: $off")
    }
  }

  /** The frozen fixture's schema as the emitter writes it now (MS4-40 S4: the checked-in prototype schema is no longer read). */
  private fun richSchema(): String {
    val classpath = System.getProperty("keliver.composeApi") ?: error("the test task passes keliver.composeApi")
    val sources = System.getProperty("keliver.composeSources") ?: error("the test task passes keliver.composeSources")
    val lock = lockJson.decodeFromString(Lock.serializer(), fixture("rich.lock.json").readText())
    return generate(loadConfig(fixture("rich.json")), lock, classpath.split(File.pathSeparator).map(::File), sources.split(File.pathSeparator).map(::File))
      .schema.values.single()
  }

  @Test fun everyGeneratedMemberOfTheFixtureIsReplayableExceptWhatTheConfigTakesOff() {
    // The fixture's schema: every generated member is replayable, so a screen built from them can be
    // recorded, except the declarations the config takes off (a dialog, a sheet, ...): a correct
    // exclusion must not fail this test.
    val schema = richSchema()
    val members = Regex("""^@(Widget|Modifier)\(""", RegexOption.MULTILINE).findAll(schema).count()
    val replayable = Regex("""^@Replayable\n(@AtOrigin\n)?@(Widget|Modifier)\(""", RegexOption.MULTILINE).findAll(schema).count()
    val takenOff = loadConfig(fixture("rich.json")).frameRules!!.exceptions.filter { it.notReplayable }.map { it.spec }.toSet()
    val generatedOff = members - replayable
    // Each spec the config takes off is one generated member (or none, before it is in the lock).
    assertTrue(generatedOff <= takenOff.size, "$generatedOff members are not @Replayable but the config takes off only ${takenOff.size}")
    assertTrue(generatedOff >= takenOff.size, "the config takes off ${takenOff.size} declarations but only $generatedOff members are not @Replayable")
    assertEquals(4, Regex("""^@AtOrigin$""", RegexOption.MULTILINE).findAll(schema).count(), "the lazy lists and the scroll modifiers")
  }

  @Test fun theRenderersOwnReportsAreReportsAndAUsersEventIsNot() {
    // NF5 A5, precondition 4: a lazy list's viewport report is not input, so a screen with a list can
    // be recorded; a Compose event parameter (a click) is the user's and stays unannotated.
    val schema = richSchema()
    val reports = Regex("""^ {2}@Property\(\d+\) @Report val (\w+):""", RegexOption.MULTILINE).findAll(schema).map { it.groupValues[1] }.toList()
    assertEquals(listOf("contentViewport", "contentViewport"), reports, "the two lazy lists' viewports")
    assertTrue("import dev.keliver.schema.Report\n" in schema, schema)
    // §56: which items stick is layout, though a text (kept by Shell); the pinned headers are children a frame does not hold.
    assertEquals(2, Regex("""@StyleToken val contentSticky: kotlin\.String = "",""").findAll(schema).count(), schema)
    assertEquals(2, Regex("""@NeverCached val contentPinned: kotlin\.String = "",""").findAll(schema).count(), schema)
    assertTrue(Regex("""@Report val on[A-Z]""").find(schema) == null, "no user event is a report")
    assertEquals("", FrameRuleEmitter(config(null), emptyList()).reportAnnotation(), "no frame rules, no annotation")
  }

  @Test fun everyRenderedImageModelGoesThroughTheReplayCacheOnlyHelper() {
    // NF5 A5, precondition 1: in the group that draws images (the checked-in renderers; staleness guard
    // checkComposeApi), every AsyncImage model is frameReplayImage(...), which reads only the caches in
    // a replayed frame (FrameReplayImageTest runs it through Coil's own NetworkFetcher).
    for (path in listOf(
      "../keliver-compose-coil-composeui/src/commonMain/kotlin/dev/keliver/compose/coil/composeui/Generated.kt",
    )) {
      val renderers = File(path).readText()
      val images = Regex("""coil3\.compose\.AsyncImage\(""").findAll(renderers).count()
      val models = Regex("""val model = frameReplayImage\(""").findAll(renderers).count()
      assertTrue(images > 0, path)
      assertEquals(images, models, "$path: every AsyncImage's model is cache-only in a replayed frame")
      assertTrue(".fetcherFactory(FrameReplayCacheFetcher.Factory)" in renderers, path)
    }
  }
}
