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

/** How the checked-in guest API answers one K12 parameter (the sweep's outcomes, in the order they are tried). */
internal enum class K12Outcome { BOUND, SAMPLED, MESSAGE, DECLARATION, CONSTRUCTOR_REFUSED, GUEST_INLINE, NOT_GENERATED, NEITHER }

/** One guest source file the generator emitted: its package and text. */
internal class GuestFile(val text: String) {
  val pkg: String = Regex("""(?m)^package ([\w.]+)""").find(text)?.groupValues?.get(1) ?: ""
}

/**
 * Classifies a K12 parameter BY WHAT THE GENERATOR EMITTED, as text, so the matchers can be called on synthetic text and
 * shown to refuse the near misses (GenericSurveyTest's negative cases). Every match is tied to the declaration: its
 * package (the files with that `package` line) and its name.
 */
internal object K12Emitted {
  fun message(param: String, canonicalType: String) = "'$param': `$canonicalType` is a value Compose re-reads every frame"

  /** The guest package a survey item's declarations are emitted in (`owner` has `androidx.compose.` removed). */
  fun packageOf(source: String, owner: String): String {
    val segments = owner.split('.')
    // A function or a constructor is `pkg.name`; a member is `pkg.Class.name`.
    return "dev.keliver.compose." + segments.dropLast(if (source == "member") 2 else 1).joinToString(".")
  }

  /**
   * SAMPLED: a remote object's factory. The emitted function `<name>(…, <param>: () -> …): T` RETURNS a class declared
   * `T(public val remote: RemoteObject)` in the same package. A function that keeps the lambda and returns anything else is
   * not this (the silent once-only sampling K12 exists to stop).
   */
  fun sampled(files: List<GuestFile>, pkg: String, name: String, param: String): Boolean {
    val inPkg = files.filter { it.pkg == pkg }
    val signature = Regex("""(?m)^\s*(?:public )?fun ${Regex.escape(name)}\(([^\n]*)\): ([\w.]+) \{""")
    return inPkg.any { f ->
      signature.findAll(f.text).any { m ->
        Regex("""\b${Regex.escape(param)}: \(\) -> """).containsMatchIn(m.groupValues[1]) &&
          inPkg.any { Regex("""class ${Regex.escape(m.groupValues[2].substringAfterLast('.'))}\(public val remote: RemoteObject\)""").containsMatchIn(it.text) }
      }
    }
  }

  /**
   * MESSAGE: K12's own text for this parameter and type, and the NEXT declaration after it is `<name>` (the `@Deprecated`
   * precedes its stub or overload) with this parameter in its parentheses.
   */
  fun whole(files: List<GuestFile>, pkg: String, name: String, param: String, canonicalType: String): Boolean {
    val emitted = message(param, canonicalType)
    val next = Regex("""\bfun\s+(?:[\w.]+\.)?(\w+)\(([^\n]*)""")
    return files.filter { it.pkg == pkg }.any { f ->
      generateSequence(f.text.indexOf(emitted).takeIf { it >= 0 }) { i -> f.text.indexOf(emitted, i + 1).takeIf { it >= 0 } }.any { at ->
        val m = next.find(f.text, at)
        m != null && m.groupValues[1] == name && Regex("""\b${Regex.escape(param)}\b""").containsMatchIn(m.groupValues[2])
      }
    }
  }

  /**
   * DECLARATION: an error stub of `<name>` in the same package (the `@Deprecated` message, the `@KeliverErrorStub` line,
   * `fun <name>(…)`) whose parentheses hold this parameter as `<param>: Any?` and whose message names a parameter of the same
   * stub. (The message names the declaration's first PROBLEM parameter, a K12 or a K13 one: AnchoredDraggableState's names
   * `positionalThreshold`, a K13 answer, not its K12 `velocityThreshold`.)
   */
  fun stubbed(files: List<GuestFile>, pkg: String, name: String, param: String): Boolean {
    val stub = Regex(
      """@Deprecated\("([^"\\]*+(?:\\.[^"\\]*+)*+)"[^\n]*\n@dev\.keliver\.compose\.KeliverErrorStub\s+(?:public )?fun (?:[\w.]+\.)?${Regex.escape(name)}\(([^\n]*)\): Nothing""",
    )
    return files.filter { it.pkg == pkg }.any { f ->
      stub.findAll(f.text).any { m ->
        val parens = m.groupValues[2]
        val named = Regex("""'(\w+)': `""").find(m.groupValues[1])?.groupValues?.get(1)
        Regex("""\b${Regex.escape(param)}: Any\?""").containsMatchIn(parens) &&
          named != null && Regex("""\b${Regex.escape(named)}: Any\?""").containsMatchIn(parens)
      }
    }
  }

  /**
   * CONSTRUCTOR_REFUSED: the parameter is a constructor's, and the remote object's class declares that constructor as an ERROR
   * (`class <name>(public val remote: RemoteObject) {` then `@Deprecated("Keliver: `<name>()` cannot be constructed in a
   * guest …", level = DeprecationLevel.ERROR)`): the guest cannot call it (a compile error); its factory is the sampled one.
   */
  fun constructorRefused(files: List<GuestFile>, pkg: String, name: String): Boolean {
    val refused = Regex(
      """class ${Regex.escape(name)}\(public val remote: RemoteObject\) \{\s*@Deprecated\("Keliver: `${Regex.escape(name)}\(\)` cannot be constructed in a guest[^"]*", level = DeprecationLevel\.ERROR\)""",
    )
    return files.filter { it.pkg == pkg }.any { refused.containsMatchIn(it.text) }
  }

  /**
   * GUEST_INLINE: the guest writes the function itself (`Dp.takeOrElse { … }`) as an `inline fun` with this parameter and result
   * type. The lambda of an `inline fun` cannot be kept, so it is called during the call, as Compose's own: nothing is re-read
   * per frame and nothing crosses. ([handWritten] is keliver-compose-values, without the files the generator writes.)
   */
  fun guestInline(handWritten: List<GuestFile>, pkg: String, name: String, param: String, canonicalType: String): Boolean {
    val result = canonicalType.substringAfterLast('.')
    val inline = Regex("""(?m)^public inline fun (?:[\w.]+\.)?${Regex.escape(name)}\(${Regex.escape(param)}: \(\) -> ${Regex.escape(result)}\)""")
    return handWritten.any { it.pkg == pkg && inline.containsMatchIn(it.text) }
  }

  fun classify(
    files: List<GuestFile>,
    source: String,
    owner: String,
    param: String,
    canonicalType: String,
    bound: Boolean,
    handWritten: List<GuestFile> = emptyList(),
  ): K12Outcome {
    val pkg = packageOf(source, owner)
    val name = owner.substringAfterLast('.')
    val all = files.joinToString("\n") { it.text }
    // Out of the guest API by an ERROR-level deprecation (`MutableTransform`, a class "not in the generated API"), or absent.
    val absent = !Regex("""\b${Regex.escape(name)}\b""").containsMatchIn(all) ||
      Regex("""`${Regex.escape(name)}` \((?:class|function) in `[\w.]+`\) is not in the generated API""").containsMatchIn(all)
    return when {
      bound -> K12Outcome.BOUND
      sampled(files, pkg, name, param) -> K12Outcome.SAMPLED
      whole(files, pkg, name, param, canonicalType) -> K12Outcome.MESSAGE
      stubbed(files, pkg, name, param) -> K12Outcome.DECLARATION
      source == "constructor" && constructorRefused(files, pkg, name) -> K12Outcome.CONSTRUCTOR_REFUSED
      source == "function" && guestInline(handWritten, pkg, name, param, canonicalType) -> K12Outcome.GUEST_INLINE
      absent -> K12Outcome.NOT_GENERATED
      else -> K12Outcome.NEITHER
    }
  }
}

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
   * the `@Deprecated` text naming the parameter and its type, directly above the declaration of that name, in its package),
   * or is SAMPLED by a remote object's factory (an emitted function taking `() -> T` that returns a class declared
   * `(public val remote: RemoteObject)`), or fails through its DECLARATION (an error stub of that name in that package with
   * the parameter as `Any?` and a message naming one of its parameters, or no declaration in the guest API at all, a compile
   * error). All are read from what the generator EMITTED, per parameter, per declaration (not from the message function,
   * which answers for any K12 type; matchers: [K12Emitted], their near misses: [k12MatchersRefuseNearMisses]). A K12 parameter
   * with none of these fails here. Counts go to `build/k12-sweep.md`. A remote object's class that refuses its own constructor
   * (`CarouselState()`, an ERROR) is a sixth outcome. Today (24): 4 bind, 2 sampled, 6 message, 6 declaration, 1 constructor
   * refused, 5 not generated, 0 neither.
   */
  @Test fun everyK12ParameterBindsOrFailsWithItsMessage() {
    class Hit(val source: String, val owner: String, val param: String, val type: TypeRef)
    val hits = mutableListOf<Hit>()
    // The per-frame call sites of core's checked-in guest module (declared as a test input: guestSources_core).
    val files = File("../keliver-compose-core-compose/src/commonMain/kotlin").walkTopDown().filter { it.name.startsWith("Generated") && it.extension == "kt" }
      .map { GuestFile(it.readText()) }.toList()
    val handWritten = File("../keliver-compose-values/src/commonMain/kotlin").walkTopDown()
      .filter { it.extension == "kt" && !it.name.startsWith("Generated") }.map { GuestFile(it.readText()) }.toList()
    val generated = files.joinToString("\n") { it.text }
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
    val refused = mutableListOf<Hit>()
    val guestInline = mutableListOf<Hit>()
    val notGenerated = mutableListOf<Hit>()
    val neither = mutableListOf<Hit>()
    TypeMap.perFrameEnabled = true
    try {
      for (h in hits) {
        // A shape the binding serves is BOUND only where the generator emitted a call site for THIS parameter of this
        // declaration (the label names the declaration, the assignment the parameter; an overload's other parameters do
        // not match).
        val name = h.owner.substringAfterLast('.')
        val site = h.source == "function" && TypeMap.perFrameOf(h.type) != null &&
          generatedSites.any { (param, label) -> param == h.param && (label.startsWith("$name(") || label.startsWith("Modifier.$name {")) }
        // Every other outcome is read from what the generator EMITTED, tied to the declaration (K12Emitted).
        when (K12Emitted.classify(files, h.source, h.owner, h.param, h.type.canonical(), site, handWritten)) {
          K12Outcome.BOUND -> bound += h
          K12Outcome.SAMPLED -> remoteSampled += h
          K12Outcome.MESSAGE -> message += h
          K12Outcome.DECLARATION -> declaration += h
          K12Outcome.CONSTRUCTOR_REFUSED -> refused += h
          K12Outcome.GUEST_INLINE -> guestInline += h
          K12Outcome.NOT_GENERATED -> notGenerated += h
          K12Outcome.NEITHER -> neither += h
        }
      }
    } finally {
      TypeMap.perFrameEnabled = false
    }
    fun names(l: List<Hit>) = l.joinToString { "${it.owner}.${it.param}: ${it.type.canonical()}" }
    val report = buildString {
      appendLine("# K12 sweep (MS4-51b remainder, C3)")
      appendLine()
      appendLine("${hits.size} K12 parameters: ${bound.size} bind, ${remoteSampled.size} are sampled by a remote object's factory, ${message.size} fail with their message, ${declaration.size} fail through their declaration's stub, ${refused.size} are constructors a remote object's class refuses (a compile error), ${guestInline.size} are called by the guest's own inline function, ${notGenerated.size} are not in the guest API (a compile error), ${neither.size} neither.")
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
      appendLine("## Constructor refused by the remote object's class (${refused.size})")
      for (h in refused) appendLine("- ${h.owner}.${h.param}: `${h.type.canonical()}`")
      appendLine()
      appendLine("## Called by the guest's own inline function (${guestInline.size})")
      for (h in guestInline) appendLine("- ${h.owner}.${h.param}: `${h.type.canonical()}`")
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

  /**
   * The sweep's matchers on synthetic text: each real shape counts under its outcome (positive control), and each near miss
   * the review found lands in NEITHER (the sweep would then fail).
   */
  @Test fun k12MatchersRefuseNearMisses() {
    val pkg = "foundation.pager"
    fun files(vararg texts: String) = texts.map { GuestFile("package dev.keliver.compose.$pkg\n\n$it\n") }
    fun outcome(f: List<GuestFile>, owner: String, param: String, type: String = "()->kotlin.Int", source: String = "function") =
      K12Emitted.classify(f, source, "$pkg.$owner", param, type, bound = false)
    val remoteClass = "public class Pager(public val remote: RemoteObject) {\n}"
    val stubOf = { named: String, sig: String ->
      "@Deprecated(\"Keliver: '$named': `(kotlin.Float)->kotlin.Float` must answer the host at once (K13).\", level = DeprecationLevel.ERROR)\n" +
        "@dev.keliver.compose.KeliverErrorStub\npublic fun $sig: Nothing = throw UnsupportedOperationException()"
    }

    // Hole 1, sampled: a factory that returns a remote object's class is sampled; a plain wrapper that keeps the lambda is not,
    // and neither is a function that merely shares its name with a remote class.
    assertEquals(K12Outcome.SAMPLED, outcome(files(remoteClass, "public fun rememberPager(count: () -> kotlin.Int): Pager {\n}"), "rememberPager", "count"))
    assertEquals(K12Outcome.NEITHER, outcome(files(remoteClass, "public fun rememberPager(count: () -> kotlin.Int): kotlin.Unit {\n}"), "rememberPager", "count"), "a wrapper that keeps the lambda")
    assertEquals(K12Outcome.NEITHER, outcome(files(remoteClass, "public fun rememberPager(count: () -> kotlin.Int): Other {\n}"), "rememberPager", "count"), "returns a class that is not a remote object's")
    assertEquals(K12Outcome.NEITHER, outcome(files(remoteClass, "public fun Pager(count: () -> kotlin.Int, y: Int) = 1"), "Pager", "count", source = "constructor"), "the class alone is not the factory")

    // A remote class's refused constructor counts only when the class says so.
    val refusing = "public class Pager(public val remote: RemoteObject) {\n  @Deprecated(\"Keliver: `Pager()` cannot be constructed in a guest: x.\", level = DeprecationLevel.ERROR)\n  public constructor()\n}"
    assertEquals(K12Outcome.CONSTRUCTOR_REFUSED, outcome(files(refusing), "Pager", "count", source = "constructor"))
    assertEquals(K12Outcome.NEITHER, outcome(files(remoteClass), "Pager", "count", source = "constructor"), "a remote class that does not refuse its constructor")

    // Hole 2, stubbed: the stub must hold this parameter as Any? and its message must name a parameter of the same stub, in this package.
    val stub = stubOf("positionalThreshold", "Drag(positionalThreshold: Any?, velocityThreshold: Any?)")
    assertEquals(K12Outcome.DECLARATION, outcome(files(stub), "Drag", "velocityThreshold", "()->kotlin.Float", "constructor"))
    assertEquals(K12Outcome.NEITHER, outcome(files(stub, "public fun Drag(positionalThreshold: Any?, newOne: () -> kotlin.Float): Drag"), "Drag", "newOne", "()->kotlin.Float", "constructor"), "a third overload emitted normally beside a stub")
    assertEquals(K12Outcome.NEITHER, outcome(files(stubOf("gone", "Drag(positionalThreshold: Any?, velocityThreshold: Any?)")), "Drag", "velocityThreshold", "()->kotlin.Float", "constructor"), "the message names no parameter of the stub")
    assertEquals(
      K12Outcome.NEITHER,
      outcome(listOf(GuestFile("package dev.keliver.compose.elsewhere\n\n$stub\n"), GuestFile("package dev.keliver.compose.$pkg\n\npublic fun Drag(velocityThreshold: () -> kotlin.Float): Drag\n")), "Drag", "velocityThreshold", "()->kotlin.Float", "constructor"),
      "a stub of the same name in another package",
    )

    // Hole 3, whole: the message counts for the declaration directly below it, not for any other that takes the same type.
    val message = "@Deprecated(\"Keliver: 'block': `()->kotlin.Int` is a value Compose re-reads every frame, and so on.\", level = DeprecationLevel.ERROR)"
    val mine = "$message\n@dev.keliver.compose.KeliverErrorStub\npublic fun takeOrElse(block: Any?): Nothing = throw UnsupportedOperationException()"
    assertEquals(K12Outcome.MESSAGE, outcome(files(mine), "takeOrElse", "block"))
    assertEquals(K12Outcome.NEITHER, outcome(files(mine, "public fun other(block: () -> kotlin.Int): Unit {\n}"), "other", "block"), "a message for another declaration")
    assertEquals(K12Outcome.NEITHER, outcome(listOf(GuestFile("package dev.keliver.compose.elsewhere\n\n$mine\n"), GuestFile("package dev.keliver.compose.$pkg\n\npublic fun takeOrElse(block: () -> kotlin.Int): Unit {\n}\n")), "takeOrElse", "block"), "a message in another package")

    // The guest's own function counts only when it is inline (its lambda cannot be kept), in this package, with this result type.
    val other = files("public fun unrelated(): Unit = takeOrElse()")
    fun own(text: String) = K12Emitted.classify(other, "function", "$pkg.takeOrElse", "block", "()->kotlin.Int", bound = false, handWritten = files(text))
    assertEquals(K12Outcome.GUEST_INLINE, own("public inline fun Dp.takeOrElse(block: () -> Int): Int = block()"))
    assertEquals(K12Outcome.NEITHER, own("public fun Dp.takeOrElse(block: () -> Int): Int = block()"), "not inline: it could keep the lambda")
    assertEquals(K12Outcome.NEITHER, own("public inline fun Dp.takeOrElse(block: () -> Long): Long = block()"), "another overload")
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
