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
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.io.path.createTempDirectory
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

/**
 * MS4-43 (G2): the remote-object emitter on the real Compose metadata and sources. The product's
 * own generation (`core.json`'s `remoteObjects`) is checked by `checkComposeApi`; this tests the
 * rules, and writes `build/remote-objects.md`, the table the PR body quotes.
 */
class RemoteObjectEmitTest {
  private val classpath by lazy {
    (System.getProperty("keliver.composeApi") ?: error("the test task passes keliver.composeApi")).split(File.pathSeparator).map(::File)
  }
  private val sources by lazy {
    (System.getProperty("keliver.composeSources") ?: error("the test task passes keliver.composeSources")).split(File.pathSeparator).map(::File)
  }
  private val index by lazy { GenericIndex(classpath) }
  private val src by lazy { SourceReader(sources) }

  private fun config(group: String = "t", handWrittenFactories: List<String> = emptyList(), dropped: Map<String, String> = emptyMap()) = Config(
    group, "dev.keliver.compose.t", "T", emptyList(), emptyList(), emptyList(), emptyMap(), emptyList(), emptyList(),
    handWrittenFactories = handWrittenFactories,
    droppedArguments = dropped,
  )

  private val pagerDropped = mapOf("androidx.compose.foundation.pager.PagerState.animateScrollToPage#animationSpec" to "a test's reason")

  /** The arguments these specs leave out (Design §45.8: the generation refuses one that is not named). */
  private fun droppedOf(specs: List<String>): Map<String, String> = listOf(
    "SliderState" to listOf("rememberSliderState#onValueChangeFinished", "rememberSliderState#valueRange"),
    "TimePickerState" to listOf("rememberTimePickerState#is24Hour"),
    "DrawerState" to listOf("rememberDrawerState#confirmStateChange"),
    "SheetState" to listOf("rememberModalBottomSheetState#confirmValueChange"),
    "SnackbarHostState" to listOf("SnackbarHostState.showSnackbar#duration"),
  ).filter { (state, _) -> specs.any { it.substringBefore('|').substringBefore('#') == "androidx.compose.material3.$state" } }
    .flatMap { it.second }.associate { "androidx.compose.material3.$it" to "a test's reason" } + (if (pager in specs) pagerDropped else emptyMap())

  private fun emit(specs: List<String>, lock: Lock = Lock("t")): Pair<RemoteObjectEmitter.Result, Lock> {
    val builder = LockBuilder(lock)
    val result = RemoteObjectEmitter(index, src, config(dropped = droppedOf(specs)), builder).generate(specs)
    return result to builder.build()
  }

  private val pager = "androidx.compose.foundation.pager.PagerState|initialPage=currentPage,initialPageOffsetFraction=currentPageOffsetFraction"

  @Test fun pagerStateProxyAndDispatcher() {
    val (result, lock) = emit(listOf(pager))
    val guest = result.guest.getValue("dev/keliver/compose/foundation/pager/GeneratedRemote.kt")
    val host = result.host.getValue("dev/keliver/compose/t/composeui/GeneratedRemote.kt")
    val entry = lock.remotes.getValue("androidx.compose.foundation.pager.PagerState")
    val currentPage = entry.params.getValue("currentPage")
    // A field is observed from its first read, by tag.
    assertTrue("public val currentPage: kotlin.Int get() = remote.read($currentPage)?.jsonPrimitive?.intOrNull ?: 0" in guest)
    // Awaited and unawaited commands; a source default that is a literal is copied, one that is not is left to Compose.
    assertTrue("public suspend fun animateScrollToPage(page: kotlin.Int, pageOffsetFraction: kotlin.Float = 0f)" in guest)
    assertTrue("public fun requestScrollToPage(page: kotlin.Int, pageOffsetFraction: kotlin.Float = 0.0f)" in guest)
    assertTrue("Left to Compose's defaults: animationSpec" in guest)
    // What cannot cross is a compile-time error that says why.
    assertTrue("`PagerState.dispatchRawDelta` returns a value synchronously" in guest)
    // `scrollPriority` is an enum now (MS4-39: it crosses by name, and has a non-literal default, so it is left to Compose's); the lambda is what fails.
    assertTrue("`PagerState.scroll` takes a lambda argument (`block`)" in guest)
    assertTrue("`PagerState.layoutInfo` (PagerLayoutInfo) is a type that does not cross" in guest)
    // The factory, its saver (process death), and the host's real factory call.
    assertTrue("rememberSaveable(visit, saver = RemoteRestore.Saver)" in guest)
    // The factory seeds the fields from the restored (or initial) value, clears what was saved, and observes nothing at creation (M5, L5).
    assertTrue("r.seed($currentPage, restore.saved?.get(\"initialPage\")" in guest)
    assertTrue("restore.saved = null" in guest)
    assertTrue("r.read(" !in guest.substringAfter("public fun rememberPagerState"), "no field is observed from creation")
    assertTrue("put(\"initialPage\", peek($currentPage)" in guest, "a re-created host starts at the position the guest last knew")
    assertTrue("androidx.compose.foundation.pager.rememberPagerState(" in host)
    // Every widget that takes the guest's state gets the one real state (§32.1); a lambda reads the newest `init` any of them brought.
    assertTrue("return hostedRemoteState(wire, PagerStateRemote, report" in host)
    assertTrue("(init()[\"pageCount\"] as? JsonPrimitive)" in host)
    assertTrue("RemoteHost(wire" !in host && "remember(" !in host.substringAfter("fun hostPagerState"), "no creator makes a state past the shared one")
    // The host ignores an unknown field and fails an unknown command (M3).
    // One creator per class (SIZE_OPTIONS step 2): it refuses another class's wire, and the `when` only dispatches to it.
    assertTrue("fun hostPagerState(wire: RemoteObjectWire, report: (RemoteReport) -> Unit): androidx.compose.foundation.pager.PagerState? {\n    if (wire.type != 1) return null" in host)
    assertTrue("1 -> hostPagerState(wire, report)" in host)
    assertTrue("else -> null" in host)
    assertTrue("error(\"unknown" !in host)
    // A factory argument is read without throwing: a missing or mistyped one is the factory's default.
    assertTrue("(wire.init[\"initialPage\"] as? JsonPrimitive)?.intOrNull ?: 0" in host)
    assertTrue("\"state.animateScrollToPage(page = args.getValue(\"page\").jsonPrimitive.int" !in host)
    // A Float argument that is not finite (`NaN`, `1e999`) fails the command instead of reaching the pager's layout.
    assertTrue(
      "state.animateScrollToPage(page = args.getValue(\"page\").jsonPrimitive.int, pageOffsetFraction = " +
        "dev.keliver.compose.wire.WireNumbers.finiteFloat(args.getValue(\"pageOffsetFraction\"), \"a command's number\"))" in host,
    )
    assertTrue("jsonPrimitive.float" !in host)
  }

  private fun emitWith(spec: String, optional: List<String> = emptyList(), dropped: Map<String, String> = emptyMap(), lock: Lock = Lock("t")): Pair<RemoteObjectEmitter.Result, Lock> {
    val builder = LockBuilder(lock)
    val cfg = Config(
      "t", "dev.keliver.compose.t", "T", emptyList(), emptyList(), emptyList(), emptyMap(), emptyList(), emptyList(),
      optionalArguments = optional, droppedArguments = dropped,
    )
    return RemoteObjectEmitter(index, src, cfg, builder).generate(listOf(spec)) to builder.build()
  }

  /** Design §45.8: an argument whose default the guest cannot copy is sent only when it is passed, and the host calls without it otherwise. */
  @Test fun anOptionalArgumentIsSentOnlyWhenPassed() {
    val before = emit(listOf(pager)).second
    val (result, lock) = emitWith(pager, optional = listOf("$pagerFq.animateScrollToPage#animationSpec"), lock = before)
    val guest = result.guest.getValue("dev/keliver/compose/foundation/pager/GeneratedRemote.kt")
    val host = result.host.getValue("dev/keliver/compose/t/composeui/GeneratedRemote.kt")
    assertTrue("animationSpec: dev.keliver.compose.animation.core.AnimationSpec<kotlin.Float>? = null)" in guest, guest)
    assertTrue("animationSpec?.let { put(\"animationSpec\", " in guest, guest)
    assertTrue("if (animationSpecSent == null) state.animateScrollToPage(page = " in host && "animationSpec = animationSpecSent)" in host, host)
    // The lock grew by the argument alone: a new tag, one level up, and nothing that was there changed.
    assertEquals(emptyList(), checkAppendOnly(before, lock))
    assertEquals(before.level + 1, lock.level)
    val old = before.remotes.getValue(pagerFq)
    val added = lock.remotes.getValue(pagerFq).params - old.params.keys
    assertTrue(added.keys.single().let { it.startsWith("animateScrollToPage(") && it.endsWith("#animationSpec") }, "$added")
    assertTrue(added.values.single() > old.params.values.max())

    val time = "androidx.compose.material3.TimePickerState|initialHour=hour,initialMinute=minute,is24Hour=is24hour"
    val (picker, pickerLock) = emitWith(time, optional = listOf("androidx.compose.material3.rememberTimePickerState#is24Hour"))
    assertTrue("is24Hour: kotlin.Boolean? = null): TimePickerState" in picker.guest.values.single(), picker.guest.values.single())
    assertTrue("`is24Hour` left out (null) is not sent" in picker.guest.values.single())
    assertTrue("if (is24HourSent == null) {" in picker.host.values.single(), picker.host.values.single())
    assertEquals("kotlin.Boolean", pickerLock.remotes.getValue("androidx.compose.material3.TimePickerState").types["@init.is24Hour"])

    val stale = assertFailsWith<IllegalArgumentException> { emitWith(pager, optional = listOf("$pagerFq.animateScrollToPage#speed"), dropped = pagerDropped) }
    assertTrue("animateScrollToPage#speed" in stale.message.orEmpty(), stale.message)
  }

  /** An argument of Compose's factory that the guest's lacks is never silent: the config names it, and the KDoc says why. */
  @Test fun aFactoryArgumentThatIsDroppedMustBeNamedWithItsReason() {
    val time = "androidx.compose.material3.TimePickerState|initialHour=hour,initialMinute=minute"
    val argument = "androidx.compose.material3.rememberTimePickerState#is24Hour"
    val refused = assertFailsWith<IllegalArgumentException> { emitWith(time) }
    assertTrue(argument in refused.message.orEmpty() && "droppedArguments" in refused.message.orEmpty(), refused.message)
    val (named, _) = emitWith(time, dropped = mapOf(argument to "a test's reason"))
    assertTrue("Without Compose's `is24Hour`: a test's reason" in named.guest.values.single(), named.guest.values.single())
    // An entry that names nothing (Compose dropped the argument, or a typo) is refused too.
    val stale = assertFailsWith<IllegalArgumentException> { emitWith(pager, dropped = pagerDropped + (argument to "r")) }
    assertTrue(argument in stale.message.orEmpty(), stale.message)
  }

  /** So is an argument of a state's command. */
  @Test fun aCommandsArgumentThatIsDroppedMustBeNamedWithItsReason() {
    val tooltip = "androidx.compose.material3.TooltipState"
    val mutex = mapOf("androidx.compose.material3.rememberTooltipState#mutatorMutex" to "r")
    val refused = assertFailsWith<IllegalArgumentException> { emitWith(tooltip, dropped = mutex) }
    assertTrue("[$tooltip.show#mutatePriority]" in refused.message.orEmpty(), refused.message)
    val (named, _) = emitWith(tooltip, dropped = mutex + ("$tooltip.show#mutatePriority" to "a test's reason"))
    assertTrue("Left to Compose's defaults: mutatePriority (a test's reason)." in named.guest.values.single(), named.guest.values.single())
  }

  /** And of a factory written by hand, read from the guest's source: one that has all of Compose's arguments needs no entry. */
  @Test fun aHandWrittenFactorysMissingArgumentMustBeNamedWithItsReason() {
    val fq = "androidx.compose.material3.DateRangePickerState"
    val factory = "androidx.compose.material3.rememberDateRangePickerState"
    val real = File("../keliver-compose-material3-pickers-compose/src/commonMain/kotlin")
    fun emitFrom(root: File, dropped: Map<String, String> = emptyMap()) =
      RemoteObjectEmitter(index, src, config(handWrittenFactories = listOf(fq), dropped = dropped), LockBuilder(Lock("t")), listOf(root)).generate(listOf(fq))
    emitFrom(real)
    val root = createTempDirectory("guest").toFile()
    try {
      fun write(vararg arguments: String) = File(root, "DatePickers.kt").writeText(
        "package dev.keliver.compose.material3\n\n@Composable\npublic fun rememberDateRangePickerState(\n" +
          arguments.joinToString("") { "  $it,\n" } + "): DateRangePickerState = TODO()\n",
      )
      val start = "initialSelectedStartDateMillis: Long? = null"
      val end = "initialSelectedEndDateMillis: Long? = null"
      val month = "initialDisplayedMonthMillis: Long? = initialSelectedStartDateMillis"
      val years = "yearRange: IntRange = DatePickerDefaults.YearRange"
      val mode = "initialDisplayMode: DisplayMode = DisplayMode.Picker"
      write(start, end, month, years, mode)
      val refused = assertFailsWith<IllegalArgumentException> { emitFrom(root) }
      assertTrue("[$factory#selectableDates]" in refused.message.orEmpty(), refused.message)
      emitFrom(root, mapOf("$factory#selectableDates" to "a test's reason"))
      // No reason allows one that stands before a kept argument of its type.
      write(start, month, years, mode, "selectableDates: SelectableDates = DatePickerDefaults.AllDates")
      val moved = assertFailsWith<IllegalArgumentException> { emitFrom(root, mapOf("$factory#initialSelectedEndDateMillis" to "r")) }
      assertTrue("`initialSelectedEndDateMillis` is dropped and `initialDisplayedMonthMillis`" in moved.message.orEmpty(), moved.message)
    } finally {
      root.deleteRecursively()
    }
  }

  /** Dropped before a kept one of its type, a call by position compiles and means something else: no reason in the config allows it. */
  @Test fun aFactoryArgumentDroppedBeforeAKeptOneOfItsTypeIsRefused() {
    // Compose's own function, with a default for its first argument that the guest cannot copy.
    fun sourcesWith(limit: String) = SourceReader(
      listOf(
        File.createTempFile("app-bar", ".jar").also { jar ->
          jar.deleteOnExit()
          ZipOutputStream(jar.outputStream()).use { zip ->
            zip.putNextEntry(ZipEntry("commonMain/androidx/compose/material3/AppBar.kt"))
            zip.write(
              (
                "package androidx.compose.material3\n@Composable fun rememberTopAppBarState(initialHeightOffsetLimit: Float = $limit, " +
                  "initialHeightOffset: Float = 0f, initialContentOffset: Float = 0f): TopAppBarState = TODO()\n"
                ).encodeToByteArray(),
            )
          }
        },
      ),
    )
    fun generate(limit: String, dropped: Map<String, String>) =
      RemoteObjectEmitter(index, sourcesWith(limit), config(dropped = dropped), LockBuilder(Lock("t"))).generate(listOf("androidx.compose.material3.TopAppBarState"))
    val named = mapOf("androidx.compose.material3.rememberTopAppBarState#initialHeightOffsetLimit" to "a test's reason")
    val refused = assertFailsWith<IllegalArgumentException> { generate("measuredLimit()", named) }
    assertTrue("`initialHeightOffsetLimit` is dropped and `initialHeightOffset`" in refused.message.orEmpty(), refused.message)
    // Compose's real default is one the guest copies, so nothing is dropped.
    val guest = generate("-Float.MAX_VALUE", emptyMap()).guest.values.single()
    assertTrue("rememberTopAppBarState(initialHeightOffsetLimit: kotlin.Float = -Float.MAX_VALUE, initialHeightOffset: " in guest, guest)
  }

  @Test fun theLockIsAppendOnlyAndTheWireShapeIsInIt() {
    val (_, first) = emit(listOf(pager))
    val entry = first.remotes.getValue("androidx.compose.foundation.pager.PagerState")
    assertEquals(1, entry.tag)
    assertEquals(1, first.level)
    assertTrue(entry.wire!!.keys.containsAll(entry.params.keys))
    // The same generation again changes nothing.
    val (_, again) = emit(listOf(pager), first)
    assertEquals(first, again)
    assertEquals(emptyList(), checkAppendOnly(first, again))
    // A second class appends the next tag and level, and keeps the first one's.
    val (_, both) = emit(listOf(pager, "androidx.compose.material3.SliderState#rememberSliderState"), first)
    assertEquals(first.remotes.getValue("androidx.compose.foundation.pager.PagerState"), both.remotes.getValue("androidx.compose.foundation.pager.PagerState"))
    assertEquals(2, both.remotes.getValue("androidx.compose.material3.SliderState").tag)
    assertEquals(2, both.level)
    assertEquals(emptyList(), checkAppendOnly(first, both))
    // A class dropped from the config, or a member's tag changed, is refused.
    assertTrue(checkAppendOnly(both, first).isNotEmpty())
    val moved = first.copy(remotes = mapOf(entry.let { "androidx.compose.foundation.pager.PagerState" to it.copy(params = it.params + ("currentPage" to 99)) }))
    assertTrue(checkAppendOnly(first, moved).any { "changed a parameter tag" in it })
  }

  private val pagerFq = "androidx.compose.foundation.pager.PagerState"

  @Test fun aMemberThatStopsCrossingFailsTheCheck() {
    val (_, first) = emit(listOf(pager))
    val entry = first.remotes.getValue(pagerFq)
    val members = entry.wire!!.keys.toList()
    // The same members and types: nothing to report.
    assertEquals(emptyList(), checkAppendOnly(first, LockBuilder(first).also { it.remote(pagerFq, members, entry.types) }.build()))
    // One member no longer crosses (Compose changed its type): the wire shrank, which the check refuses. Its tag stays reserved.
    val builder = LockBuilder(first)
    val shrunk = builder.remote(pagerFq, members - "currentPage", entry.types - "currentPage")
    assertEquals(entry.params.getValue("currentPage"), shrunk.params.getValue("currentPage"))
    assertTrue(checkAppendOnly(first, builder.build()).any { "stopped sending a parameter" in it })
  }

  @Test fun theFieldTypesAndTheFactorysArgumentsAreLocked() {
    val (_, first) = emit(listOf(pager))
    val entry = first.remotes.getValue(pagerFq)
    assertEquals("kotlin.Int", entry.types.getValue("currentPage"))
    assertEquals("kotlin.Float", entry.types.getValue("currentPageOffsetFraction"))
    assertEquals("kotlin.Int", entry.types.getValue("@init.initialPage"))
    assertEquals("()->kotlin.Int", entry.types.getValue("@init.pageCount"), "a lambda the guest samples")
    assertTrue(entry.types.keys.any { it.startsWith("animateScrollToPage(") }, "a command's result type: ${entry.types.keys}")
    val members = entry.wire!!.keys.toList()
    fun changed(types: Map<String, String>): List<String> {
      val b = LockBuilder(first)
      b.remote(pagerFq, members, types)
      return checkAppendOnly(first, b.build())
    }
    // A field's type, a factory argument's type, and a dropped factory argument each change the wire.
    assertTrue(changed(entry.types + ("currentPage" to "kotlin.Long")).any { "changed the type" in it })
    assertTrue(changed(entry.types + ("@init.initialPage" to "kotlin.Long")).any { "changed the type" in it })
    assertTrue(changed(entry.types - "@init.pageCount").any { "dropped one" in it })
    // A new factory argument is an append (a higher level), not a failure.
    val grown = LockBuilder(first).also { it.remote(pagerFq, members, entry.types + ("@init.extra" to "kotlin.Int")) }.build()
    assertEquals(emptyList(), checkAppendOnly(first, grown))
    assertEquals(first.level + 1, grown.level)
  }

  @Test fun aSettablePrimitiveIsAVarOnTheGuestAndASetCommandOnTheHost() {
    val (result, lock) = emit(listOf("androidx.compose.material3.TimePickerState|initialHour=hour,initialMinute=minute"))
    val guest = result.guest.getValue("dev/keliver/compose/material3/GeneratedRemote.kt")
    val host = result.host.getValue("dev/keliver/compose/t/composeui/GeneratedRemote.kt")
    val entry = lock.remotes.getValue("androidx.compose.material3.TimePickerState")
    val hour = entry.params.getValue("hour")
    val setHour = entry.params.getValue("hour=")
    assertTrue("public var hour: kotlin.Int" in guest, "a var, not a val")
    assertTrue("remote.assign($hour, kotlinx.serialization.json.JsonPrimitive(value), $setHour," in guest)
    assertTrue("$setHour -> {\n      state.hour = args.getValue(\"value\").jsonPrimitive.int" in host)
    assertEquals("kotlin.Int", entry.types.getValue("hour="))
    // A property that is only a val stays a val.
    val (pagerResult, _) = emit(listOf(pager))
    assertTrue("public val currentPage: kotlin.Int" in pagerResult.guest.getValue("dev/keliver/compose/foundation/pager/GeneratedRemote.kt"))
  }

  @Test fun aStubMessageNamesTheTypeAndTheStubTakesATrailingLambda() {
    val (result, _) = emit(listOf("androidx.compose.material3.SliderState#rememberSliderState"))
    val guest = result.guest.getValue("dev/keliver/compose/material3/GeneratedRemote.kt")
    assertTrue("(Function0<Unit>?) is a type that does not cross" in guest, "no half-cut generic like `Unit>?`")
    assertTrue("(Function1<Float, Unit>?) is a type that does not cross" in guest)
    assertTrue("(ClosedFloatingPointRange<Float>) is a type that does not cross" in guest)
    assertTrue(Regex("""\(\w+>[?)]""").find(guest) == null, "no message starts a type at a `>`")
    // `state.drag { … }` finds the stub, so the Keliver message shows.
    assertTrue("public fun drag(vararg args: Any?, block: Any? = null): Nothing" in guest)
  }

  @Test fun anEnumCrossesByNameInAFactoryAFieldAndACommand() {
    val (result, lock) = emit(listOf("androidx.compose.material3.DrawerState|initialValue=currentValue"))
    val guest = result.guest.getValue("dev/keliver/compose/material3/GeneratedRemote.kt")
    val host = result.host.getValue("dev/keliver/compose/t/composeui/GeneratedRemote.kt")
    // The guest has the enum itself, with Compose's entries, in the state's package (the stub emitter skips a name this file declares).
    assertTrue("public enum class DrawerValue {\n  Closed,\n  Open,\n}" in guest, guest)
    assertTrue("public fun rememberDrawerState(initialValue: dev.keliver.compose.material3.DrawerValue): DrawerState" in guest)
    assertTrue("JsonPrimitive(initialValue.name)" in guest)
    // A field reads back by name; an entry the guest does not know is the first one, never an error.
    assertTrue("DrawerValue.entries.firstOrNull { it.name == n } } ?: dev.keliver.compose.material3.DrawerValue.entries.first()" in guest)
    // A command argument goes by name; an entry unknown to this host is ignored, and fields report by name.
    assertTrue("public suspend fun snapTo(targetValue: dev.keliver.compose.material3.DrawerValue)" in guest)
    assertTrue(
      "androidx.compose.material3.DrawerValue.entries.firstOrNull { it.name == n } ?: run { reportFailure(\"unknown enum entry '\$n' for androidx.compose.material3.DrawerValue\"); return null }" in host,
      host,
    )
    assertTrue(".valueOf(" !in host, "enum decoding must not throw for a newer guest's entry")
    assertTrue("JsonPrimitive(state.currentValue.name)" in host)
    // The host's factory argument is the Compose enum by name, else its first entry.
    assertTrue("initialValue = (wire.init[\"initialValue\"] as? JsonPrimitive)?.contentOrNull?.let { n -> androidx.compose.material3.DrawerValue.entries.firstOrNull { it.name == n } } ?: androidx.compose.material3.DrawerValue.entries.first()" in host)
    // The lock records the enum's type, so a Compose change of it fails append-only.
    assertEquals("androidx.compose.material3.DrawerValue", lock.remotes.getValue("androidx.compose.material3.DrawerState").types.getValue("@init.initialValue"))
  }

  /** Design §58: `confirmValueChange` is asked by the guest ahead, where the config says so; elsewhere it stays Compose's default. */
  @Test fun aQuestionOfAnEnumIsAskedAhead() {
    val fq = "androidx.compose.material3.SheetState"
    val spec = "$fq#rememberModalBottomSheetState"
    val argument = "androidx.compose.material3.rememberModalBottomSheetState#confirmValueChange"
    fun emitAsked(spec: String, vararg asked: String): Pair<RemoteObjectEmitter.Result, Lock> {
      val builder = LockBuilder(Lock("t"))
      val cfg = Config(
        "t", "dev.keliver.compose.t", "T", emptyList(), emptyList(), emptyList(), emptyMap(), emptyList(), emptyList(),
        askedAheadArguments = asked.toList(),
        droppedArguments = droppedOf(listOf(spec)) - asked.toSet(),
      )
      return RemoteObjectEmitter(index, src, cfg, builder).generate(listOf(spec)) to builder.build()
    }
    val (result, lock) = emitAsked(spec, argument)
    val guest = result.guest.getValue("dev/keliver/compose/material3/GeneratedRemote.kt")
    val host = result.host.getValue("dev/keliver/compose/t/composeui/GeneratedRemote.kt")
    assertTrue("confirmValueChange: (dev.keliver.compose.material3.SheetValue) -> kotlin.Boolean = { true }): SheetState" in guest, guest)
    assertTrue("confirmValueChangeAhead.toWire()?.let { put(\"confirmValueChange\", it) }" in guest)
    assertTrue("r.onAsked = confirmValueChangeAhead::onAsked" in guest)
    assertTrue("`confirmValueChange` is asked AHEAD" in guest && "`onDismissRequest`" in guest, "the author is told: $guest")
    // Of the shared state's own scope, not of the widget that makes it: that one's arguments stand still once it is gone (§32.1).
    assertTrue("confirmValueChange = rememberAskedAhead(\"confirmValueChange\")" in host, host)
    assertEquals("(androidx.compose.material3.SheetValue)->kotlin.Boolean", lock.remotes.getValue(fq).types["@init.confirmValueChange"])

    val (without, plain) = emitAsked(spec)
    assertTrue("confirmValueChange" !in without.guest.getValue("dev/keliver/compose/material3/GeneratedRemote.kt").substringAfter("fun rememberModalBottomSheetState").substringBefore("{\n"))
    assertEquals(null, plain.remotes.getValue(fq).types["@init.confirmValueChange"])
    // An argument that is no such question is a mistake in the config, not a silent no.
    val wrong = assertFailsWith<IllegalArgumentException> { emitAsked(spec, "androidx.compose.material3.rememberModalBottomSheetState#skipPartiallyExpanded") }
    assertTrue("askedAheadArguments" in wrong.message.orEmpty(), wrong.message)
  }

  /**
   * Design §58: a class made by two `remember*` functions (config `moreFactories`). Each has its guest function; the host calls the one
   * whose own argument is on the wire, and the lock types the arguments of both.
   */
  @Test fun aStateMadeByTwoFunctions() {
    val fq = "androidx.compose.material3.SheetState"
    // As in the overlays group: the class was on the wire with its first function's arguments, so the second's defaults are recorded.
    val before = emit(listOf("$fq#rememberModalBottomSheetState")).second
    fun emitBoth(entry: String): Pair<RemoteObjectEmitter.Result, Lock> {
      val builder = LockBuilder(before)
      val cfg = Config(
        "t", "dev.keliver.compose.t", "T", emptyList(), emptyList(), emptyList(), emptyMap(), emptyList(), emptyList(),
        enumDefaultFactories = listOf("androidx.compose.material3.rememberStandardBottomSheetState"),
        moreFactories = listOf(entry),
        droppedArguments = droppedOf(listOf(fq)) + ("androidx.compose.material3.rememberStandardBottomSheetState#confirmValueChange" to "a test's reason"),
      )
      return RemoteObjectEmitter(index, src, cfg, builder).generate(listOf("$fq#rememberModalBottomSheetState")) to builder.build()
    }
    val (result, lock) = emitBoth("$fq#rememberStandardBottomSheetState|initialValue=currentValue|isVisible=currentValue!=Hidden")
    val guest = result.guest.getValue("dev/keliver/compose/material3/GeneratedRemote.kt")
    val host = result.host.getValue("dev/keliver/compose/t/composeui/GeneratedRemote.kt")
    assertTrue("public fun rememberModalBottomSheetState(skipPartiallyExpanded: kotlin.Boolean = false" in guest, guest)
    val standard = guest.substringAfter("public fun rememberStandardBottomSheetState(")
    assertTrue(standard.startsWith("initialValue: dev.keliver.compose.material3.SheetValue = SheetValue.PartiallyExpanded"), standard)
    // The sheet's position comes back after a process death, and what follows from it is right before the host's first report.
    assertTrue("put(\"initialValue\", peek(" in standard, standard)
    assertTrue("!= \"Hidden\"))" in standard, standard)
    assertTrue("if (\"initialValue\" in wire.init) {\n        androidx.compose.material3.rememberStandardBottomSheetState(" in host, host)
    assertTrue("} else {\n        androidx.compose.material3.rememberModalBottomSheetState(" in host, host)
    // One of the two makes the one shared state (§32.1).
    assertTrue("return hostedRemoteState(wire, SheetStateRemote, report) {\n      if (" in host, host)
    // Compose refuses a sheet that starts hidden and may not be hidden.
    assertTrue("contentOrNull != \"Hidden\"" in host.substringAfter("skipHiddenState = "), host)
    // The guest says so from the start, by the app's argument: by the live position the host would make a new state once it moved.
    assertTrue("JsonPrimitive((skipHiddenState && initialValue.name != \"Hidden\"))" in standard, standard)
    val types = lock.remotes.getValue(fq).types
    assertEquals("androidx.compose.material3.SheetValue", types["@init.initialValue"])
    assertEquals("kotlin.Boolean", types["@init.skipPartiallyExpanded"])
    assertEquals("SheetValue.PartiallyExpanded", lock.remotes.getValue(fq).defaults?.get("@init.initialValue"))
    // A second function the host could not tell from the first is a mistake in the config.
    val same = assertFailsWith<IllegalStateException> { emitBoth("$fq#rememberModalBottomSheetState") }
    assertTrue("no argument of its own" in same.message.orEmpty(), same.message)
  }

  /** Design §58: members whose two ends are hand-written (config `handWrittenMembers`): the lock tags and types them, the class calls them. */
  @Test fun handWrittenMembers() {
    val fq = "androidx.compose.material3.SnackbarHostState"
    fun emitWritten(vararg members: HandWrittenMember): Pair<RemoteObjectEmitter.Result, Lock> {
      val builder = LockBuilder(Lock("t"))
      val cfg = Config(
        "t", "dev.keliver.compose.t", "T", emptyList(), emptyList(), emptyList(), emptyMap(), emptyList(), emptyList(),
        handWrittenMembers = members.toList(),
        droppedArguments = droppedOf(listOf(fq)),
      )
      return RemoteObjectEmitter(index, src, cfg, builder).generate(listOf("$fq#<init>")) to builder.build()
    }
    val field = HandWrittenMember(fq, "currentSnackbarData", "app.Data?", "val data = Shown(remote, {tag}, {tag:data.dismiss()})\n\nval more = 1", "toJson(state)", null)
    val answer = HandWrittenMember(fq, "data.dismiss()", "kotlin.Unit", null, null, "onDismiss(state, args)")
    val (result, lock) = emitWritten(field, answer)
    val guest = result.guest.getValue("dev/keliver/compose/material3/GeneratedRemote.kt")
    val host = result.host.getValue("dev/keliver/compose/t/composeui/GeneratedRemote.kt")
    val entry = lock.remotes.getValue(fq)
    val read = entry.params.getValue("currentSnackbarData")
    val invoke = entry.params.getValue("data.dismiss()")
    assertTrue("  val data = Shown(remote, $read, $invoke)\n\n  val more = 1\n" in guest, guest)
    assertTrue("$read -> toJson(state)" in host, host)
    assertTrue("$invoke -> onDismiss(state, args)" in host, host)
    assertEquals("app.Data?", entry.types["currentSnackbarData"])
    // The stub it replaces is gone, and the other stub stays.
    assertTrue("currentSnackbarData: Nothing" !in guest, guest)
    assertTrue("`SnackbarHostState.showSnackbar` takes an argument type (`visuals`" in guest, guest)
    // What the generator does write needs no hand.
    val command = entry.params.keys.first { it.startsWith("showSnackbar(message") && '#' !in it }
    val crosses = assertFailsWith<IllegalArgumentException> { emitWritten(HandWrittenMember(fq, command, "kotlin.Unit", null, null, "x()")) }
    assertTrue("crosses without it" in crosses.message.orEmpty(), crosses.message)
    // With no host text it is the guest's half only: the command keeps its tag, its types and the host's generated call.
    val (half, sameLock) = emitWritten(field, answer, HandWrittenMember(fq, command, "x", "fun mine() = {tag:data.dismiss()}", null, null))
    val halfGuest = half.guest.getValue("dev/keliver/compose/material3/GeneratedRemote.kt")
    assertTrue("  fun mine() = $invoke\n" in halfGuest && "fun showSnackbar(message" !in halfGuest, halfGuest)
    assertTrue("public enum class SnackbarResult {" in halfGuest, halfGuest)
    assertEquals(host, half.host.getValue("dev/keliver/compose/t/composeui/GeneratedRemote.kt"))
    assertEquals(entry, sameLock.remotes.getValue(fq))
    val nothing = assertFailsWith<IllegalArgumentException> { emitWritten(HandWrittenMember(fq, "data.more()", "x", "y", null, null)) }
    assertTrue("no command that crosses" in nothing.message.orEmpty(), nothing.message)
  }

  @Test fun aStateHolderSaysWhatCrossesForIt() {
    val holder = StateHolder.parse("a.ScaffoldState|rememberScaffoldState|sheet:a.SheetState|bar:a.BarState")
    assertEquals("sheet", holder.crossing.name)
    assertEquals(listOf("a.SheetState", "a.BarState"), holder.parts.map { it.type })
    assertFailsWith<IllegalArgumentException> { StateHolder.parse("a.ScaffoldState|rememberScaffoldState") }
  }

  @Test fun aCommandThatReturnsAnEnumCrossesItsResult() {
    val (result, _) = emit(listOf("androidx.compose.material3.SnackbarHostState#<init>"))
    val guest = result.guest.getValue("dev/keliver/compose/material3/GeneratedRemote.kt")
    val host = result.host.getValue("dev/keliver/compose/t/composeui/GeneratedRemote.kt")
    assertTrue("public suspend fun showSnackbar(message: kotlin.String, actionLabel: kotlin.String? = null, withDismissAction: kotlin.Boolean = false): dev.keliver.compose.material3.SnackbarResult" in guest, guest)
    assertTrue("public enum class SnackbarResult {" in guest)
    assertTrue("JsonPrimitive(state.showSnackbar(message = " in host && ").name)" in host, host)
    // Compose's duration (an enum with a non-literal default) is left to Compose's own.
    assertTrue("Left to Compose's defaults: duration" in guest)
  }

  @Test fun aConstructorMadeStateHasThePublicConstructorNoFactoryAndTakesNoRestore() {
    val (result, _) = emit(listOf("androidx.compose.material3.SnackbarHostState#<init>"))
    val guest = result.guest.getValue("dev/keliver/compose/material3/GeneratedRemote.kt")
    val host = result.host.getValue("dev/keliver/compose/t/composeui/GeneratedRemote.kt")
    // Compose's own line, `remember { SnackbarHostState() }`, works in the guest; a function Compose does not have is not written.
    val snackbar = guest.substringAfter("class SnackbarHostState(").substringBefore("\n}\n")
    assertTrue("public constructor() : this(RemoteObject(RemoteObject.nextId(), " in snackbar && "waitsForWidget = true" in snackbar, snackbar)
    assertTrue("cannot be constructed" !in snackbar && "fun rememberSnackbarHostState" !in guest, snackbar)
    assertTrue("androidx.compose.runtime.remember { androidx.compose.material3.SnackbarHostState() }" in host)
    val e = kotlin.runCatching { emit(listOf("androidx.compose.material3.SnackbarHostState#<init>|x=y")) }.exceptionOrNull()
    assertTrue("a constructor-made state has no factory arguments to restore" in e?.message.orEmpty(), "$e")
  }

  /**
   * A class in `handWrittenFactories` gets its proxy and the lock's tags for the hand-written guest factory, no factory of its own, and
   * a creator that calls the hand-written `rememberHost<Name>` (design §55; the restored selection itself is WindowsAndDatesTest's).
   */
  @Test fun aHandWrittenFactoryGetsTheTagsAndNoGeneratedFactory() {
    val fq = "androidx.compose.material3.DateRangePickerState"
    val pickers = loadConfig(File("material3-pickers.json"))
    assertTrue(fq in pickers.handWrittenFactories && fq in pickers.remoteObjects)
    val builder = LockBuilder(Lock("t"))
    val result = RemoteObjectEmitter(index, src, config(handWrittenFactories = listOf(fq)), builder).generate(listOf(fq))
    val guest = result.guest.getValue("dev/keliver/compose/material3/GeneratedRemote.kt")
    val host = result.host.getValue("dev/keliver/compose/t/composeui/GeneratedRemote.kt")
    val entry = builder.build().remotes.getValue(fq)
    assertTrue("public class DateRangePickerState(" in guest, guest)
    assertTrue("fun rememberDateRangePickerState(" !in guest, guest)
    val tags = guest.substringAfter("internal object DateRangePickerStateTags {").substringBefore("\n}")
    for (field in listOf("selectedStartDateMillis", "selectedEndDateMillis", "displayedMonthMillis", "displayMode", "yearRange")) {
      assertTrue("const val $field: Int = ${entry.params.getValue(field)}\n" in tags + "\n", tags)
    }
    assertTrue("{ init ->\n      rememberHostDateRangePickerState(wire, init)\n" in host, host)
    assertTrue("androidx.compose.material3.rememberDateRangePickerState(" !in host, host)
  }

  @Test fun aStateClassWithNoCrossingFactoryIsRefusedWithAClearMessage() {
    val e = kotlin.runCatching { emit(listOf("androidx.compose.foundation.pager.PagerState#rememberNoSuchThing")) }.exceptionOrNull()
    assertTrue(e?.message?.contains("Name the factory") == true, "$e")
  }

  private val swipeFq = "androidx.compose.material3.SwipeToDismissBoxState"

  private fun emitPerFrame(vararg fields: String): Triple<RemoteObjectEmitter.Result, Lock, LockBuilder> {
    val builder = LockBuilder(Lock("t"))
    val cfg = Config(
      "t", "dev.keliver.compose.t", "T", emptyList(), emptyList(), emptyList(), emptyMap(), emptyList(), emptyList(),
      perFrameFields = fields.toList(),
      droppedArguments = listOf("initialValue", "confirmValueChange", "positionalThreshold")
        .associate { "androidx.compose.material3.rememberSwipeToDismissBoxState#$it" to "a test's reason" },
    )
    val result = RemoteObjectEmitter(index, src, cfg, builder).generate(listOf(swipeFq))
    return Triple(result, builder.build(), builder)
  }

  /**
   * MS4-51b slice 2a (design §37.1): `perFrameFields` marks a Float field, or a no-argument Float function, as a per-frame
   * input. The function crosses (it was a compile-time error), the factory registers both with their ranges, the lock's
   * types carry the ranges (so a change is a lock change), and the host's dispatcher reads them typed.
   */
  @Test fun aPerFrameFieldIsAnInputWithItsRangesInTheLock() {
    val (result, lock) = emitPerFrame("$swipeFq#progress=0..1;0..1", "$swipeFq#requireOffset()=-16777216..16777216;-1000..1000")
    val guest = result.guest.getValue("dev/keliver/compose/material3/GeneratedRemote.kt")
    val host = result.host.getValue("dev/keliver/compose/t/composeui/GeneratedRemote.kt")
    val entry = lock.remotes.getValue(swipeFq)
    val offset = entry.params.getValue("requireOffset()")
    val progress = entry.params.getValue("progress")
    assertTrue("public fun requireOffset(): kotlin.Float = remote.read($offset)?.jsonPrimitive?.floatOrNull ?: throw IllegalStateException(" in guest)
    assertTrue("returns a value synchronously" !in guest.substringAfter("class SwipeToDismissBoxState").substringBefore("\n}\n"), "requireOffset is no longer a stub")
    assertTrue("r.perFrame($progress, dev.keliver.compose.remote.PerFrameField(\"SwipeToDismissBoxState.progress\", 0.0f, 1.0f, 0.0f, 1.0f))" in guest)
    assertTrue("r.perFrame($offset, dev.keliver.compose.remote.PerFrameField(\"SwipeToDismissBoxState.requireOffset()\", -1.6777216E7f, 1.6777216E7f, -1000.0f, 1000.0f))" in guest)
    assertEquals("0.0..1.0;0.0..1.0", entry.types["@perFrame.progress"])
    assertEquals("kotlin.Float", entry.types["requireOffset()"])
    assertTrue("override fun readFloat(state: androidx.compose.material3.SwipeToDismissBoxState, member: Int): Float = when (member) {\n    $progress -> state.progress" in host, host)
    // Only a class with per-frame members registers in the root's registry (review of #451, L1).
    assertTrue("override val hasPerFrameMembers: Boolean get() = true" in host, host)
    // Without the config the function stays a compile-time error and nothing is registered.
    val (plain, plainLock) = emitPerFrame()
    val plainGuest = plain.guest.getValue("dev/keliver/compose/material3/GeneratedRemote.kt")
    assertTrue("`SwipeToDismissBoxState.requireOffset` returns a value synchronously" in plainGuest)
    assertTrue(
      "r.perFrame(" !in plainGuest && "readFloat" !in plain.host.getValue("dev/keliver/compose/t/composeui/GeneratedRemote.kt") &&
        "hasPerFrameMembers" !in plain.host.getValue("dev/keliver/compose/t/composeui/GeneratedRemote.kt"),
    )
    assertTrue(plainLock.remotes.getValue(swipeFq).types.keys.none { it.startsWith("@perFrame.") })
  }

  @Test fun aPerFrameFieldThatIsNotAFloatOrOutOfItsDomainIsRefused() {
    fun refusal(vararg fields: String) = kotlin.runCatching { emitPerFrame(*fields) }.exceptionOrNull()?.message.orEmpty()
    assertTrue("has no Float field or no-argument Float function `currentValue`" in refusal("$swipeFq#currentValue=0..1;0..1"))
    assertTrue("the usual range must lie inside the domain" in refusal("$swipeFq#progress=0..1;0..2"))
    assertTrue("not remote objects of this group" in refusal("androidx.compose.foundation.pager.PagerState#currentPageOffsetFraction=-1..1;-1..1"))
    assertTrue("has no `=<lo>..<hi>;<usual>`" in refusal("$swipeFq#progress"))
  }

  @Test fun coverageOfTheNineteenStateClasses() {
    val survey = GenericSurvey(index)
    val builder = LockBuilder(Lock("t"))
    val emitter = RemoteObjectEmitter(index, src, config(), builder)
    val report = StringBuilder("| State | Observed | Awaited | Not awaited | Setters | Error stubs |\n|---|---|---|---|---|---|\n")
    val totals = IntArray(5)
    val stubs = mutableListOf<String>()
    fun counts(members: List<RemoteObjectEmitter.Member>) = intArrayOf(
      members.count { it.kind == RemoteObjectEmitter.Member.Kind.OBSERVED },
      members.count { it.kind == RemoteObjectEmitter.Member.Kind.AWAITED },
      members.count { it.kind == RemoteObjectEmitter.Member.Kind.UNAWAITED },
      members.count { it.kind == RemoteObjectEmitter.Member.Kind.SETTER },
      members.count { it.kind == RemoteObjectEmitter.Member.Kind.STUB },
    )
    for (fq in STATES) {
      val members = emitter.membersOf(fq)
      val c = counts(members)
      c.forEachIndexed { i, n -> totals[i] += n }
      report.append("| ${fq.substringAfterLast('.')} | ${c.joinToString(" | ")} |\n")
      members.filter { it.kind == RemoteObjectEmitter.Member.Kind.STUB }.forEach { stubs += "${fq.substringAfterLast('.')}: ${it.detail}" }
      // The survey (G0) classes a member of a call-recorded type as crossing; this emitter, until G1, as a stub.
      val surveyed = survey.stateMembers(fq)
      assertTrue(surveyed.isNotEmpty(), fq)
    }
    report.append("| **classified, 19 classes** | ${totals.joinToString(" | ")} |\n\n")
    // The classes `core.json` generates today: the ones with a factory whose arguments cross (the rest wait for G1).
    // SIZE_OPTIONS step 3: the same fifteen, in three groups (core keeps ten; the pickers and the overlays hold the rest).
    // MS4-50: each group runs under its OWN config (core's `enumDefaultFactories` matter for WideNavigationRailState).
    val generated = listOf("core.json", "material3-pickers.json", "material3-overlays.json").flatMap { file ->
      val groupConfig = loadConfig(File(file))
      RemoteObjectEmitter(index, src, groupConfig, LockBuilder(Lock("t"))).generate(groupConfig.remoteObjects).classes
    }
    val generatedTotals = IntArray(5)
    for (c in generated) counts(c.members).forEachIndexed { i, n -> generatedTotals[i] += n }
    report.append("| **generated, ${generated.size} classes** | ${generatedTotals.joinToString(" | ")} |\n\nError stubs:\n")
    stubs.forEach { report.append("- $it\n") }
    File("build/remote-objects.md").also { it.parentFile.mkdirs() }.writeText(report.toString())
    println(report)
    // The numbers the PR and docs/MS4_PLAN.md's MS4-43 row quote: observed, awaited, not awaited, setters, error stubs.
    assertEquals(19, STATES.size)
    assertEquals(17, generated.size) // MS4-50 adds WideNavigationRailState and MS4-50b CarouselState (not among the 19 surveyed classes)
    // MS4-39: public enums cross by name (the error stubs fell from 71 to 59 and the observed fields rose from 71 to 79), and
    // DrawerState and SnackbarHostState are classified with their enum members.
    // §55: `displayMode` (observed and settable) and `yearRange` (observed) of the two date states cross: 4 stubs less.
    assertEquals(listOf(83, 22, 8, 15, 55), totals.toList(), "classified over the 19 classes")
    // MS4-50: WideNavigationRailState adds 3 observed fields (isAnimating, targetValue, currentValue) and 4 awaited commands
    // (expand, collapse, toggle, snapTo): 69, 25.
    // MS4-50b's CarouselState: 6 observed, 2 awaited (scrollToItem, animateScrollToItem), 3 error stubs.
    // MS4-51b slice 2a: core's `perFrameFields` makes `SwipeToDismissBoxState.requireOffset()` a per-frame field function
    // (it crosses), so the error stubs fall from 41 to 40.
    // §55: the same four members of the two date states: 79 observed, 15 setters, 36 stubs.
    // §45.9: `layoutInfo` of the two grids and of `PagerState` are observed JSON fields (`jsonFields`): 82 observed, 33 stubs.
    // §58: `SnackbarHostState`'s `currentSnackbarData` and `showSnackbar(visuals)` are written by hand (`handWrittenMembers`): 31 stubs.
    assertEquals(listOf(82, 27, 7, 15, 31), generatedTotals.toList(), "generated over the 17 classes (MS4-39 adds PullToRefreshState, MS4-50 WideNavigationRailState, MS4-50b CarouselState)")
    // The five classes that are not generated: LazyListState and ScrollState stay hand-written (docs/MS4_PLAN.md);
    // TextFieldState is hand-written (editing is a lambda); BottomSheetScaffoldState only holds two others (`stateHolders`, §58) and
    // MutableInteractionSource waits for G1. MS4-39 generates DrawerState (an enum argument, which crosses by name) and SnackbarHostState
    // (`#<init>`, and a `SnackbarResult` result), and adds PullToRefreshState, the 20th class.
    val waiting = STATES.filter { fq -> generated.none { it.fq == fq } }.map { it.substringAfterLast('.') }
    assertEquals(
      listOf("LazyListState", "ScrollState", "TextFieldState", "BottomSheetScaffoldState", "MutableInteractionSource"),
      waiting,
    )
  }

  companion object {
    val STATES = listOf(
      "androidx.compose.foundation.lazy.LazyListState", "androidx.compose.foundation.lazy.grid.LazyGridState",
      "androidx.compose.foundation.lazy.staggeredgrid.LazyStaggeredGridState", "androidx.compose.foundation.ScrollState",
      "androidx.compose.foundation.pager.PagerState", "androidx.compose.foundation.text.input.TextFieldState",
      "androidx.compose.material3.SheetState", "androidx.compose.material3.DrawerState", "androidx.compose.material3.SnackbarHostState",
      "androidx.compose.material3.DatePickerState", "androidx.compose.material3.DateRangePickerState", "androidx.compose.material3.TimePickerState",
      "androidx.compose.material3.TopAppBarState", "androidx.compose.material3.TooltipState", "androidx.compose.material3.SwipeToDismissBoxState",
      "androidx.compose.material3.SliderState", "androidx.compose.material3.RangeSliderState", "androidx.compose.material3.BottomSheetScaffoldState",
      "androidx.compose.foundation.interaction.MutableInteractionSource",
    )
  }
}
