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
import kotlin.metadata.ClassKind
import kotlin.metadata.KmClass
import kotlin.metadata.KmClassifier
import kotlin.metadata.KmFunction
import kotlin.metadata.KmProperty
import kotlin.metadata.KmType
import kotlin.metadata.KmValueParameter
import kotlin.metadata.Modality
import kotlin.metadata.Visibility
import kotlin.metadata.declaresDefaultValue
import kotlin.metadata.isNullable
import kotlin.metadata.jvm.signature
import kotlin.metadata.kind
import kotlin.metadata.modality
import kotlin.metadata.visibility

/** One curated message: it applies to a declaration that [match]es by name, or names one of [types] in its signature. */
class StubMessage(
  /** Fully qualified names; a `*` stands for any run of characters (`androidx.compose.foundation.gestures.detect*Gestures`). */
  val match: List<String>,
  /** Compose types (fully qualified) whose appearance in a signature selects this message. */
  val types: List<String>,
  val message: String,
  /** What the owner reads in the stub counts: the message's class (`curated`, `never`, `notYet`). */
  val kind: String,
)

/** A declaration the desktop jars do not have (Android-only), named in the config so it still fails with a message. */
class ExtraStub(
  /** Fully qualified Compose name (`androidx.compose.ui.platform.LocalContext`). */
  val name: String,
  /** `fun` or `val`. */
  val kind: String,
  /** A function's parameter names; the last takes a trailing lambda. */
  val params: List<String>,
  val message: String,
)

/**
 * MS4-07 (design §11, §19): for every public declaration of an included package that the group does
 * not generate, a stub that fails to compile with a message, so no public Compose name in an included
 * package is an "unresolved reference" in a guest.
 *
 * - A top-level function becomes a function with Compose's parameter names, every type widened to
 *   `Any?`, and a default (`= null`) only where Compose has one: a call fails on the deprecation, and
 *   still resolves by name, position and trailing lambda. Compose's types are not needed (and many
 *   have no mirror). A function whose receiver is `Modifier` or a generated scope keeps that receiver.
 * - A top-level property becomes an `Any?` property; a top-level class, interface or object an empty
 *   one (with Compose's type parameters), unless the guest already declares that name.
 * - The members of a generated scope interface that are not generated become member stubs.
 * - Design §60: a public constructor becomes a function of the class's name where its message says what to write instead: that of a
 *   stubbed class with a curated message (`GenericShape { … }`), and that of a class the guest makes with a `*Defaults` factory
 *   only (`ButtonColors(…)`, [Config.factoryOnly]).
 *
 * The message comes from the config's curated list (by name, or by a type in the signature), else it
 * is the generic "not generated yet" text naming the declaration's category.
 */
class ErrorStubs(
  private val config: Config,
  private val index: GenericIndex,
  private val plans: List<Plan>,
  /** Mirror package → names the guest declares outside this generation's stubs (hand-written, values, generated). */
  private val existing: Map<String, Set<String>>,
  /** The generated scopes (`androidx.compose.foundation.layout.RowScope`). */
  private val scopes: List<String>,
  /**
   * Mirror package → names another group's guest module declares in a package this module shares (SIZE_OPTIONS step 3:
   * core and the optional material3 groups). No stub of any kind, functions included, takes such a name: a second
   * declaration would be a duplicate on JS, wasm and iOS and an overload that resolves by luck elsewhere.
   */
  private val siblings: Map<String, Set<String>> = emptyMap(),
  /**
   * MS4-18 (rv-395 M1): `pkg|name` of the widgets a group with a base declares. The group stubs the overloads of these it does
   * not generate (`SearchBar(state, inputField, …)`), next to the widget that owns the name: core skips every name a sibling guest
   * declares, so nobody else would. A name here is a top-level function of an included or not-included package alike.
   */
  private val overloadsOf: Set<String> = emptySet(),
  /** MS4-50: `pkg|name|parameters` of the remote objects' guest factories; a stub with exactly these would be their twin. */
  private val remoteFactories: Set<String> = emptySet(),
  /** §60: Compose class (fully qualified) → this group's `*Defaults` factories that make one (`ButtonDefaults.buttonColors`). */
  private val factories: Map<String, List<String>> = emptyMap(),
  /** §60: mirror package → the base's error-stub functions; a constructor stub core has (`TextFieldColors`) is not written again. */
  private val baseStubs: Map<String, Set<String>> = emptyMap(),
) {
  /** One stub's text and the class of its message, for the counts. */
  class Stub(
    val pkg: String,
    val name: String,
    val text: String,
    val kind: String,
    val message: String,
    /** A function stub's signature as Kotlin tells overloads apart (receiver, name, arity), so two that collide keep one. */
    val erased: String? = null,
    /** A member of a generated scope interface (its text is indented into the interface), not a top-level declaration. */
    val member: Boolean = false,
  )

  private val messages: List<StubMessage> = config.stubMessages
  private val matchers = messages.map { m -> m to m.match.map(::globToRegex) }

  private fun globToRegex(glob: String) = Regex(glob.split('*').joinToString(".*") { Regex.escape(it) })

  private fun curated(fq: String, typeNames: Set<String>): StubMessage? {
    for ((m, rs) in matchers) if (rs.any { it.matches(fq) }) return m
    for (m in messages) if (m.types.any { it in typeNames }) return m
    return null
  }

  /** Slot kinds whose message names the alternative (MS4-09: K12 and K7 are the owner's 2026-11-26 decision, MS4-51b). */
  private val kindMessages = setOf(SlotKind.K5, SlotKind.K7, SlotKind.K10, SlotKind.K12, SlotKind.K13, SlotKind.K14)

  /**
   * MS4-09 (review of #351, H2): the kind-specific message of the first function-typed parameter of [f] whose
   * kind has one, so `LinearProgressIndicator(progress = { … })`, `Modifier.offset { }` and `Slider(thumb = …)`
   * fail with the alternative that fits the parameter's type, not a generic text.
   */
  private fun kindMessage(f: KmFunction, generic: String): String? {
    return firstKindMessage(
      generic,
      f.valueParameters.map { p ->
        val t = p.type.toRef()
        val why = if (t.isFunction && slotKind(t) in kindMessages) slotMessage(p.name, t) else null
        KindCandidate(p.name, p.declaresDefaultValue, why)
      },
    )
  }

  private fun messageFor(pkg: String, name: String, category: String, typeNames: Set<String>, f: KmFunction? = null): Pair<String, String> {
    val byName = matchers.firstOrNull { (_, rs) -> rs.any { it.matches("$pkg.$name") } }?.first
    if (byName != null) return "Keliver: ${byName.message}" to byName.kind
    val generic = "Keliver: `$name` ($category in `$pkg`) is not in the generated API. Use a generated alternative, an app component or a bridge ($DESIGN §11)."
    f?.let { kindMessage(it, generic) }?.let { return it to "slot" }
    curated("$pkg.$name", typeNames)?.let { return "Keliver: ${it.message}" to it.kind }
    return generic to "generic"
  }

  /** `(pkg, name, receiver simple name or owner, parameter names)` of everything the group already stubs or generates. */
  private val handled: Set<String> = plans.map { p -> sig(p.decl.pkg, p.decl.owner ?: p.decl.receiver?.simpleName, p.decl.name, p.decl.params.map { it.name }) }.toSet()

  private fun sig(pkg: String, owner: String?, name: String, params: List<String>) = "$pkg|${owner ?: ""}|$name|${params.joinToString(",")}"

  private val hardKeywords = setOf(
    "as", "break", "class", "continue", "do", "else", "false", "for", "fun", "if", "in", "interface", "is", "null", "object",
    "package", "return", "super", "this", "throw", "true", "try", "typealias", "typeof", "val", "var", "when", "while",
  )

  private fun id(n: String) = if (n in hardKeywords || !n.all { it.isLetterOrDigit() || it == '_' }) "`$n`" else n

  private fun classNameOf(t: KmType?): String? = (t?.classifier as? KmClassifier.Class)?.name?.replace('/', '.')

  /** Stubs not written because no guest type stands for their receiver (or the standard library owns the name): `pkg.name (why)`. */
  val skipped: MutableList<String> = mutableListOf()

  /**
   * Does the guest declare a type for the Compose class [fq] (the values module, hand-written code, a generated scope or a
   * placeholder)? A class that is itself an error stub does not count: it is `DeprecationLevel.ERROR`, so naming it in
   * another stub's signature would not compile.
   */
  private fun hasMirror(fq: String): Boolean {
    val pkg = packageOf(fq)
    val simple = fq.removePrefix("$pkg.")
    return '.' !in simple && simple in existing[mirrorPackage(pkg)].orEmpty()
  }

  /**
   * The guest type a stub's receiver keeps: the guest's `Modifier`, a generated scope's mirror, the guest's mirror
   * of the receiver's class (`Dp`, `Color`, `TextRange`, a stub class), a Kotlin built-in as it is; `null` when none
   * stands for it. Never `Any?`: an always-applicable extension imported by `*` outranks the standard library's
   * (and the real function's) wherever its package is imported (review of #338, H1).
   */
  private fun receiverOf(t: KmType): String? {
    val fq = classNameOf(t) ?: return null
    return when {
      fq == MODIFIER -> "dev.keliver.compose.ui.Modifier"
      fq in scopes -> mirrorFq(fq)
      t.arguments.isNotEmpty() -> null
      fq == "kotlin.Any" || fq == "kotlin.Nothing" || fq == "kotlin.Unit" -> null
      fq.startsWith("kotlin.") -> "$fq" + if (t.isNullable) "?" else ""
      hasMirror(fq) -> mirrorFq(fq) + if (t.isNullable) "?" else ""
      else -> null
    }
  }

  /**
   * A stub on a guest value type (`Dp`, `ColorScheme`, …; not `Modifier`, a scope or a built-in) outranks, under a `*` import
   * of its package, a standard-library extension of the same name that applies to that type (`Comparable<T>.coerceAtLeast`)
   * and a top-level function the guest declares (`contentColorFor(Color)` beside `ColorScheme.contentColorFor`). Such a name is
   * skipped (review of #338, fix 2).
   */
  private fun shadowsOnGuestType(receiverType: KmType?, pkg: String, name: String): Boolean {
    val fq = receiverType?.let(::classNameOf) ?: return false
    if (fq == MODIFIER || fq in scopes || fq.startsWith("kotlin.") || !hasMirror(fq)) return false
    return name in stdlibFunctionNames || name in existing[mirrorPackage(pkg)].orEmpty()
  }

  private fun typeNames(f: KmFunction): Set<String> = buildSet {
    classNameOf(f.receiverParameterType)?.let(::add)
    f.valueParameters.forEach { p -> collect(p.type, this) }
    f.returnType.let { collect(it, this) }
  }

  private fun collect(t: KmType, into: MutableSet<String>) {
    classNameOf(t)?.let(into::add)
    t.arguments.forEach { a -> a.type?.let { collect(it, into) } }
    t.abbreviatedType?.let { collect(it, into) }
  }

  private fun returnText(f: KmFunction): String = when (classNameOf(f.returnType)) {
    "kotlin.Unit" -> "Unit"
    MODIFIER -> "dev.keliver.compose.ui.Modifier"
    else -> "Nothing"
  }

  private fun isComposable(f: KmFunction) = f.signature?.descriptor?.contains("Landroidx/compose/runtime/Composer;") == true

  private fun category(f: KmFunction, receiver: String?): String = when {
    isComposable(f) -> "composable function"
    receiver == "Modifier" || classNameOf(f.receiverParameterType) == MODIFIER -> "modifier"
    else -> "function"
  }

  private fun paramList(f: KmFunction, requireFirst: Boolean): String = f.valueParameters.withIndex().joinToString(", ") { (i, p) ->
    val vararg = if (p.varargElementType != null) "vararg " else ""
    val default = if (p.declaresDefaultValue && p.varargElementType == null && !(requireFirst && i == 0)) " = null" else ""
    "$vararg${id(p.name)}: Any?$default"
  }

  /**
   * The parameters of a stub that is an overload of a remote object's real factory in the guest: the first one the factory
   * does not have is required, the others keep Compose's defaults. So `rememberSwipeToDismissBoxState(confirmValueChange = { … })`
   * reaches the stub and its message, and a call the real factory takes never does. Null when the stub is no such overload, or
   * when it has a second such parameter no overload requires (`rememberSliderState(value, valueRange = …)` would then miss
   * `onValueChangeFinished`): the first parameter is required there, as beside any name the guest has.
   */
  private fun paramListBesideFactory(f: KmFunction, pkg: String): String? {
    val prefix = "$pkg|${f.name}|"
    val real = remoteFactories.filter { it.startsWith(prefix) }.flatMap { it.removePrefix(prefix).split(',') }.toSet()
    val lacking = f.valueParameters.filter { it.name !in real }
    if (real.isEmpty() || lacking.isEmpty() || f.valueParameters.any { it.varargElementType != null }) return null
    val required = index.packageFunctions[pkg].orEmpty()
      .filter { it.fn.name == f.name && !index.isHidden(it.facade, it.fn) }
      .mapNotNull { o -> o.fn.valueParameters.firstOrNull { it.name !in real }?.name }
    if (lacking.any { it.name !in required }) return null
    return f.valueParameters.joinToString(", ") { p ->
      "${id(p.name)}: Any?" + if (p.declaresDefaultValue && p !== lacking.first()) " = null" else ""
    }
  }

  private fun render(message: String, decl: String): String =
    "@Deprecated(${kotlinString(message)}, level = DeprecationLevel.ERROR)\n@$STUB_MARKER\n$decl\n\n"

  private fun functionStub(f: KmFunction, pkg: String, owner: String?, member: Boolean): Stub? {
    val params = f.valueParameters.map { it.name }
    val receiverSimple = owner ?: classNameOf(f.receiverParameterType)?.substringAfterLast('.')
    if (sig(pkg, receiverSimple, f.name, params) in handled) return null
    // MS4-20c: a function the guest writes by hand (every overload): no stub twin.
    if ("$pkg.${f.name}" in config.handWrittenFunctions) return null
    if (receiverSimple == null && "$pkg|${f.name}|${params.joinToString(",")}" in remoteFactories) return null
    // A name the guest already has (generated, hand-written, a class): a stub that a call with no arguments, or only
    // defaulted ones, could pick is ambiguous with the real one, so its first parameter is required, and a stub with
    // no parameters would be the real one's twin.
    val takenByGuest = f.name in existing[mirrorPackage(pkg)].orEmpty()
    // MS4-51b slice 2b: a name only a GENERATED declaration owns makes the stub's first parameter required only when a call
    // with no arguments could pick that declaration (every parameter defaults). `absoluteOffset(offset: Density.() -> IntOffset)`
    // needs its argument, so `Modifier.absoluteOffset()` reaches Compose's `absoluteOffset(x, y)` stub and its message, not
    // "no value passed for parameter 'x'".
    val takenByPlan = "$pkg|${f.name}" in handledNames
    // Only for a modifier (a widget's stub keeps its first parameter required: `FlowRow { }` and `Layout(…)` resolve as before).
    val narrow = classNameOf(f.receiverParameterType) == MODIFIER && "$pkg|${f.name}" !in handledNamesCallableBare
    val nameTaken = takenByGuest || (takenByPlan && !narrow)
    if ((takenByGuest || takenByPlan) && f.valueParameters.isEmpty()) return null
    val (msg, kind) = messageFor(pkg, f.name, category(f, receiverSimple), typeNames(f), f)
    val receiverType = f.receiverParameterType
    val receiverName = receiverType?.let { receiverOf(it) }
    if (receiverType != null && receiverName == null) {
      skipped += "$pkg.${f.name} (no guest type for the receiver ${classNameOf(receiverType)})"
      return null
    }
    // A stub on a built-in receiver, or on none, named like a standard-library function would outrank it wherever its package is
    // imported by `*` (`count.coerceAtLeast(0)`, `error("…")`).
    if ((receiverName == null || receiverName.startsWith("kotlin.")) && f.name in stdlibFunctionNames) {
      skipped += "$pkg.${f.name} (the standard library has the name)"
      return null
    }
    if (shadowsOnGuestType(receiverType, pkg, f.name)) {
      skipped += "$pkg.${f.name} (on a guest type; the standard library or the guest already has the name)"
      return null
    }
    val receiver = receiverName?.let { "$it." } ?: ""
    val ret = returnText(f)
    val paramsText = (if (receiverSimple == null) paramListBesideFactory(f, pkg) else null) ?: paramList(f, requireFirst = nameTaken)
    val text = render(msg, "public fun $receiver${id(f.name)}($paramsText): $ret = ${body()}")
    // Two overloads that differ only in parameter names have one signature in Kotlin: the first stays.
    // The receiver is a parameter on the JVM, so it is part of the signature, as an `Any?` one is `Object`.
    val erased = f.name + "(" + (listOfNotNull(receiver.removeSuffix(".").ifEmpty { null }) + f.valueParameters.map { if (it.varargElementType != null) "vararg" else "Any?" }).joinToString(",") + ")"
    return Stub(mirrorPackage(pkg), f.name, text, kind, msg, erased, member)
  }

  private fun body() = "throw UnsupportedOperationException()"

  private val handledNames: Set<String> = plans.map { "${it.decl.pkg}|${it.decl.name}" }.toSet()

  /** `pkg|name` of the plans a call with no arguments could resolve to (every parameter has a default). */
  private val handledNamesCallableBare: Set<String> =
    plans.filter { p -> p.decl.params.all { it.hasDefault } }.map { "${it.decl.pkg}|${it.decl.name}" }.toSet()

  /** An extension on a class a sibling group's guest module declares (`TimePickerState.isPm`): this module cannot name that receiver. */
  private fun onSibling(receiver: KmType?, pkg: String, sibling: Set<String>): Boolean {
    val fq = classNameOf(receiver) ?: return false
    return fq.startsWith("$pkg.") && fq.removePrefix("$pkg.").substringBefore('.') in sibling
  }

  private fun propertyStub(p: KmProperty, pkg: String, member: Boolean): Stub? {
    // Design §46: a property the guest writes by hand (`LocalIndication`): no stub twin.
    if ("$pkg.${p.name}" in config.handWrittenFunctions) return null
    val (msg, kind) = messageFor(
      pkg,
      p.name,
      "property",
      buildSet {
        classNameOf(p.receiverParameterType)?.let(::add)
        collect(p.returnType, this)
      },
    )
    val receiverType = p.receiverParameterType
    val receiverName = receiverType?.let { receiverOf(it) }
    if (receiverType != null && receiverName == null) {
      skipped += "$pkg.${p.name} (no guest type for the receiver ${classNameOf(receiverType)})"
      return null
    }
    if (receiverName != null && receiverName.startsWith("kotlin.") && p.name in stdlibFunctionNames) {
      skipped += "$pkg.${p.name} (the standard library has the name)"
      return null
    }
    if (shadowsOnGuestType(receiverType, pkg, p.name)) {
      skipped += "$pkg.${p.name} (on a guest type; the standard library or the guest already has the name)"
      return null
    }
    val receiver = receiverName?.let { "$it." } ?: ""
    val text = render(msg, "public val $receiver${id(p.name)}: Any?\n  get() = ${body()}")
    return Stub(mirrorPackage(pkg), p.name, text, kind, msg, null, member)
  }

  private fun classStub(fq: String, c: KmClass): Stub {
    val pkg = packageOf(fq)
    val simple = fq.removePrefix("$pkg.")
    val (msg, kind) = messageFor(pkg, simple, "class", emptySet())
    val generics = if (c.typeParameters.isEmpty()) "" else c.typeParameters.joinToString(", ", "<", ">") { id(it.name) }
    val decl = when (c.kind) {
      ClassKind.INTERFACE -> "public interface $simple$generics"
      ClassKind.OBJECT -> "public object $simple"
      ClassKind.ANNOTATION_CLASS -> "public annotation class $simple"
      else -> "public class $simple$generics private constructor()"
    }
    return Stub(mirrorPackage(pkg), simple, render(msg, decl), kind, msg)
  }

  /**
   * §60: the public constructors of [c] as functions of its name, with Compose's parameter names. Without them a call fails on the
   * class stub's private constructor, or on the guest's own one that takes something else, with an error about arguments and not
   * [msg]. A constructor with no parameters is skipped: it would be the class stub's own constructor's twin.
   */
  private fun constructorStubs(fq: String, c: KmClass, msg: String, kind: String): List<Stub> {
    if (c.kind != ClassKind.CLASS || c.modality == Modality.ABSTRACT || c.modality == Modality.SEALED) return emptyList()
    // The config writes this one itself (`VerticalAlignmentLine(merger)`).
    if (config.extraStubs.any { it.name == fq }) return emptyList()
    val pkg = packageOf(fq)
    val simple = fq.removePrefix("$pkg.")
    val jvm = index.jvmName(fq)
    fun type(p: KmValueParameter) = if (p.varargElementType != null) "vararg" else "Any?"
    // Two constructors that differ in types only (`Shadow(radius, brush, …)` and `Shadow(radius, color, …)`) are one signature here:
    // one stub, with the parameters of both, and those that only one has are optional.
    return c.constructors.filter { isPublic(it.visibility) && !index.isHidden(jvm, it) && it.valueParameters.isNotEmpty() }
      .groupBy { ctor -> ctor.valueParameters.map(::type) }.values
      .map { twins ->
        val all = twins.flatMap { it.valueParameters }.groupBy { it.name }
        val params = all.map { (name, uses) ->
          when {
            uses.first().varargElementType != null -> "vararg ${id(name)}: Any?"
            uses.size < twins.size || uses.any { it.declaresDefaultValue } -> "${id(name)}: Any? = null"
            else -> "${id(name)}: Any?"
          }
        }
        val erased = "$simple(${all.values.joinToString(",") { type(it.first()) }})"
        Stub(mirrorPackage(pkg), simple, render(msg, "public fun ${id(simple)}(${params.joinToString(", ")}): Nothing = ${body()}"), kind, msg, erased)
      }
  }

  private val factoryOnly = config.factoryOnly.map(::globToRegex)

  /**
   * §60: `ButtonColors(…)` and its like: the message names the factories the guest has (two at most). A class another group's guest
   * declares (`MenuItemColors`) is that group's, as every name of a sibling is; one the base's guest stubs is the base's
   * (`TextFieldColors`, which `SearchBarDefaults.inputFieldColors` of an optional group makes too).
   */
  private fun factoryOnlyStubs(): List<Stub> = factories.toSortedMap().filterKeys { fq ->
    val (name, mirror) = fq.substringAfterLast('.') to mirrorPackage(packageOf(fq))
    factoryOnly.any { it.matches(fq) } && name !in siblings[mirror].orEmpty() && name !in baseStubs[mirror].orEmpty()
  }.flatMap { (fq, names) ->
    val c = index.classes[fq] ?: return@flatMap emptyList()
    val calls = names.distinct().take(2).joinToString(" or ") { "$it(…)" }
    val msg = "Keliver: ${article(fq.substringAfterLast('.'))} `${fq.substringAfterLast('.')}` is made by the component's defaults, from the theme the host draws with. Use $calls, and name the colours you change."
    constructorStubs(fq, c, msg, "curated")
  }

  private fun isPublic(v: Visibility) = v == Visibility.PUBLIC

  /** Compose's experimental marker (`ExperimentalLayoutApi`), which the guest writes as a marker and not as a stub ([markers]). */
  private fun isOptInMarker(simple: String, c: KmClass) = c.kind == ClassKind.ANNOTATION_CLASS && simple.startsWith("Experimental")

  /** One opt-in marker of an included package: its mirror package and its declaration. */
  class Marker(val pkg: String, val name: String, val text: String)

  /**
   * The experimental opt-in markers of the included packages (`ExperimentalLayoutApi`, `ExperimentalAnimationApi`, …) that the guest
   * does not declare by hand, each a real marker: a screen's `@OptIn(ExperimentalLayoutApi::class)` compiles, and what it opts in to is
   * generated or a stub with its own reason. The guest's declarations do not carry the markers, as with the hand-written
   * `ExperimentalFoundationApi`: a missing `@OptIn` is the native build's to report.
   */
  fun markers(): List<Marker> = config.includePackages.sorted().flatMap { pkg ->
    val mirror = mirrorPackage(pkg)
    index.classes.toSortedMap()
      .filter { (fq, c) ->
        val simple = fq.removePrefix("$pkg.")
        c.name.substringBeforeLast('/', "") == pkg.replace('.', '/') && '.' !in simple && isPublic(c.visibility) && isOptInMarker(simple, c) &&
          simple !in existing[mirror].orEmpty() && simple !in siblings[mirror].orEmpty()
      }
      .map { (fq, _) ->
        val simple = fq.removePrefix("$pkg.")
        Marker(
          mirror,
          simple,
          "/** As Compose's `$fq`: the marker only, so a screen's `@OptIn($simple::class)` compiles. The guest's declarations do not carry it. */\n" +
            "@RequiresOptIn(\"This API is experimental in Compose and is likely to change or be removed in the future.\")\n" +
            "@Retention(AnnotationRetention.BINARY)\npublic annotation class $simple\n\n",
        )
      }
  }

  /** Every stub for [config]'s included packages and extra stubs, in a stable order. */
  fun stubs(): List<Stub> {
    val out = mutableListOf<Stub>()
    val seen = mutableSetOf<String>()
    fun add(s: Stub?) {
      if (s != null && seen.add(s.pkg + "|" + (s.erased ?: s.text))) out += s
    }
    for (pkg in config.includePackages.sorted()) {
      val mirror = mirrorPackage(pkg)
      val taken = existing[mirror].orEmpty()
      val sibling = siblings[mirror].orEmpty()
      for (pf in index.packageFunctions[pkg].orEmpty().sortedBy { it.fn.name }) {
        if (index.isHidden(pf.facade, pf.fn) || pf.fn.name.contains('$') || pf.fn.name.contains('-')) continue
        if (pf.fn.name in sibling || onSibling(pf.fn.receiverParameterType, pkg, sibling)) continue
        add(functionStub(pf.fn, pkg, null, member = false))
      }
      for (p in index.packageProperties[pkg].orEmpty().sortedBy { it.name }) {
        if (onSibling(p.receiverParameterType, pkg, sibling) || p.name in taken || p.name in sibling || p.name.contains('$') || p.name.contains('-')) continue
        add(propertyStub(p, pkg, member = false))
      }
      val classes = index.classes.filter { (fq, c) ->
        // The package is what precedes the class's last '/', exactly (`packageOf` guesses from letter case).
        c.name.substringBeforeLast('/', "") == pkg.replace('.', '/') &&
          '.' !in c.name.substringAfterLast('/') &&
          isPublic(c.visibility) &&
          c.kind != ClassKind.COMPANION_OBJECT &&
          c.kind != ClassKind.ENUM_ENTRY &&
          !fq.contains('$') &&
          fq.removePrefix("$pkg.").first().isUpperCase()
      }
      for ((fq, c) in classes.toSortedMap()) {
        val simple = fq.removePrefix("$pkg.")
        if (simple in taken || simple in sibling || isOptInMarker(simple, c)) continue
        val stub = classStub(fq, c)
        add(stub)
        if (stub.kind != "generic") constructorStubs(fq, c, stub.message, stub.kind).forEach(::add)
      }
    }
    factoryOnlyStubs().forEach(::add)
    for (key in overloadsOf.sorted()) {
      val pkg = key.substringBefore('|')
      val name = key.substringAfter('|')
      for (pf in index.packageFunctions[pkg].orEmpty().filter { it.fn.name == name }) {
        if (index.isHidden(pf.facade, pf.fn)) continue
        add(functionStub(pf.fn, pkg, null, member = false))
      }
    }
    for (e in config.extraStubs) {
      val pkg = e.name.substringBeforeLast('.')
      val name = e.name.substringAfterLast('.')
      val msg = "Keliver: ${e.message}"
      val decl = if (e.kind == "val") {
        render(msg, "public val ${id(name)}: Any?\n  get() = ${body()}")
      } else {
        // Android-only names do not exist in the guest, so nothing ties with them: every parameter has a default, and a
        // `vararg ` prefix in the config keeps Compose's vararg, so `BackHandler { }` and `stringResource(id, a, b)` reach the message.
        val params = e.params.map { p -> if (p.startsWith("vararg ")) "vararg ${id(p.removePrefix("vararg "))}: Any?" else "${id(p)}: Any? = null" }
        render(msg, "public fun ${id(name)}(${params.joinToString(", ")}): Nothing = ${body()}")
      }
      add(Stub(mirrorPackage(pkg), name, decl, "curated", msg))
    }
    return out
  }

  /** The member stubs of the generated scope [scopeFq] (indented for the interface's body). */
  fun scopeMembers(scopeFq: String): List<Stub> {
    val pkg = packageOf(scopeFq)
    if (pkg !in config.includePackages) return emptyList()
    val c = index.classes[scopeFq] ?: return emptyList()
    val simple = scopeFq.removePrefix("$pkg.")
    val out = mutableListOf<Stub>()
    for (f in c.functions.filter { isPublic(it.visibility) }.sortedBy { it.name }) {
      if (index.isHidden(index.jvmName(scopeFq), f)) continue
      functionStub(f, pkg, simple, member = true)?.let { out += it }
    }
    for (p in c.properties.filter { isPublic(it.visibility) }.sortedBy { it.name }) propertyStub(p, pkg, member = true)?.let { out += it }
    return out.distinctBy { it.erased ?: it.text }
  }
}

/**
 * The marker every stub carries. It is not an opt-in marker (a call must reach the stub's own message); the build lists it
 * in `apiValidation.nonPublicMarkers`, so the stubs, which no compiled code can call, stay out of the API dumps (review of #338, M3).
 */
const val STUB_MARKER = "dev.keliver.compose.KeliverErrorStub"

/** Names the standard library's top-level functions and extensions carry, which a stub on a built-in or no receiver must not shadow. */
val stdlibNames: Set<String> = setOf(
  "apply", "let", "also", "run", "with", "takeIf", "takeUnless", "to", "plus", "minus", "times", "div", "rem",
  "equals", "toString", "hashCode", "copy", "invoke", "get", "set", "compareTo", "contains", "iterator",
)

/** [stdlibNames] plus every public static name in the standard library's file facades (`StringsKt`, `CollectionsKt`, …), read from its jar. */
val stdlibFunctionNames: Set<String> by lazy {
  val names = stdlibNames.toMutableSet()
  runCatching {
    val location = kotlin.Unit::class.java.protectionDomain.codeSource.location
    java.util.jar.JarFile(File(location.toURI())).use { jar ->
      for (e in jar.entries()) {
        val n = e.name
        if (!n.startsWith("kotlin/") || !n.endsWith("Kt.class") || '$' in n.substringAfterLast('/')) continue
        val cls = runCatching { Class.forName(n.removeSuffix(".class").replace('/', '.'), false, ErrorStubs::class.java.classLoader) }.getOrNull() ?: continue
        for (m in runCatching { cls.declaredMethods }.getOrDefault(emptyArray())) {
          if (!java.lang.reflect.Modifier.isPublic(m.modifiers) || !java.lang.reflect.Modifier.isStatic(m.modifiers)) continue
          val name = m.name.substringBefore('-').substringBefore('$')
          names += name
          // A property's getter: `getIndices` is `indices`.
          if ((name.startsWith("get") || name.startsWith("is")) && name.length > 3) names += name.removePrefix("get").replaceFirstChar { it.lowercase() }
        }
      }
    }
  }
  names
}

/** The stub counts by message class: `1234 (curated 40, never 136, notYet 3, generic 1055)`. */
fun stubCounts(stubs: List<ErrorStubs.Stub>): String {
  val by = stubs.groupingBy { it.kind }.eachCount()
  return "${stubs.size} (" + by.entries.sortedBy { it.key }.joinToString { "${it.key} ${it.value}" } + ")"
}

/** Names declared at the top level of the Kotlin sources in [roots] (files named in [skip] excluded), by package. */
fun scanDeclaredNames(roots: List<File>, skip: Set<String>): Map<String, Set<String>> {
  val out = mutableMapOf<String, MutableSet<String>>()
  for (root in roots) {
    if (!root.exists()) continue
    for (f in root.walk().filter { it.isFile && it.extension == "kt" && it.name !in skip }.sortedBy { it.path }) {
      declaredNames(f.readText(), out)
    }
  }
  return out
}

/** One parameter of a stubbed function: its [name], whether it has a default, and the message of its slot kind ([why]; null: none). */
internal class KindCandidate(val name: String, val optional: Boolean, val why: String?)

/**
 * The kind-specific message of the first parameter that has one. A required parameter's kind comes first: an optional one
 * listed before it must not name itself under the generic text while a call can only fail on the required one (review of
 * #351, low). An optional parameter the caller may have left out: the stub also catches calls that never passed it, so the
 * message says what is wrong with this overload first and adds the kind note for a call that does pass it (review of #351b,
 * item 2). Pulled out of `ErrorStubs.kindMessage` (MS4-20c) so a synthetic test can pin the order.
 */
internal fun firstKindMessage(generic: String, params: List<KindCandidate>): String? {
  for (p in params.sortedBy { it.optional }) {
    val why = p.why ?: continue
    return if (p.optional) "$generic If you pass '${p.name}': $why" else "Keliver: '${p.name}': $why"
  }
  return null
}

private val packageLine = Regex("""^package\s+([\w.]+)""", RegexOption.MULTILINE)
private val topLevel = Regex(
  // The name is what follows the optional receiver (`dev.keliver.compose.ui.Modifier.width(`), and ends at a delimiter.
  """^(?:@[\w.]+(?:\([^)]*\))?\s+)*(?:(?:public|internal|private|data|sealed|enum|value|annotation|abstract|open|inline|infix|operator|const|fun|expect|actual)\s+)*(?:class|interface|object|typealias|fun|val|var)\s+(?:<[^>]*>\s*)?(?:[\w.<>?, ]+?\.)?`?(\w+)`?(?=[\s(<:={]|$)""",
  RegexOption.MULTILINE,
)

/** "a" or "an" before the class name [name] in a message. */
internal fun article(name: String): String = if (name.first() in "AEIO") "an" else "a"

/** Adds the top-level names [text] declares to [into], under its package. */
fun declaredNames(text: String, into: MutableMap<String, MutableSet<String>>) {
  val pkg = packageLine.find(text)?.groupValues?.get(1) ?: return
  val names = into.getOrPut(pkg) { mutableSetOf() }
  for (m in topLevel.findAll(text)) names += m.groupValues[1]
}
