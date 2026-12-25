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
import java.lang.reflect.Method
import java.net.URLClassLoader

/**
 * The `*Defaults` objects the generated set's default expressions name (`ButtonDefaults.shape`,
 * `CardDefaults.cardColors()`, `DividerDefaults.Thickness`), mirrored for the guest
 * (docs/COMPOSE_GENERATOR_DESIGN.md §5–§7). Each member is one of:
 *
 * - [Member.Reference]: a `@Composable` getter of a colour, shape or text style. The guest's value
 *   is a reference by name; the host resolves it by calling the real getter where the widget renders.
 * - [Member.Snapshot]: a plain value (`Dp`, `PaddingValues`, …), read from the jar at generation
 *   time and written into the guest as a literal. As a parameter's default it never travels (the
 *   host evaluates the default itself); a guest that passes it explicitly sends the snapshot.
 * - [Member.Factory]: a function returning a type only factories make (`ButtonColors`). Every
 *   public overload is mirrored; a call is recorded in the guest and made by the host, by its tag in
 *   the lock. A factory parameter whose default names non-public API (`FilledButtonTokens.…`) gets
 *   that value as a snapshot, so the host can always call with every argument.
 */
class DefaultsMirror(
  private val api: ApiReader,
  private val src: SourceReader,
  classpath: List<File>,
  /**
   * Types the config says cannot cross (its `typeMessages`, by type): a factory of one
   * (`ScrollableDefaults.flingBehavior()`) is not mirrored, so a parameter defaulting to it is left
   * out of the stub with that message, as a parameter of that type would be.
   */
  private val refused: Map<String, String> = emptyMap(),
  /**
   * MS4-18 remainder (design §32): `<owner fq>.<member>` of every composable member of an `object` the config generates as a widget
   * (`PullToRefreshDefaults.Indicator`). A default that calls one is a call of that widget, which the guest can write: it is no
   * `*Defaults` member to mirror, so it resolves to nothing (and the guest has no error stub of that name beside the widget).
   */
  private val widgetMembers: Set<String> = emptySet(),
  /** MS4-18 remainder (§32): the config's `themeTokenDefaults`, for the factories' parameters ([applyThemeTokens]). */
  private val themeTokenDefaults: Set<String> = emptySet(),
) {
  sealed interface Member {
    val ownerFq: String
    val name: String

    /**
     * [composable]: Compose's getter is `@Composable` (a colour from the theme). A constant `Shape` (`PullToRefreshDefaults.shape`) is a plain
     * val, so the guest's is too and reads outside composition (rv-417 M1). [deprecated]: Compose's WARNING on a swept constant, carried.
     */
    data class Reference(override val ownerFq: String, override val name: String, val type: TypeRef, val composable: Boolean = true, val deprecated: PropertyDeprecation? = null) : Member
    data class Snapshot(override val ownerFq: String, override val name: String, val type: TypeRef, val literal: String, val deprecated: PropertyDeprecation? = null) : Member
    data class Factory(override val ownerFq: String, override val name: String, val overloads: List<DeclInfo>) : Member

    /** Not mirrored: an ERROR property, or an ERROR function when Compose's member is a function ([call]). */
    data class Unsupported(
      override val ownerFq: String,
      override val name: String,
      val reason: String,
      val call: Boolean = false,
      /** Found by [describeRest] only: it carries the error stubs' marker, so it stays out of the API dump (a later mirror is no removal). */
      val rest: Boolean = false,
    ) : Member
  }

  private val loader by lazy { URLClassLoader(classpath.map { it.toURI().toURL() }.toTypedArray(), ClassLoader.getPlatformClassLoader()) }
  private val members = linkedMapOf<String, Member>()

  /** Everything resolved, in first-reference order. */
  val all: Collection<Member> get() = members.values

  /** The members [expr] names, resolved (and their factories' defaults, recursively). */
  fun resolve(expr: String, imports: Map<String, String>, pkg: String): List<Member> =
    // MS4-18 slice 2: a bare call of a member the source imports from a `*Defaults` object (`PullToRefreshBox`'s default
    // `indicator = { Indicator(...) }` is `PullToRefreshDefaults.Indicator`, imported by name).
    BARE_CALL.findAll(expr).mapNotNull<MatchResult, Member> { m ->
      val fq = imports[m.groupValues[1]] ?: return@mapNotNull null
      val owner = fq.substringBeforeLast('.', "")
      if (owner.substringAfterLast('.').endsWith("Defaults") && fq.substringAfterLast('.') == m.groupValues[1] && fq !in widgetMembers) {
        member(owner, m.groupValues[1], isCall = true)
      } else {
        null
      }
    }.toList() + DEFAULTS_REF.findAll(expr).mapNotNull<MatchResult, Member> { m ->
      val obj = m.groupValues[1]
      val ownerFq = imports[obj] ?: "$pkg.$obj"
      if ("$ownerFq.${m.groupValues[2]}" in widgetMembers) return@mapNotNull null
      val resolved = member(ownerFq, m.groupValues[2], isCall = m.groupValues[3].isNotEmpty())
      if (resolved is Member.Factory && m.groupValues[3].isNotEmpty()) {
        val (positional, named) = callArguments(expr, m.range.last + 1)
        if (resolved.overloads.none { callable(it, positional, named) }) {
          // MS4-16: `SuggestionChipDefaults.suggestionChipBorder(enabled)` is a composable overload whose
          // other parameters default to theme tokens; the mirror has no such overload (a mirrored
          // parameter without a snapshot has no default), and a factory returning null is not mirrored.
          // The parameter is left out, and the host's own default applies.
          return@mapNotNull Member.Unsupported(
            ownerFq,
            resolved.name,
            "its default calls ${resolved.name} with ($positional positional arguments), which needs the theme's tokens or may return null; the host's default applies" +
              // MS4-17h2: the parameters that block, by name only (the same test `callable` makes); nothing when none does (a nullable result).
              resolved.overloads.flatMap { blockers(it, positional, named) }.distinct().takeIf { it.isNotEmpty() }
                ?.let { "; no default the mirror can write: ${it.joinToString()}" }.orEmpty(),
            call = true,
          )
        }
      }
      resolved
    }.toList()

  /**
   * MS4-45c (design §39): every other public constant of an object already mirrored (`SwitchDefaults.IconSize`, `ButtonDefaults.IconSize`,
   * `ListItemDefaults.…`), so a guest that names one compiles and reads Compose's value, not only a constant a parameter's default
   * happens to name. A constant is a property with no receiver, no `@Composable` getter and no setter. One whose type crosses becomes
   * a [Member.Snapshot] (read from the jar by [property], a design token such as `SwitchTokens.IconHandleSize` included: the getter
   * returns the number); a constant of a type that does not is a [Member.Unsupported], listed in [excludedConstants] with its reason.
   * A `@Composable` getter (a colour from `MaterialTheme`) is not a constant: it is mirrored only when a default names it, as before.
   */
  fun mirrorConstants() {
    sweeping = true
    try {
      for (ownerFq in members.values.map { it.ownerFq }.distinct()) {
        for ((name, _) in api.publicProperties(ownerFq)) {
          val key = "$ownerFq.$name"
          if (key in members) continue
          val source = src.property(ownerFq, name) ?: continue // an accessor the sources do not show: not a constant to mirror
          if (source.composableGetter) continue
          // rv-417 M2: Compose's `@Deprecated`, as a function's is followed: HIDDEN is not mirrored (a guest cannot name it in Compose
          // either), ERROR is an error stub with Compose's message, WARNING is carried on the guest's constant.
          val dep = source.deprecated
          val m = if (dep?.level == "ERROR" || dep?.level == "HIDDEN") {
            null // not read: the member is no value
          } else {
            when (val found = property(ownerFq, name)) {
              // rv-417 L1: the object cannot be loaded here (`SliderDefaults` needs Skiko for a `Path()` field), so the value is the
              // design token its initialiser names (`SliderTokens.TickMarksContainerSize`), read as a snapshot is.
              is Member.Unsupported -> tokenFallback(ownerFq, name, source, found) ?: found
              else -> found
            }
          }.let { applyDeprecation(dep, ownerFq, name, it) }
          if (m == null) {
            excludedConstants += "$key: Compose hides it (@Deprecated, HIDDEN)"
            continue
          }
          members[key] = m
          if (m is Member.Unsupported) excludedConstants += "$key: ${m.reason}"
          if (dep?.level == "WARNING") carriedDeprecations += "$key: ${dep.message ?: "deprecated"}"
        }
      }
    } finally {
      sweeping = false
    }
  }

  /**
   * Design §53: every other public member of an object already mirrored (`BottomAppBarDefaults.bottomAppBarFabColor`,
   * `FloatingActionButtonDefaults.bottomAppBarFabElevation()`) is an error stub that says why, where a guest that names one got
   * "unresolved reference". The host resolves a member by name, from the names it was built with, so a new one needs a host. What
   * Compose hides, what the config generates as a widget and what [provided] names (by owner: the members of a hand-written
   * supertype) is left alone. Called last: nothing else of the generation reads these members.
   */
  fun describeRest(provided: Map<String, Set<String>>) {
    for (ownerFq in members.values.map { it.ownerFq }.distinct()) {
      fun left(name: String) = "$ownerFq.$name".let { it !in members && it !in widgetMembers } && name !in provided[ownerFq].orEmpty() && name.all { it.isLetterOrDigit() || it == '_' }
      for ((name, _) in api.publicProperties(ownerFq)) {
        val source = src.property(ownerFq, name)
        if (!left(name) || source == null || source.deprecated?.level == "HIDDEN") continue
        members["$ownerFq.$name"] = Member.Unsupported(ownerFq, name, "$REST Use a MaterialTheme colour or shape", rest = true)
      }
      for (name in api.publicFunctionNames(ownerFq)) {
        val shown = api.functions(ownerFq, name).filter { runCatching { src.complete(it) }.isSuccess && !it.isHidden }
        if (!left(name) || shown.isEmpty()) continue
        val reason = if (shown.all { it.returns.fq == "kotlin.Unit" }) "it is a composable that draws, not a value, and it is not generated" else "$REST Leave the parameter out: the host's default applies"
        members["$ownerFq.$name"] = Member.Unsupported(ownerFq, name, reason, call = true, rest = true)
      }
    }
  }

  private fun tokenFallback(ownerFq: String, name: String, source: SourceProperty, failed: Member.Unsupported): Member? {
    if (!failed.reason.startsWith("its value could not be read")) return null
    val type = api.property(ownerFq, name)?.takeIf { it.fq == "androidx.compose.ui.unit.Dp" && !it.nullable } ?: return null
    val init = source.initializer?.trim()?.takeIf { Regex("""[A-Z]\w*Tokens\.\w+""").matches(it) } ?: return null
    val literal = snapshotTokens(init, source.imports, packageOf(ownerFq), mirror = true)?.takeIf { it != init } ?: return null
    return Member.Snapshot(ownerFq, name, type, literal)
  }

  /** The swept constants Compose deprecates at WARNING level (carried on the guest's constant), for the generator's report. */
  val carriedDeprecations = mutableListOf<String>()

  private var sweeping = false

  /** The constants [mirrorConstants] left out, `Owner.name: reason`, for the generator's report. */
  val excludedConstants = mutableListOf<String>()

  private fun callArguments(expr: String, open: Int): Pair<Int, Set<String>> = Companion.callArguments(expr, open)

  /** The `themeTokenDefaults` entries that matched a parameter (Main refuses one that did not). */
  val appliedThemeTokens = mutableSetOf<String>()

  /**
   * MS4-18 remainder (§32): [expr]'s `XTokens.Member.value` (a design token of the theme, which Compose keeps internal:
   * `NavigationDrawerTokens.ActiveIndicatorColor.value`) written as the public theme value it stands for, read from the jar:
   * `MaterialTheme.colorScheme.secondaryContainer`, `MaterialTheme.shapes.small`, `CircleShape`. The text means the same in the
   * guest (its theme references) and on the host (Compose's), so the declaration needs no separate guest default. Null when a token
   * is not one of those (a typography or elevation token), or its value cannot be read; the second is the imports the text needs.
   */
  fun themeTokens(expr: String, imports: Map<String, String>, pkg: String): Pair<String, Map<String, String>>? {
    val added = mutableMapOf<String, String>()
    var failed = false
    val out = THEME_TOKEN.replace(expr) { m ->
      val ownerFq = imports[m.groupValues[1]] ?: "$pkg.${m.groupValues[1]}"
      val value = runCatching {
        val cls = loader.loadClass(binaryName(ownerFq))
        getter(cls, m.groupValues[2])!!.invoke(cls.getField("INSTANCE").get(null))
      }.getOrNull()
      val enum = value?.javaClass?.let { if (it.isEnum) it else it.superclass }
      val name = (value as? Enum<*>)?.name
      val text = when (enum?.simpleName) {
        "ColorSchemeKeyTokens" -> name!!.replaceFirstChar { it.lowercase() }.takeIf { it in api.propertyNames("androidx.compose.material3.ColorScheme") }
          ?.let {
            added["MaterialTheme"] = "androidx.compose.material3.MaterialTheme"
            "MaterialTheme.colorScheme.$it"
          }
        "ShapeKeyTokens" -> when (name) {
          "CornerNone" -> "RectangleShape".also { added[it] = "androidx.compose.ui.graphics.RectangleShape" }
          "CornerFull" -> "CircleShape".also { added[it] = "androidx.compose.foundation.shape.CircleShape" }
          "CornerExtraSmall", "CornerSmall", "CornerMedium", "CornerLarge", "CornerExtraLarge" ->
            "MaterialTheme.shapes.${name.removePrefix("Corner").replaceFirstChar { it.lowercase() }}".also { added["MaterialTheme"] = "androidx.compose.material3.MaterialTheme" }
          else -> null // the one-sided shapes (`CornerLargeTop`) are built from a corner size
        }
        else -> null
      }
      if (text == null) failed = true
      text ?: m.value
    }
    return if (failed) null else out to added
  }

  /**
   * MS4-18 remainder (§32): the entries of the config's `themeTokenDefaults` that name a parameter of [d] ([key] gives each one's
   * entry) have their default rewritten by [themeTokens], so the parameter can be passed (and defaulted by the host) instead of
   * being left to it. A default that cannot be rewritten is the config's mistake.
   */
  fun applyThemeTokens(d: DeclInfo, key: (ParamInfo) -> String) {
    for (p in d.params) {
      if (key(p) !in themeTokenDefaults) continue
      appliedThemeTokens += key(p)
      val text = p.defaultText ?: error("themeTokenDefaults: ${key(p)} has no default")
      val (rewritten, imports) = themeTokens(text, d.imports, d.pkg) ?: error("themeTokenDefaults: ${key(p)}: `$text` names a design token that is not a theme colour or shape")
      p.defaultText = rewritten
      d.imports = d.imports + imports
    }
  }

  /**
   * MS4-18 remainder (§32): inside an object, Compose's source names the object's own members bare or as `this.member`
   * (`containerColor: Color = this.indicatorContainerColor`, `maxDistance: Dp = IndicatorMaxDistance`). Neither reads outside the
   * object, so the default texts of an object-member widget say `Owner.member`, which the `*Defaults` scan then mirrors.
   */
  fun qualifyOwnerMembers(d: DeclInfo) {
    val ownerFq = d.objectOwnerFq ?: return
    val owner = d.objectOwner!!
    val names = api.propertyNames(ownerFq)
    val params = d.params.map { it.name }.toSet()
    for (p in d.params) {
      var text = p.defaultText ?: continue
      text = text.replace(Regex("""\bthis\.([A-Za-z_]\w*)""")) { "$owner.${it.groupValues[1]}" }
      text = text.replace(Regex("""(?<![.\w"])([A-Za-z_]\w*)\b(?!\s*[(=:])""")) { m ->
        if (m.groupValues[1] in names && m.groupValues[1] !in params) "$owner.${m.groupValues[1]}" else m.value
      }
      p.defaultText = text
    }
  }

  /**
   * MS4-17b: the first class [expr] names as `Owner.member` that Compose does not make public (RichTooltip's
   * `ElevationTokens.Level0`), or null. Neither the guest's mirror nor the host's renderer can name it.
   */
  fun nonPublicOwner(expr: String, imports: Map<String, String>, pkg: String): String? =
    Regex("""(?<![\w.])([A-Z][A-Za-z0-9]*)\.[A-Za-z_]""").findAll(expr).map { it.groupValues[1] }
      .firstOrNull { owner -> api.isPublicClass(imports[owner] ?: "$pkg.$owner") == false }

  /** Whether a call with [positional] leading arguments and the [named] ones binds to [o] with every other parameter defaulted. */
  private fun callable(o: DeclInfo, positional: Int, named: Set<String>): Boolean {
    if (o.returns.nullable || positional + named.size > o.params.size) return false
    return blockers(o, positional, named).isEmpty()
  }

  /**
   * The names of the parameters that stop a call with [positional] leading arguments and the [named] ones from binding to [o] with every
   * other parameter defaulted ([callable] is "none"; a nullable result is not one of them).
   */
  private fun blockers(o: DeclInfo, positional: Int, named: Set<String>): List<String> =
    o.params.withIndex().filterNot { (index, p) ->
      index < positional ||
        p.name in named ||
        // MS4-17h2: a parameter the config leaves out of the guest's factory (`dropParams`, `selectionColors`) is not the guest's to
        // write: the host's call keeps Compose's own default for it.
        (p.hasDefault && "${o.pkg}.${o.owner}.${o.name}#${p.name}" in TypeMap.droppedParams) ||
        // An omitted parameter keeps its default in the mirror only when the default can be written there
        // (a value like `AssistChipTokens.FlatOutlineColor.value` cannot, and the overload is then an error stub).
        (p.hasDefault && p.defaultText?.let { isLiteralDefault(it) || snapshotTokens(it, o.imports, o.pkg, mirror = true) != null } == true)
    }.map { it.value.name }

  private fun member(ownerFq: String, name: String, isCall: Boolean): Member {
    val key = "$ownerFq.$name"
    members[key]?.let { return it }
    val m = if (isCall) factory(ownerFq, name) else property(ownerFq, name)
    members[key] = m
    if (m is Member.Factory) {
      // A factory's return type is mirrored as an opaque value before its parameters are classified.
      m.overloads.map { it.returns.fq }.filter { !TypeMap.isMapped(TypeRef(it)) }.forEach { TypeMap.opaque += it }
    }
    return m
  }

  private fun property(ownerFq: String, name: String): Member {
    val type = api.property(ownerFq, name) ?: return Member.Unsupported(ownerFq, name, "no public property $name")
    val source = src.property(ownerFq, name) ?: return Member.Unsupported(ownerFq, name, "no source for $name")
    return when {
      source.composableGetter && type.fq in REFERENCE_TYPES && !type.nullable -> Member.Reference(ownerFq, name, type)
      // §46: a window inset of the host (`TopAppBarDefaults.windowInsets`) is a value that names the member: the host reads Compose's own.
      TypeMap.windowInsetsEnabled && type.fq == TypeMap.WINDOW_INSETS && !type.nullable -> Member.Reference(ownerFq, name, type, composable = source.composableGetter)
      // MS4-45c: a constant shape (`PullToRefreshDefaults.shape`) is a reference too: the host reads Compose's own member by name.
      !source.composableGetter && type.fq == "androidx.compose.ui.graphics.Shape" && !type.nullable -> Member.Reference(ownerFq, name, type, composable = false)
      !source.composableGetter && type.fq in SNAPSHOT_TYPES && !type.nullable ->
        snapshot(ownerFq, name, type)?.let { Member.Snapshot(ownerFq, name, type, it) }
          ?: Member.Unsupported(ownerFq, name, readFailure ?: "its value could not be read")
      else -> {
        val what = "a ${if (source.composableGetter) "composable " else ""}${type.canonical()}"
        // A type that HAS a mirror (MS4-49b's `StrokeCap`) is not a type a default's snapshot or reference can be written as.
        val reason = if (type.fq in HAND_MIRRORED_VALUES) "$what has a mirror, but a default of it cannot be written in the guest yet" else "$what has no mirror"
        Member.Unsupported(ownerFq, name, reason)
      }
    }
  }

  private fun factory(ownerFq: String, name: String): Member {
    // Overloads the sources do not show (platform-specific ones) are left out.
    val overloads = api.functions(ownerFq, name).filter { runCatching { src.complete(it) }.isSuccess }
      .onEach { o -> applyThemeTokens(o) { p -> "${o.pkg}.${o.owner}.${o.name}#${p.name}" } }
    if (overloads.isEmpty()) return Member.Unsupported(ownerFq, name, "no public function $name", call = true)
    // A type only a deprecated overload returns (material3's `ChipBorder`, which Compose replaced by
    // `BorderStroke?`) is not mirrored: the host has no converter for it and the guest could not use it.
    // General: a deprecated overload is left out when a non-deprecated one exists and returns another type.
    val visible = visibleOverloads(overloads, { it.isHidden }, { it.deprecation != null }, { it.returns.fq })
    // MS4-18: a `*Defaults` function that returns Unit draws (`DatePickerDefaults.DatePickerTitle(displayMode)`, the body of
    // DatePicker's default `title` slot); it makes no value, so it is not a factory (it would mirror `kotlin.Unit` as a class).
    if (visible.isNotEmpty() && visible.all { it.returns.fq == "kotlin.Unit" }) {
      return Member.Unsupported(ownerFq, name, "it is a composable that draws, not a value: where it is a slot's default, leave that slot out", call = true)
    }
    visible.map { it.returns.fq }.distinct().singleOrNull()?.let { refused[it] }
      ?.let { return Member.Unsupported(ownerFq, name, it.removeSuffix("."), call = true) }
    return Member.Factory(ownerFq, name, visible)
  }

  /**
   * [expr] (a factory parameter's default) with each value it names that code outside Compose
   * cannot (a member of a non-public object such as `FilledButtonTokens.ContainerElevation`, or a
   * non-public top-level constant such as material3's `DisabledAlpha`) replaced by its value when
   * this was generated, written for the guest's mirrors ([mirror]) or for Compose (the host);
   * [expr] itself when it names none; null when one cannot be read.
   */
  fun snapshotTokens(expr: String, imports: Map<String, String>, pkg: String, mirror: Boolean, factoryOwnerFq: String? = null, locals: Set<String> = emptySet()): String? {
    var failed = false
    val out = TOKEN.replace(expr) { m ->
      val (dot, owner, member, call) = m.destructured
      if (dot.isNotEmpty() || call.isNotEmpty() || failed) return@replace m.value
      val ownerFq = imports[owner] ?: "$pkg.$owner"
      if (member.isNotEmpty()) {
        // `Owner.member`: only a non-public owner needs a snapshot.
        if (api.isPublicClass(ownerFq) != false) return@replace m.value
        val type = api.anyProperty(ownerFq, member)
        val literal = type?.let { snapshot(ownerFq, member, it, mirror) }
        if (literal == null) failed = true
        literal ?: m.value
      } else {
        // A bare name: a non-public top-level property of the declaration's package.
        if (owner in imports) return@replace m.value
        // MS4-18: or, in a factory, a member of its own `*Defaults` object (`DatePickerDefaults.dateFormatter`'s
        // `yearSelectionSkeleton = YearMonthSkeleton`), which neither the guest's mirror object nor the host's call site has.
        // (A name the factory's own parameters take, `contentColorFor(containerColor)`, is the parameter.)
        if (factoryOwnerFq != null && owner !in locals) {
          val type = api.anyProperty(factoryOwnerFq, owner)
          if (type != null) {
            // rv-395 L5: the host names a public member (`DatePickerDefaults.YearMonthSkeleton`), so a Compose that changes it is followed;
            // the guest's mirror object has none, and keeps the value snapshotted when this was generated.
            if (!mirror && api.property(factoryOwnerFq, owner) != null) return@replace "$factoryOwnerFq.$owner"
            val literal = runCatching { staticValue(loader.loadClass(binaryName(factoryOwnerFq)), owner)?.let { literal(it, type, mirror) } }.getOrNull()
              ?: snapshot(factoryOwnerFq, owner, type, mirror)
            if (literal == null) failed = true
            return@replace literal ?: m.value
          }
        }
        val (facade, type, public) = api.topLevelProperty(pkg, owner) ?: return@replace m.value
        if (public) return@replace m.value
        val literal = runCatching { literal(staticValue(loader.loadClass(facade), owner)!!, type, mirror) }.getOrNull()
        if (literal == null) failed = true
        literal ?: m.value
      }
    }
    return if (failed) null else out
  }

  private fun snapshot(ownerFq: String, name: String, type: TypeRef, mirror: Boolean = true): String? {
    readFailure = null
    val value = runCatching {
      val cls = loader.loadClass(binaryName(ownerFq))
      val instance = cls.getField("INSTANCE").get(null)
      // A `const val` has no getter, only a static field (`DatePickerDefaults.YearMonthSkeleton`). Only the constant sweep reads it:
      // a member a parameter's default names keeps its answer (reading `PagerDefaults.BeyondViewportPageCount` would turn an
      // unreachable parameter into a wire property, which is not this change's to do).
      getter(cls, name)?.invoke(instance) ?: if (sweeping) {
        staticValue(cls, name)
      } else {
        if (cls.declaredFields.any { it.name == name && java.lang.reflect.Modifier.isStatic(it.modifiers) }) readFailure = DEFERRED
        null
      }
    }.onFailure { e ->
      // rv-417 L1: say why (the object's class initialiser failing is not "no value").
      val root = generateSequence(e) { it.cause }.last()
      readFailure = "its value could not be read (${root.javaClass.simpleName})"
    }.getOrNull() ?: return null
    return literal(value, type, mirror)
  }

  /** Why the last [snapshot] found no value, when it knows (the member's `Unsupported` reason). */
  private var readFailure: String? = null

  private fun getter(cls: Class<*>, name: String): Method? {
    val base = "get" + name.replaceFirstChar { it.uppercase() }

    // Public members, then a non-public object's (`getFoo-D9Ej5fM` for a value class, `getFoo$module` if internal).
    // Not the synthetic `getFoo-D9Ej5fM$annotations()` (void) Kotlin writes for an annotated property: the JVM lists
    // methods in no fixed order, and when it came first the value read as null, so a generation was not repeatable
    // (#377). Of what is left, the order is the accessor's own name first, then the value-class form
    // (`getFoo-D9Ej5fM`), then a module-internal one (`getFoo$module`), then by name, so the choice does not depend
    // on the order the JVM lists them in either (MS4-17).
    fun rank(m: Method) = if (m.name == base) {
      0
    } else if (m.name.startsWith("$base-")) {
      1
    } else {
      2
    }
    return (cls.methods.asSequence() + cls.declaredMethods.asSequence())
      .filter {
        it.parameterCount == 0 &&
          it.returnType != Void.TYPE &&
          !it.name.endsWith("\$annotations") &&
          (it.name == base || it.name.startsWith("$base-") || it.name.startsWith("$base$"))
      }
      .sortedWith(compareBy<Method>({ rank(it) }, { it.name }))
      .firstOrNull()
      ?.also { it.isAccessible = true }
  }

  /** A top-level property's value: a `const val`'s static field, or its static getter. */
  private fun staticValue(facade: Class<*>, name: String): Any? {
    facade.declaredFields.firstOrNull { it.name == name && java.lang.reflect.Modifier.isStatic(it.modifiers) }
      ?.let { return it.also { f -> f.isAccessible = true }.get(null) }
    return getter(facade, name)?.invoke(null)
  }

  /** A JVM value of a Compose type as the guest ([mirror]) or the host writes it. */
  private fun literal(value: Any, type: TypeRef, mirror: Boolean = true): String? {
    val written = when (type.fq) {
      "androidx.compose.ui.unit.Dp" -> (value as Float).let { "dev.keliver.compose.ui.unit.Dp(${fmt(it)}f)" }
      "kotlin.Float" -> "${fmt(value as Float)}f"
      "kotlin.Int" -> "$value"
      "kotlin.Boolean" -> "$value"
      "kotlin.String" -> "\"" + (value as String).replace("\\", "\\\\").replace("\"", "\\\"").replace("$", "\\$").replace("\n", "\\n") + "\""
      "androidx.compose.ui.graphics.Color" -> (value as Long).let { packed ->
        if ((packed and 0x3FL) != 0L) null else "dev.keliver.compose.ui.graphics.Color(0x${((packed ushr 32) and 0xFFFFFFFFL).toString(16).uppercase().padStart(8, '0')})"
      }
      "androidx.compose.foundation.layout.PaddingValues" -> paddingLiteral(value)
      "androidx.compose.ui.unit.TextUnit" -> textUnitLiteral(value as Long)
      // `1900..2100`, as its own `toString` writes it (the class is another loader's).
      "kotlin.ranges.IntRange" -> "$value"
      // Behaviour, not data: only the one that answers yes to everything has a guest copy (SelectableDates.kt).
      "androidx.compose.material3.SelectableDates" ->
        "dev.keliver.compose.material3.AllSelectableDates".takeIf { mirror && value.javaClass.name.startsWith("androidx.compose.material3.DatePickerDefaults\$AllDates") }
      else -> null
    } ?: return null
    // The mirrors have Compose's constructors, so the host's literal is the same text in Compose's packages.
    return if (mirror) written else written.replace("dev.keliver.compose.", "androidx.compose.")
  }

  private fun textUnitLiteral(packed: Long): String? = Companion.textUnitLiteral(packed)

  private fun paddingLiteral(value: Any): String? {
    val ltr = loader.loadClass("androidx.compose.ui.unit.LayoutDirection").getField("Ltr").get(null)
    fun call(prefix: String, vararg args: Any): Float? =
      value.javaClass.methods.firstOrNull { it.name == prefix || it.name.startsWith("$prefix-") }
        ?.also { it.isAccessible = true }?.invoke(value, *args) as Float?
    val start = call("calculateLeftPadding", ltr) ?: return null
    val top = call("calculateTopPadding") ?: return null
    val end = call("calculateRightPadding", ltr) ?: return null
    val bottom = call("calculateBottomPadding") ?: return null
    fun dp(v: Float) = "dev.keliver.compose.ui.unit.Dp(${fmt(v)}f)"
    return "dev.keliver.compose.foundation.layout.PaddingValues(start = ${dp(start)}, top = ${dp(top)}, end = ${dp(end)}, bottom = ${dp(bottom)})"
  }

  private fun fmt(f: Float): String = if (f == f.toInt().toFloat()) f.toInt().toString() else f.toString()

  companion object {
    /**
     * rv-417 M2: a swept constant [found] under Compose's `@Deprecated` [dep], as a function's is followed: HIDDEN is null (not
     * mirrored: a guest cannot name it in Compose either), ERROR an error stub with Compose's message, WARNING carried on the
     * guest's constant, none unchanged.
     */
    internal fun applyDeprecation(dep: PropertyDeprecation?, ownerFq: String, name: String, found: Member?): Member? = when (dep?.level) {
      "HIDDEN" -> null
      "ERROR" -> Member.Unsupported(ownerFq, name, "Compose: ${dep.message ?: "deprecated"}")
      "WARNING" -> when (found) {
        is Member.Snapshot -> found.copy(deprecated = dep)
        is Member.Reference -> found.copy(deprecated = dep)
        else -> found
      }
      else -> found
    }

    /** [describeRest]'s reason. */
    private const val REST = "the host makes it, by its name, and the generated API does not name it yet."

    /** rv-417 L2: why a `const val` a parameter's default names is not read (design §39). */
    const val DEFERRED = "deferred: a `const val` is read only by the constant sweep; as a parameter's default it would make that parameter travel (a wire property, a lock line of its own)"

    /** Compose packs a `TextUnit` as the type in bits 32.. and the float's bits below (the guest's mirror packs it the same way). */
    internal fun textUnitLiteral(packed: Long): String? {
      val value = Float.fromBits((packed and 0xFFFFFFFFL).toInt())
      val text = if (value == value.toInt().toFloat()) value.toInt().toString() else value.toString()
      return when (val type = ((packed ushr 32) and 0xFFL).toInt()) {
        0 -> "dev.keliver.compose.ui.unit.TextUnit.Unspecified"
        1, 2 -> "dev.keliver.compose.ui.unit.TextUnit(${text}f, dev.keliver.compose.ui.unit.TextUnitType.${if (type == 1) "Sp" else "Em"})"
        else -> null
      }
    }

    /**
     * The overloads a factory mirrors: not hidden, and a deprecated one only when a non-deprecated overload
     * returns the same type (a type only a deprecated overload returns, `ChipBorder`, is not mirrored).
     */
    internal fun <T> visibleOverloads(all: List<T>, hidden: (T) -> Boolean, deprecated: (T) -> Boolean, returns: (T) -> String): List<T> {
      val modern = all.filter { !hidden(it) && !deprecated(it) }.map(returns).toSet()
      return all.filter { !hidden(it) && !(deprecated(it) && modern.isNotEmpty() && returns(it) !in modern) }
    }

    /** The arguments of the call whose `(` is just before [open] in [expr]: how many are positional, and the named ones. */
    internal fun callArguments(expr: String, open: Int): Pair<Int, Set<String>> {
      var depth = 1
      var i = open
      val parts = mutableListOf<StringBuilder>(StringBuilder())
      while (i < expr.length && depth > 0) {
        val c = expr[i]
        when {
          c == '(' || c == '[' || c == '{' -> {
            depth++
            parts.last().append(c)
          }
          c == ')' || c == ']' || c == '}' -> {
            depth--
            if (depth > 0) parts.last().append(c)
          }
          c == ',' && depth == 1 -> parts += StringBuilder()
          else -> parts.last().append(c)
        }
        i++
      }
      val args = parts.map { it.toString().trim() }.filter { it.isNotEmpty() }
      val named = args.mapNotNull { Regex("""^([A-Za-z_][A-Za-z0-9_]*)\s*=[^=]""").find(it)?.groupValues?.get(1) }.toSet()
      return (args.size - named.size) to named
    }

    /** A design token's value: `NavigationDrawerTokens.ActiveIndicatorColor.value`. */
    private val THEME_TOKEN = Regex("""\b([A-Z][A-Za-z0-9]*Tokens)\.([A-Za-z_]\w*)\.value\b""")

    private val BARE_CALL = Regex("""(?<![.\w])([A-Z][A-Za-z0-9_]*)\s*\(""")

    val DEFAULTS_REF = Regex("""\b([A-Z][A-Za-z0-9]*Defaults)\.([A-Za-z_][A-Za-z0-9_]*)(\s*\()?""")

    /** A capitalised name not after a dot, optionally `.member`, and whether a call follows. */
    private val TOKEN = Regex("""(\.?)\b([A-Z][A-Za-z0-9_]*)(?:\.([A-Za-z_][A-Za-z0-9_]*))?\b(\s*\()?""")

    /** Types a reference can stand for: their mirrors carry a name the host resolves. */
    val REFERENCE_TYPES = setOf("androidx.compose.ui.graphics.Color", "androidx.compose.ui.graphics.Shape")

    /** Hand-written value mirrors (keliver-compose-values) a constant's type can be: they exist, but no default is written as one. */
    val HAND_MIRRORED_VALUES = setOf(
      "androidx.compose.ui.graphics.PathFillType",
      "androidx.compose.ui.graphics.StrokeCap",
      "androidx.compose.ui.graphics.StrokeJoin",
      "androidx.compose.ui.graphics.TileMode",
      "androidx.compose.ui.graphics.Brush",
      "androidx.compose.ui.graphics.Shadow",
      "androidx.compose.ui.unit.DpOffset",
      "androidx.compose.ui.unit.DpSize",
    )

    /** Types a snapshot can be written as. */
    val SNAPSHOT_TYPES = setOf(
      "androidx.compose.ui.unit.Dp",
      "kotlin.Float",
      "kotlin.Int",
      "kotlin.Boolean",
      "androidx.compose.ui.graphics.Color",
      "androidx.compose.foundation.layout.PaddingValues",
      "androidx.compose.ui.unit.TextUnit",
      "kotlin.String",
      "kotlin.ranges.IntRange",
      "androidx.compose.material3.SelectableDates",
    )
  }
}

/** `androidx.compose.material3.ButtonDefaults` → its JVM binary name (nested classes joined by `$`). */
fun binaryName(fq: String): String {
  val pkg = packageOf(fq)
  return "$pkg." + fq.removePrefix("$pkg.").replace('.', '$')
}
