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
import kotlin.metadata.KmValueParameter
import kotlin.metadata.Visibility
import kotlin.metadata.declaresDefaultValue
import kotlin.metadata.isSuspend
import kotlin.metadata.visibility
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/**
 * Spike (docs/COMPOSE_GENERIC_MECHANISMS.md, part a): the three generic mechanisms against the real
 * metadata of the Compose the generator reads. Writes the coverage report the doc quotes to
 * `build/generic-survey.md`.
 */
class GenericSurveyTest {
  private val index by lazy {
    GenericIndex((System.getProperty("keliver.composeApi") ?: error("the test task passes keliver.composeApi")).split(File.pathSeparator).map(::File))
  }
  private val survey by lazy { GenericSurvey(index) }

  @Test fun metadataCarriesWhatTheMechanismsNeed() {
    // 1. TextStyle's public constructors, with every parameter's "has a default" bit.
    val textStyle = index.classes.getValue("androidx.compose.ui.text.TextStyle")
    val jvm = index.jvmName("androidx.compose.ui.text.TextStyle")
    val visible = textStyle.constructors.filter { it.visibility == Visibility.PUBLIC && !index.isHidden(jvm, it) }
    assertTrue(visible.isNotEmpty())
    val allDefaults = visible.filter { c -> c.valueParameters.all { it.declaresDefaultValue } }
    assertTrue(allDefaults.any { c -> c.valueParameters.size > 20 }, "a TextStyle constructor with every field, all defaulted")
    println("TextStyle constructors: " + visible.map { c -> c.valueParameters.joinToString(",") { it.name + (if (it.declaresDefaultValue) "=" else "") } })
    // Hidden binary-compatibility constructors are told apart (synthetic in the bytecode).
    assertTrue(textStyle.constructors.size > visible.size, "TextStyle keeps hidden constructors")

    // 2. PagerState: currentPage, and animateScrollToPage as a suspend member.
    val pager = survey.stateMembers("androidx.compose.foundation.pager.PagerState")
    assertEquals(GenericSurvey.MemberCat.OBSERVE, pager.first { it.name == "currentPage" }.cat)
    assertEquals(GenericSurvey.MemberCat.COMMAND_AWAIT, pager.first { it.name == "animateScrollToPage" }.cat)
    assertTrue(index.classes.getValue("androidx.compose.foundation.pager.PagerState").functions.first { it.name == "animateScrollToPage" }.isSuspend)

    // 3. DrawScope: drawCircle/drawLine/drawPath members, Brush and Path parameters included.
    val draw = index.classes.getValue("androidx.compose.ui.graphics.drawscope.DrawScope")
    val names = draw.functions.map { it.name }.toSet()
    assertTrue(names.containsAll(listOf("drawCircle", "drawLine", "drawPath", "drawRect", "drawArc", "drawImage")))
    assertTrue(draw.functions.any { f -> f.name == "drawPath" && f.valueParameters.any { survey.typeText(it.type) == "Brush" } })
  }

  /** The Compose packages the core group includes whole (`core.json`): what the slot-kind report must cover, every one. */
  private val corePackages: List<String> by lazy {
    Json.parseToJsonElement(File("core.json").readText()).jsonObject.getValue("includePackages").jsonArray.map { it.jsonPrimitive.content }
  }

  /** Where a function-typed parameter was found: a top-level function, a constructor, or a member of a class or scope. */
  private class Item(val source: String, val owner: String, val params: List<KmValueParameter>)

  /** Every public, non-hidden function, constructor and member with parameters, in [packages]. */
  private fun surfaceItems(packages: List<String>): List<Item> = buildList {
    for (pkg in packages) {
      for (pf in index.packageFunctions[pkg].orEmpty()) {
        if (index.isHidden(pf.facade, pf.fn) || pf.fn.name.contains('$') || pf.fn.name.contains('-')) continue
        add(Item("function", "$pkg.${pf.fn.name}", pf.fn.valueParameters))
      }
      val path = pkg.replace('.', '/')
      for ((fq, c) in index.classes) {
        if (c.name.substringBeforeLast('/', "") != path || '.' in c.name.substringAfterLast('/') || c.visibility != Visibility.PUBLIC) continue
        val jvm = index.jvmName(fq)
        for (k in c.constructors.filter { it.visibility == Visibility.PUBLIC && !index.isHidden(jvm, it) }) add(Item("constructor", fq, k.valueParameters))
        for (f in c.functions.filter { it.visibility == Visibility.PUBLIC && !index.isHidden(jvm, it) && !it.name.contains('$') && !it.name.contains('-') }) {
          add(Item("member", "$fq.${f.name}", f.valueParameters))
        }
      }
    }
  }

  /**
   * MS4-09 (M4 of the review of #351): every function-typed parameter of every package `core.json` includes,
   * whatever declares it (a composable, a modifier, a `remember*State` function, a constructor such as
   * `KeyboardActions`, a scope member such as `LazyListScope.items`), by slot kind (K1-K14), written to
   * `build/slot-kinds.md`. Each is exactly one kind. The checked-in `slot-kinds.counts` is the floor per kind:
   * the surface only grows with Compose, so a count below it means the survey stopped seeing something.
   */
  @Test fun slotKindReport() {
    val packages = corePackages
    class Hit(val kind: SlotKind, val source: String, val owner: String, val param: String, val type: TypeRef) {
      val nullable: Boolean get() = type.nullable
    }
    val hits = mutableListOf<Hit>()
    val items = surfaceItems(packages)
    for (item in items) {
      for (p in item.params) {
        val t = p.type.toRef()
        if (t.isFunction) hits += Hit(slotKind(t), item.source, item.owner.removePrefix("androidx.compose."), p.name, t)
      }
    }
    val report = StringBuilder()
    fun line(s: String = "") = report.appendLine(s)
    line("# Function-typed parameters by slot kind")
    line()
    line("${hits.size} function-typed parameters of ${items.size} public, non-hidden functions, constructors and members in ${packages.size} packages (every package of core.json).")
    line()
    line("| Kind | What | Parameters | Of them nullable | What the generator does |")
    line("|---|---|---|---|---|")
    for (k in SlotKind.entries) {
      val h = hits.filter { it.kind == k }
      line("| $k | ${k.summary} | ${h.size} | ${h.count { it.nullable }} | ${k.handling.text} |")
    }
    line("| **total** | | ${hits.size} | ${hits.count { it.nullable }} | |")
    line()
    line("By declaration: " + hits.groupingBy { it.source }.eachCount().toSortedMap().entries.joinToString { "${it.key} ${it.value}" })
    for (k in SlotKind.entries) {
      val h = hits.filter { it.kind == k }
      if (h.isEmpty()) continue
      line()
      line("## $k: ${k.summary} (${h.size})")
      line()
      val byType = h.groupBy { it.type.canonical() }.toSortedMap()
      for ((type, ms) in byType) line("- `$type` ×${ms.size}: " + ms.take(6).joinToString(", ") { "${it.owner.substringAfterLast('.')}.${it.param}" } + if (ms.size > 6) ", …" else "")
    }
    val out = File("build/slot-kinds.md")
    out.parentFile.mkdirs()
    out.writeText(report.toString())
    val counts = SlotKind.entries.joinToString("\n") { k -> "$k ${hits.count { it.kind == k }}" } + "\ntotal ${hits.size}\n"
    File("build/slot-kinds.counts").writeText(counts)
    println(report)

    // Functions, constructors and scope members are all surveyed.
    assertEquals(setOf("function", "constructor", "member"), hits.map { it.source }.toSet())
    assertTrue(hits.size > 500, "the surface has hundreds of function-typed parameters: ${hits.size}")
    // The counts do not shrink (update slot-kinds.counts from build/slot-kinds.counts when Compose grows them).
    val floor = File("slot-kinds.counts").readLines().filter { it.isNotBlank() }.associate { it.substringBefore(' ') to it.substringAfter(' ').toInt() }
    for (k in SlotKind.entries) assertTrue(hits.count { it.kind == k } >= floor.getValue(k.name), "$k: fewer parameters than the floor ${floor[k.name]}; see build/slot-kinds.counts")
    assertTrue(hits.size >= floor.getValue("total"), "total: fewer than the floor ${floor["total"]}")

    // The kinds the plan names appear where it says.
    fun kindsOf(owner: String, param: String, typeHas: String = "") =
      hits.filter { it.owner.endsWith(".$owner") && it.param == param && typeHas in it.type.canonical() }.map { it.kind }.toSet()
    assertEquals(setOf(SlotKind.K1), kindsOf("Button", "onClick"))
    assertEquals(setOf(SlotKind.K3), kindsOf("Row", "content"))
    assertEquals(setOf(SlotKind.K4), kindsOf("ListItem", "leadingContent"))
    assertEquals(setOf(SlotKind.K12), kindsOf("LinearProgressIndicator", "progress"))
    assertEquals(setOf(SlotKind.K12), kindsOf("offset", "offset"))
    assertEquals(setOf(SlotKind.K6), kindsOf("Scaffold", "content"))
    assertEquals(setOf(SlotKind.K7), kindsOf("Slider", "thumb"))
    // The review's misclassifications (M5), on the real signatures.
    assertEquals(setOf(SlotKind.K11), kindsOf("draggable", "onDragStarted"), "a suspend event, not an answer")
    assertEquals(setOf(SlotKind.K1), kindsOf("draggable", "onDragStopped"))
    assertEquals(setOf(SlotKind.K13), kindsOf("pointerMoveFilter", "onEnter"), "a one-shot answer, not a per-frame value")
    assertEquals(setOf(SlotKind.K13), kindsOf("ContextMenuArea", "items"))
    assertEquals(setOf(SlotKind.K13), kindsOf("focusRestorer", "onRestoreFailed"))
    assertEquals(setOf(SlotKind.K9), kindsOf("AppBarRow", "content"), "a non-composable DSL the host collects")
    assertEquals(setOf(SlotKind.K7), kindsOf("HorizontalPager", "pageContent"), "the host chooses the page")
    assertEquals(setOf(SlotKind.K13), kindsOf("BasicTextField", "onTextLayout", typeHas = "Density.(()"), "a synchronous host read")
    // Swipe backgrounds take no state in Compose's own signature (the plan's K7 example was a guess): K3.
    assertEquals(setOf(SlotKind.K3), kindsOf("SwipeToDismissBox", "backgroundContent"))
  }

  /**
   * MS4-51b remainder, C3's K12 sweep (docs/MS4_PLAN.md section 3): every K12 per-frame value parameter on the surface of
   * every package `core.json` includes either BINDS (a `perFrameBindings` entry serves its shape in a group that sets the
   * flag, core does) or FAILS WITH ITS MESSAGE (K12's own, found in the checked-in guest sources the generator emitted:
   * the stub's or overload's `@Deprecated` text naming the parameter and its type), or fails through its DECLARATION (a stub
   * of the declaration whose message names its first K12 parameter, or no declaration in the guest API at all, a compile
   * error). All are read from what the generator EMITTED, per parameter (not from the message function, which answers for
   * any K12 type). A K12 parameter with none of these fails here. Counts go to `build/k12-sweep.md`.
   */
  @Test fun everyK12ParameterBindsOrFailsWithItsMessage() {
    class Hit(val source: String, val owner: String, val param: String, val type: TypeRef)
    val hits = mutableListOf<Hit>()
    // The per-frame call sites of core's checked-in guest module (declared as a test input: guestSources_core).
    val generated = File("../keliver-compose-core-compose/src/commonMain/kotlin").walkTopDown().filter { it.name.startsWith("Generated") && it.extension == "kt" }
      .joinToString("\n") { it.readText() }
    // A call site names its parameter and its label: `offset = …perFrameIntOffset("Modifier.offset { … }", …` or
    // `progress = …perFrameFloat("LinearProgressIndicator(progress = { … })", …`.
    val generatedSites = Regex("""(\w+) = dev\.keliver\.compose\.perframe\.perFrame\w+\("([^"]{0,80})""").findAll(generated).map { it.groupValues[1] to it.groupValues[2] }.toSet()
    assertTrue(generatedSites.isNotEmpty(), "the checked-in guest sources have per-frame call sites")
    for (item in surfaceItems(corePackages)) {
      for (p in item.params) {
        val t = p.type.toRef()
        if (t.isFunction && slotKind(t) == SlotKind.K12) hits += Hit(item.source, item.owner.removePrefix("androidx.compose."), p.name, t)
      }
    }
    assertTrue(hits.isNotEmpty(), "the surface has K12 parameters")
    val bound = mutableListOf<Hit>()
    val message = mutableListOf<Hit>()
    val remoteSampled = mutableListOf<Hit>()
    val declaration = mutableListOf<Hit>()
    val notGenerated = mutableListOf<Hit>()
    val neither = mutableListOf<Hit>()
    TypeMap.perFrameEnabled = true
    try {
      for (h in hits) {
        // What the generator EMITTED for this parameter: a message in the checked-in guest sources (a stub's or an overload's
        // `@Deprecated`) that names this parameter and its type, with K12's own text.
        val emitted = "'${h.param}': `${h.type.canonical()}` is a value Compose re-reads every frame"
        val whole = emitted in generated
        // A shape the binding serves is BOUND only where the generator emitted a call site for THIS parameter of this
        // declaration (the label names the declaration, the assignment the parameter; an overload's other parameters do
        // not match).
        val name = h.owner.substringAfterLast('.')
        val site = h.source == "function" && TypeMap.perFrameOf(h.type) != null &&
          generatedSites.any { (param, label) -> param == h.param && (label.startsWith("$name(") || label.startsWith("Modifier.$name {")) }
        // Another parameter of a declaration the generator emitted as a stub (its message names the declaration's first K12
        // parameter), or a declaration the guest API does not generate at all (the guest cannot call it: unresolved at compile time).
        val stubbed = Regex("""@dev\.keliver\.compose\.KeliverErrorStub\s+public fun (?:[\w.]+\.)?${Regex.escape(name)}\(""").containsMatchIn(generated)
        // Out of the guest API by an ERROR-level deprecation (`MutableTransform`, a class "not in the generated API"), or absent.
        val absent = !Regex("""\b${Regex.escape(name)}\b""").containsMatchIn(generated) ||
          Regex("""`${Regex.escape(name)}` \((?:class|function) in `[\w.]+`\) is not in the generated API""").containsMatchIn(generated)
        // A remote object's factory (`rememberCarouselState(itemCount: () -> Int)`) samples the lambda itself, and its proxy
        // class cannot be constructed by a guest (an ERROR constructor).
        val sampled = Regex("""fun ${Regex.escape(name)}\([^)]*\b${Regex.escape(h.param)}: \(\) -> """).containsMatchIn(generated) ||
          Regex("""class ${Regex.escape(name)}\(public val remote: RemoteObject\)""").containsMatchIn(generated)
        when {
          site -> bound += h
          sampled -> remoteSampled += h
          whole -> message += h
          stubbed -> declaration += h
          absent -> notGenerated += h
          else -> neither += h
        }
      }
    } finally {
      TypeMap.perFrameEnabled = false
    }
    fun names(l: List<Hit>) = l.joinToString { "${it.owner}.${it.param}: ${it.type.canonical()}" }
    val report = buildString {
      appendLine("# K12 sweep (MS4-51b remainder, C3)")
      appendLine()
      appendLine("${hits.size} K12 parameters: ${bound.size} bind, ${remoteSampled.size} are sampled by a remote object's factory, ${message.size} fail with their message, ${declaration.size} fail through their declaration's stub, ${notGenerated.size} are not in the guest API (a compile error), ${neither.size} neither.")
      appendLine()
      appendLine("## Bind (${bound.size})")
      for ((type, ms) in bound.groupBy { it.type.canonical() }.toSortedMap()) appendLine("- `$type` ×${ms.size}: " + ms.joinToString { "${it.owner.substringAfterLast('.')}.${it.param}" })
      appendLine()
      appendLine("## Fail with the message (${message.size})")
      for ((type, ms) in message.groupBy { it.type.canonical() }.toSortedMap()) appendLine("- `$type` ×${ms.size}: " + ms.joinToString { "${it.owner.substringAfterLast('.')}.${it.param}" })
      appendLine()
      appendLine("## Sampled by a remote object's factory (${remoteSampled.size})")
      for (h in remoteSampled) appendLine("- ${h.owner}.${h.param}: `${h.type.canonical()}`")
      appendLine()
      appendLine("## Fail through the declaration's stub (${declaration.size})")
      for (h in declaration) appendLine("- ${h.owner}.${h.param}: `${h.type.canonical()}`")
      appendLine()
      appendLine("## Not in the guest API (${notGenerated.size})")
      for (h in notGenerated) appendLine("- ${h.owner}.${h.param}: `${h.type.canonical()}`")
      if (neither.isNotEmpty()) {
        appendLine()
        appendLine("## Neither (${neither.size})")
        for (h in neither) appendLine("- ${h.source} ${h.owner}.${h.param}: `${h.type.canonical()}`")
      }
    }
    File("build/k12-sweep.md").also { it.parentFile.mkdirs() }.writeText(report)
    println(report)
    assertTrue(neither.isEmpty(), "a K12 parameter that neither binds nor fails with its message: ${names(neither)}")
    assertTrue(bound.isNotEmpty(), "the binding serves at least the progress and offset lambdas")
  }

  @Test fun coverageReport() {
    val report = StringBuilder()
    fun line(s: String = "") = report.appendLine(s)

    // ---- 1. Call records ----
    val packages = listOf(
      "androidx.compose.foundation", "androidx.compose.foundation.layout", "androidx.compose.foundation.lazy",
      "androidx.compose.foundation.lazy.grid", "androidx.compose.foundation.lazy.staggeredgrid", "androidx.compose.foundation.pager",
      "androidx.compose.foundation.text", "androidx.compose.foundation.text.input", "androidx.compose.foundation.selection",
      "androidx.compose.foundation.shape", "androidx.compose.material3", "androidx.compose.animation",
      "androidx.compose.ui.draw", "androidx.compose.ui.graphics", "androidx.compose.ui.text",
    )
    val surface = survey.apiSurface(packages)
    val typeUse = mutableMapOf<String, Int>()
    val catOfType = mutableMapOf<String, GenericSurvey.Cat>()
    val paramCats = mutableMapOf<GenericSurvey.Cat, Int>()
    var modifierParams = 0
    for ((_, f) in surface) {
      for (p in f.valueParameters) {
        val c = survey.category(p.type)
        paramCats.merge(c, 1, Int::plus)
        val t = survey.typeText(p.type)
        // A Modifier parameter is a chain: the existing modifier mechanism, not a value codec.
        if (t == "Modifier") {
          paramCats.merge(c, -1, Int::plus)
          modifierParams++
          continue
        }
        if (c != GenericSurvey.Cat.FUNCTION && c != GenericSurvey.Cat.PRIMITIVE) {
          typeUse.merge(t, 1, Int::plus)
          catOfType[t] = c
        }
      }
    }
    line("# Generic mechanisms: coverage from metadata")
    line()
    line("## 1. Call records")
    line()
    line("API surface: ${surface.size} public, non-hidden composables and Modifier extensions in ${packages.size} packages; ${surface.sumOf { it.second.valueParameters.size }} parameters.")
    line()
    line("| Parameter category | Parameters |")
    line("|---|---|")
    GenericSurvey.Cat.entries.forEach { line("| $it | ${paramCats[it] ?: 0} |") }
    line("| (Modifier chains, not counted above) | $modifierParams |")
    line()
    val byCat = catOfType.entries.groupBy({ it.value }, { it.key })
    line("Distinct non-primitive, non-function parameter types: ${catOfType.size}.")
    for ((cat, types) in byCat.toSortedMap()) {
      line()
      line("- **$cat** (${types.size}): " + types.sortedByDescending { typeUse[it] }.joinToString(", ") { "$it×${typeUse[it]}" })
    }
    // Producers of call-recorded types: how many are fully replayable (every parameter covered).
    val callTypes = catOfType.filterValues { it == GenericSurvey.Cat.CALL }.keys
    var producers = 0
    var replayable = 0
    var lambdaProducers = 0
    val fq = index.classes.keys.associateBy { it.substringAfterLast('.') }
    val seen = mutableSetOf<String>()
    for (t in callTypes) {
      val full = fq[t.substringBefore('<')] ?: continue
      for (p in survey.producers(full)) {
        if (!seen.add(p.id)) continue
        producers++
        val cats = p.params.map { survey.category(it) }
        when {
          cats.all { it.ordinal <= GenericSurvey.Cat.CALL.ordinal } -> replayable++
          GenericSurvey.Cat.FUNCTION in cats -> lambdaProducers++
        }
      }
    }
    line()
    line("Producers (public constructors, factories, constant properties) of the CALL types: $producers; replayable with every argument covered: $replayable; taking a lambda: $lambdaProducers; other uncovered argument: ${producers - replayable - lambdaProducers}.")
    // Property reads on call-recorded values: constructor-backed (could be read back from the record) or computed (error stubs).
    var ctorBacked = 0
    var computed = 0
    for (t in callTypes) {
      val k = index.classes[fq[t.substringBefore('<')] ?: continue] ?: continue
      val ctorParams = k.constructors.flatMap { c -> c.valueParameters.map { it.name } }.toSet()
      for (p in k.properties.filter { it.visibility == Visibility.PUBLIC }) if (p.name in ctorParams) ctorBacked++ else computed++
    }
    line("Public properties of the CALL types: $ctorBacked constructor-backed (readable from the record), $computed computed (error stubs, or host snapshot).")

    // ---- 2. Remote objects ----
    line()
    line("## 2. Remote objects")
    line()
    val states = listOf(
      "androidx.compose.foundation.lazy.LazyListState", "androidx.compose.foundation.lazy.grid.LazyGridState",
      "androidx.compose.foundation.lazy.staggeredgrid.LazyStaggeredGridState", "androidx.compose.foundation.ScrollState",
      "androidx.compose.foundation.pager.PagerState", "androidx.compose.foundation.text.input.TextFieldState",
      "androidx.compose.material3.SheetState", "androidx.compose.material3.DrawerState", "androidx.compose.material3.SnackbarHostState",
      "androidx.compose.material3.DatePickerState", "androidx.compose.material3.DateRangePickerState", "androidx.compose.material3.TimePickerState",
      "androidx.compose.material3.TopAppBarState", "androidx.compose.material3.TooltipState", "androidx.compose.material3.SwipeToDismissBoxState",
      "androidx.compose.material3.SliderState", "androidx.compose.material3.RangeSliderState", "androidx.compose.material3.BottomSheetScaffoldState",
      "androidx.compose.foundation.interaction.MutableInteractionSource",
    )
    line("| State | Observed fields | Commands (suspend, awaited) | Commands (Unit) | Sync return (not generic) | Lambda arg (not generic) | Uncovered type |")
    line("|---|---|---|---|---|---|---|")
    val totals = IntArray(6)
    val notGeneric = mutableListOf<String>()
    for (s in states) {
      if (s !in index.classes) {
        line("| ${s.substringAfterLast('.')} | not on the classpath | | | | | |")
        continue
      }
      val m = survey.stateMembers(s)
      val counts = GenericSurvey.MemberCat.entries.map { c -> m.count { it.cat == c } }
      counts.forEachIndexed { i, n -> totals[i] += n }
      line("| ${s.substringAfterLast('.')} | " + counts.joinToString(" | ") + " |")
      m.filter { it.cat.ordinal >= GenericSurvey.MemberCat.SYNC_RETURN.ordinal }.forEach { notGeneric += "${s.substringAfterLast('.')}.${it.detail} (${it.cat})" }
    }
    line("| **total** | " + totals.joinToString(" | ") + " |")
    line()
    line("Members outside the mechanism:")
    notGeneric.forEach { line("- $it") }

    // ---- 3. Recorded interfaces ----
    line()
    line("## 3. Recorded interfaces")
    val recorded = setOf("androidx.compose.ui.graphics.Path")
    val hostRes = setOf("androidx.compose.ui.graphics.ImageBitmap", "androidx.compose.ui.graphics.Canvas", "androidx.compose.ui.graphics.drawscope.DrawContext", "androidx.compose.ui.graphics.layer.GraphicsLayer")
    for (scope in listOf(
      "androidx.compose.ui.graphics.drawscope.DrawScope" to listOf("androidx.compose.ui.graphics.drawscope"),
      "androidx.compose.ui.graphics.drawscope.ContentDrawScope" to listOf("androidx.compose.ui.graphics.drawscope"),
      "androidx.compose.ui.graphics.GraphicsLayerScope" to listOf("androidx.compose.ui.graphics"),
      "androidx.compose.ui.graphics.Path" to listOf("androidx.compose.ui.graphics"),
    )) {
      val members = survey.scopeMembers(scope.first, scope.second, recorded, hostRes)
      line()
      line("### ${scope.first.substringAfterLast('.')} (${members.size} members and extensions)")
      line()
      for ((cat, ms) in members.groupBy { it.cat }.toSortedMap()) {
        line("- **$cat** (${ms.size}): " + ms.joinToString(", ") { it.detail })
      }
    }

    val out = File("build/generic-survey.md")
    out.parentFile.mkdirs()
    out.writeText(report.toString())
    println(report)
    assertTrue(surface.size > 100)
  }
}
