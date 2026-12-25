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
import kotlin.metadata.Visibility
import kotlin.metadata.isNullable
import kotlin.metadata.visibility
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * The call records' generator (MS4-42), against the real Compose API: which types cross (host-owned
 * state does not), what the values lock guards, and the shape of the guest and host code that carries
 * "not passed" apart from an explicit null and reads only what is provably the argument.
 */
class ValuesTest {
  // JUnit 4 builds a new instance per test method, so state shared between the tests lives here.
  private companion object {
    val classpath = (System.getProperty("keliver.composeApi") ?: error("the test task passes keliver.composeApi")).split(File.pathSeparator).map(::File)
    val sources = (System.getProperty("keliver.composeSources") ?: error("the test task passes keliver.composeSources")).split(File.pathSeparator).map(::File)
    val index by lazy { GenericIndex(classpath) }
    val config by lazy { loadValuesConfig(File("values.json")) }

    fun generate(old: ValuesLock = ValuesLock()) = CallRecordEmitter(index, SourceReader(sources), config, old).generate()

    /** One generation from an empty lock, shared by every test (it takes minutes). */
    val first by lazy { generate() }
  }

  @Test fun noRemoteObjectOfAnyGroupGetsAProducer() {
    // G2's classification (`remoteObjects` in each group's config): the host owns these, so no call record builds one.
    val remote = listOf("core.json", "coil.json", "material3-pickers.json", "material3-overlays.json", "rich.json").flatMap { loadConfig(configFile(it)).remoteObjects }
      .map { it.substringBefore('|').substringBefore('#') }.toSet()
    assertTrue(remote.size >= 12, "the groups' remoteObjects were read: $remote")
    for (fq in remote) {
      assertTrue(first.lock.producers.keys.none { it.startsWith("$fq#") || it.startsWith("$fq.Companion#") }, "$fq has a producer in the lock")
      assertFalse(first.editor.contains("\"$fq\""), "$fq is mirrored")
    }
  }

  @Test fun excludedHostObjectsAreNotValues() {
    val keys = first.lock.producers.keys
    // Identity keys, a stateful editor and host drawing objects: a replay would build a fresh one each time.
    val excluded = listOf(
      "androidx.compose.ui.text.input.EditProcessor",
      "androidx.compose.ui.layout.HorizontalRuler",
      "androidx.compose.ui.layout.VerticalRuler",
      "androidx.compose.ui.layout.RectRulers",
      "androidx.compose.ui.graphics.Canvas",
      "androidx.compose.ui.graphics.ImageBitmap",
      "androidx.compose.ui.graphics.PathMeasure",
      "androidx.compose.ui.graphics.PathHitTester",
    )
    for (fq in excluded) assertTrue(keys.none { it.startsWith("$fq#") || it.startsWith("$fq(") }, "$fq has a producer")
    assertTrue(keys.any { it.startsWith("androidx.compose.ui.layout.WindowInsetsRulers.Companion#") }, "the WindowInsetsRulers constants stay")
  }

  private fun guestClass(out: ValuesOutput, path: String, name: String): String {
    val text = out.guest.getValue(path)
    val start = text.indexOf("public class $name ")
    assertTrue(start >= 0, "$name is a mirror in $path")
    return text.substring(start, text.indexOf("\n}\n", start))
  }

  // ---------------------------------------------------------------- the marker

  /** Whether the declaration that starts with [declaration] has Keliver's marker on the line before it. */
  private fun marked(text: String, declaration: String): Boolean {
    val at = text.indexOf("\n$declaration")
    assertTrue(at >= 0, "no `$declaration`")
    return text.substring(0, at).endsWith("\n$GENERATED_API")
  }

  /** A screen writes `dev.keliver.compose`'s types, so a copy no screen reaches has the marker, and what makes it at the top level too. */
  @Test fun aCopyNoScreenReachesHasTheMarker() {
    val text = first.guest.getValue("dev/keliver/calls/compose/ui/text/GeneratedCalls.kt")
    assertTrue(marked(text, "public class TextStyle "), "TextStyle")
    val animation = first.guest.getValue("dev/keliver/calls/compose/animation/GeneratedCalls.kt")
    assertTrue(marked(animation, "public interface EnterTransition "), "EnterTransition")
    assertTrue(marked(animation, "public fun fadeIn("), "fadeIn makes an EnterTransition")
  }

  /** The marker's error comes with a type in reach, not only with its name: all a screen reaches is open, or a screen needs an opt-in. */
  @Test fun whatAScreenReachesHasNoMarker() {
    val open = first.report.screenTypes
    assertEquals(emptyList(), (config.widgetAliases + config.screenTypes.keys).filter { it !in open }, "the types a screen names")
    // Reached from them: what a producer takes, a subtype, what a member returns.
    for (fq in listOf("androidx.compose.ui.graphics.TileMode", "androidx.compose.ui.graphics.BlurEffect", "androidx.compose.ui.text.input.TransformedText")) {
      assertTrue(fq in open, fq)
    }
    // A screen has Compose's own of these two, so no screen reaches the recorded ones.
    for (fq in listOf("androidx.compose.ui.geometry.CornerRadius", "androidx.compose.ui.geometry.RoundRect")) assertFalse(fq in open, fq)
    for (fq in open.keys) {
      val name = fq.substringAfterLast('.')
      val text = first.guest.getValue("dev/keliver/calls/" + fq.removePrefix("androidx.").substringBeforeLast('.').replace('.', '/') + "/GeneratedCalls.kt")
      val declaration = Regex("""\npublic (?:class|interface) $name """).find(text)?.value?.removePrefix("\n") ?: error("no $name")
      assertFalse(marked(text, declaration), fq)
      for (line in text.lines().filter { it.startsWith("public fun $name(") }.distinct()) assertFalse(marked(text, line), "$fq: $line")
    }
    val line = first.guest.getValue("dev/keliver/calls/compose/ui/layout/GeneratedCalls.kt")
    assertFalse(marked(line, "public val FirstBaseline:"), "FirstBaseline makes a line a screen names")
  }

  /** The agent page offers what has an `import`: the widget API's name where it has one. */
  @Test fun theEditorDataGivesTheImportOfWhatAScreenNames() {
    assertTrue("\"import\": \"dev.keliver.compose.ui.text.input.ImeAction\"" in first.editor)
    assertTrue("\"import\": \"dev.keliver.compose.ui.graphics.Matrix\"" in first.editor)
    assertFalse("\"import\": \"dev.keliver.calls.compose.ui.text.TextStyle\"" in first.editor)
  }

  // ---------------------------------------------------------------- H2

  @Test fun hostOwnedStateClassesGetNoProducer() {
    // Each of these holds state the host owns (a position, an open/closed bit, a queue): a call record
    // would build a fresh one on every replay, lose what it held, and make two guest references two objects.
    val stateful = listOf(
      "androidx.compose.foundation.ScrollState",
      "androidx.compose.material3.DrawerState",
      "androidx.compose.material3.SliderState",
      "androidx.compose.material3.RangeSliderState",
      "androidx.compose.material3.SnackbarHostState",
      "androidx.compose.material3.TopAppBarState",
      "androidx.compose.material3.TooltipState",
      "androidx.compose.foundation.MutatorMutex",
      "androidx.compose.ui.layout.SubcomposeLayoutState",
      "androidx.compose.material3.AppBarMenuState",
      "androidx.compose.material3.SheetState",
      "androidx.compose.material3.SwipeToDismissBoxState",
    )
    for (fq in stateful) {
      assertTrue(first.lock.producers.keys.none { it.startsWith("$fq#") || it.startsWith("$fq.Companion#") }, "$fq has a producer in the lock")
      assertFalse(first.editor.contains("\"$fq\""), "$fq is mirrored")
      assertFalse(first.host.values.single().contains(" $fq"), "$fq in the replay")
    }
    // The structural rule, not a list, caught most of them: a public var, or a suspend member.
    val why = first.report.rejected.getValue("host-owned state (a remote object, G2), not a value").joinToString("\n")
    assertTrue("androidx.compose.foundation.ScrollState (public var property value)" in why, why)
    assertTrue("androidx.compose.material3.DrawerState (public suspend function open)" in why, why)
    // A value with a plain var stays, by name (ContentTransform.targetContentZIndex).
    assertTrue(first.editor.contains("\"androidx.compose.animation.ContentTransform\""))
  }

  @Test fun platformStylesAreNotCommonApi() {
    // Android's PlatformTextStyle takes includeFontPadding, desktop's textDecorationLineStyle (H3).
    for (n in listOf("PlatformParagraphStyle", "PlatformSpanStyle", "PlatformTextStyle")) {
      assertFalse(first.editor.contains("androidx.compose.ui.text.$n\""), n)
    }
    assertFalse(first.host.values.single().contains("TextDecorationLineStyle"))
    assertFalse(first.host.values.single().contains("FontRasterizationSettings"))
  }

  // ---------------------------------------------------------------- M1

  @Test fun theLockOnlyAppendsAndEveryKeyHasAReplayCase() {
    val lock = first.lock
    assertEquals(1, lock.level)
    // Regenerating from its own lock is a fixpoint: nothing appended, nothing dropped.
    val again = generate(lock)
    assertEquals(lock, again.lock)
    assertEquals(emptyList(), checkValuesAppendOnly(lock, again.lock))
    // Every lock key has a replay case (a producer, a member or a hidden overload's alias), so the report's counts cannot shrink without the check failing.
    assertEquals(lock.producers.size, again.report.producers + again.report.members + again.report.aliases)
    val replay = again.host.values.single()
    for (entry in lock.producers.values) assertTrue(replay.contains("      ${entry.tag} -> c"), "no replay case for tag ${entry.tag}")
  }

  @Test fun aKeyComposeNoLongerOffersIsReportedAsRemoved() {
    val gone = "androidx.compose.ui.text.TextStyleThatIsGone#<init>(x:Int)"
    val old = first.lock.copy(nextTag = first.lock.nextTag + 1, producers = first.lock.producers + (gone to ValuesEntry(first.lock.nextTag, 1, mapOf("x" to 1))))
    val problems = checkValuesAppendOnly(old, generate(old).lock)
    assertEquals(listOf("producer $gone was removed (retire it with a reserved tag instead)"), problems)
  }

  @Test fun aParameterThatStoppedTravellingIsReported() {
    val key = first.lock.producers.keys.first { it.startsWith("androidx.compose.ui.text.TextStyle#<init>(color:") }
    val entry = first.lock.producers.getValue(key)
    val old = first.lock.copy(producers = first.lock.producers + (key to entry.copy(wire = entry.wire + ("parameterComposeDropped" to 1))))
    val problems = checkValuesAppendOnly(old, generate(old).lock)
    assertEquals(listOf("producer $key stopped sending a parameter, or changed when it started"), problems)
  }

  @Test fun aNewKeyOrParameterAppendsAtANewLevel() {
    val key = first.lock.producers.keys.first { it.startsWith("androidx.compose.ui.text.TextStyle#<init>(color:") }
    val entry = first.lock.producers.getValue(key)
    // A lock written before one parameter travelled, and before one producer existed.
    val dropped = entry.wire.keys.first()
    val trimmed = first.lock.producers.filterKeys { it != "androidx.compose.ui.text.TextStyle#<init>(color:Color)" } + (key to entry.copy(wire = entry.wire - dropped))
    val old = first.lock.copy(producers = trimmed)
    val out = generate(old).lock
    assertEquals(2, out.level, "something was appended")
    assertEquals(2, out.producers.getValue(key).wire.getValue(dropped), "the parameter that started travelling")
    assertEquals(emptyList(), checkValuesAppendOnly(old, out))
  }

  @Test fun theCheckNamesEveryKindOfBreak() {
    val old = ValuesLock(level = 2, nextTag = 3, producers = mapOf("a" to ValuesEntry(1, 1, mapOf("p" to 1)), "b" to ValuesEntry(2, 2, mapOf("q" to 2))))
    assertEquals(emptyList(), checkValuesAppendOnly(old, old))
    assertTrue(checkValuesAppendOnly(old, old.copy(producers = old.producers - "b")).single().contains("removed"))
    assertTrue(checkValuesAppendOnly(old, old.copy(producers = old.producers + ("a" to ValuesEntry(9, 1, mapOf("p" to 1))))).single().contains("changed its tag"))
    assertTrue(checkValuesAppendOnly(old, old.copy(producers = old.producers + ("a" to ValuesEntry(1, 2, mapOf("p" to 1))))).single().contains("changed its level"))
    assertTrue(checkValuesAppendOnly(old, old.copy(producers = old.producers + ("a" to ValuesEntry(1, 1, mapOf("p" to 2))))).single().contains("stopped sending"))
    assertTrue(checkValuesAppendOnly(old, old.copy(producers = old.producers + ("a" to ValuesEntry(1, 1, emptyMap())))).single().contains("stopped sending"))
    assertTrue(checkValuesAppendOnly(old, old.copy(nextTag = 2)).single().contains("next-tag"))
    assertTrue(checkValuesAppendOnly(old, old.copy(level = 1)).single().contains("level went backwards"))
  }

  @Test fun aHiddenOverloadInTheLockKeepsItsTagThroughItsSuccessor() {
    // TextStyle keeps constructors Compose hid for binary compatibility; one a guest once used has a
    // lock entry. It must keep its tag and replay through the visible constructor, not vanish.
    fun typeText(t: kotlin.metadata.KmType): String {
      val n = (t.classifier as kotlin.metadata.KmClassifier.Class).name.substringAfterLast('/')
      val args = if (t.arguments.isEmpty()) "" else t.arguments.joinToString(",", "<", ">") { a -> a.type?.let(::typeText) ?: "*" }
      return n + args + (if (t.isNullable) "?" else "")
    }
    val hiddenKeys = listOf("androidx.compose.ui.text.TextStyle", "androidx.compose.ui.text.SpanStyle", "androidx.compose.ui.text.ParagraphStyle").flatMap { fq ->
      val jvm = index.jvmName(fq)
      index.classes.getValue(fq).constructors.filter { it.visibility == Visibility.PUBLIC && index.isHidden(jvm, it) }.map { h ->
        "$fq#<init>" + h.valueParameters.joinToString(",", "(", ")") { p -> p.name + ":" + typeText(p.varargElementType ?: p.type) + (if (p.varargElementType != null) "..." else "") } to h
      }
    }
    assertTrue(hiddenKeys.isNotEmpty(), "Compose keeps hidden text-style constructors")
    var kept = 0
    var removed = 0
    for ((key, h) in hiddenKeys) {
      assertFalse(key in first.lock.producers, "a hidden overload is not a current producer")
      val old = first.lock.copy(nextTag = first.lock.nextTag + 1, producers = first.lock.producers + (key to ValuesEntry(first.lock.nextTag, 1, h.valueParameters.associate { it.name to 1 })))
      val out = generate(old)
      val problems = checkValuesAppendOnly(old, out.lock)
      if (out.report.aliases == 1) {
        kept++
        assertEquals(emptyList(), problems, "kept, so not removed")
        val entry = out.lock.producers.getValue(key)
        assertEquals(old.producers.getValue(key), entry.copy(defaults = null), "its entry is unchanged")
        assertTrue(entry.defaults.orEmpty().isNotEmpty(), "the defaults its replay uses are recorded")
        assertTrue(out.host.values.single().contains("      ${first.lock.nextTag} -> c"), "its tag replays through a successor")
      } else {
        // No visible overload takes all its parameters with the same types (a parameter that became
        // non-null, say): reported as removed, loudly, never dropped silently.
        removed++
        assertEquals(1, problems.size)
        assertTrue(problems.single().contains("was removed"), problems.single())
      }
    }
    assertTrue(kept > 0, "at least one hidden overload ($removed removed) has a successor to replay through")
  }

  // ---------------------------------------------------------------- M2, M3, the Lows

  @Test fun aPropertyIsReadableOnlyWhenEveryConstructorTakesIt() {
    val ts = guestClass(first, "dev/keliver/calls/compose/ui/text/GeneratedCalls.kt", "TextStyle")
    // TextStyle's brush constructor takes no `color`, and the colour one no `brush` or `alpha`: Compose
    // computes those from the other arguments, so a guest read hits the stub rather than a wrong value.
    for (p in listOf("brush", "alpha", "color")) assertTrue(ts.contains("public val $p: Nothing"), "TextStyle.$p is a stub")
    // fontSize is a parameter of both, with the same type.
    assertFalse(ts.contains("public val fontSize: Nothing"), "TextStyle.fontSize is readable")
    assertTrue(ts.contains("public val fontSize: dev.keliver.compose.ui.unit.TextUnit get() ="))
  }

  @Test fun anExplicitNullIsToldFromNotPassed() {
    val calls = first.guest.getValue("dev/keliver/calls/compose/ui/text/GeneratedCalls.kt")
    // `copy(fontWeight = null)` is a different call from `copy()`: the default is a sentinel, compared by identity.
    assertTrue(calls.contains("fontWeight: dev.keliver.calls.compose.ui.text.font.FontWeight? = dev.keliver.calls.compose.ui.text.font.NotPassedFontWeight"))
    assertTrue(calls.contains("if (fontWeight !== dev.keliver.calls.compose.ui.text.font.NotPassedFontWeight) put(\"fontWeight\""))
    assertTrue(first.guest.getValue("dev/keliver/calls/compose/ui/text/font/GeneratedCalls.kt").contains("internal val NotPassedFontWeight: FontWeight = FontWeight("))
    // The host keeps the receiver's value only when the key is absent.
    val replay = first.host.values.single()
    assertTrue(replay.contains("fontWeight = a[\"fontWeight\"].let { if (it == null) (on as androidx.compose.ui.text.TextStyle).fontWeight else"), "copy keeps the receiver's value when absent")
    // And the property read tells a passed null from an absent key.
    assertTrue(ts("fontWeight").contains("containsKey(\"fontWeight\")"))
  }

  private fun ts(prop: String): String = guestClass(first, "dev/keliver/calls/compose/ui/text/GeneratedCalls.kt", "TextStyle").lineSequence().first { it.contains("public val $prop:") }

  @Test fun nonFinitePrimitiveFloatsTravelAsStrings() {
    val replay = first.host.values.single()
    assertTrue(replay.contains("decodeFloat("), "the replay decodes Floats through decodeFloat")
    assertFalse(replay.contains("jsonPrimitive.float"), "no bare JSON number parse of a Float")
    val guest = first.guest.values.joinToString("\n")
    assertTrue(guest.contains("dev.keliver.calls.runtime.floatWire("))
    assertFalse(guest.contains("JsonPrimitive(alpha)"))
  }

  // ---------------------------------------------------------------- MS4-13: C1-lite geometry, retired entries

  @Test fun offsetSizeAndRectAreComposesOwnTypesInTheGuest() {
    for (fq in GEOMETRY) {
      // No mirror, no producer: the guest calls Compose's own constructor, factory or constant.
      assertTrue(first.lock.producers.keys.none { it.startsWith("$fq#") || it.startsWith("$fq.Companion#") || it.startsWith("$fq(") }, "$fq has a producer")
      assertFalse(first.editor.contains("\"$fq\": {"), "$fq is a call-record type in the editor")
    }
    assertFalse(first.guest.getValue("dev/keliver/calls/compose/ui/geometry/GeneratedCalls.kt").contains("public class Rect "), "Rect is not mirrored")
    // A parameter of one of them takes Compose's type, crosses through the hand codec and is decoded by the host's.
    val guest = first.guest.values.joinToString("\n")
    assertTrue(guest.contains("start: androidx.compose.ui.geometry.Offset"), "Brush.linearGradient's start is Compose's Offset")
    assertTrue(guest.contains("dev.keliver.calls.compose.ui.geometry.offsetWire("))
    assertTrue(guest.contains("dev.keliver.calls.compose.ui.geometry.rectWire("), "a Rect parameter (RoundRect(rect, …)) crosses as floats")
    assertFalse(guest.contains("dev.keliver.calls.compose.ui.geometry.Offset"), "no mirror of Offset is named")
    val replay = first.host.values.single()
    assertTrue(replay.contains("decodeOffset("))
    assertTrue(replay.contains("decodeRect("))
  }
}
