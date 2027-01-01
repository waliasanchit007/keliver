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
@file:OptIn(CoreEnvironmentDeprecation::class)

package dev.keliver.compose.generator

import java.io.File
import org.jetbrains.kotlin.CoreEnvironmentDeprecation
import org.jetbrains.kotlin.cli.create
import org.jetbrains.kotlin.cli.jvm.compiler.EnvironmentConfigFiles
import org.jetbrains.kotlin.cli.jvm.compiler.KotlinCoreEnvironment
import org.jetbrains.kotlin.com.intellij.openapi.util.Disposer
import org.jetbrains.kotlin.config.CompilerConfiguration
import org.jetbrains.kotlin.lexer.KtTokens
import org.jetbrains.kotlin.psi.KtCallableDeclaration
import org.jetbrains.kotlin.psi.KtClass
import org.jetbrains.kotlin.psi.KtClassOrObject
import org.jetbrains.kotlin.psi.KtDeclaration
import org.jetbrains.kotlin.psi.KtEnumEntry
import org.jetbrains.kotlin.psi.KtFile
import org.jetbrains.kotlin.psi.KtModifierListOwner
import org.jetbrains.kotlin.psi.KtNamedFunction
import org.jetbrains.kotlin.psi.KtObjectDeclaration
import org.jetbrains.kotlin.psi.KtParameter
import org.jetbrains.kotlin.psi.KtProperty
import org.jetbrains.kotlin.psi.KtPsiFactory

/*
 * The "State objects" section of a group's page, and the constants of the value mirrors: read from the guest libraries' own
 * sources, so a new member is on the page at the next generation and a member list is never written by hand.
 */

/** A public class, interface or object of the guest libraries. */
class GuestType(val pkg: String, val name: String, val node: KtClassOrObject)

/** A public top-level function or property of the guest libraries. */
class GuestTop(val pkg: String, val node: KtDeclaration)

/** The public declarations under some source roots, by simple name. */
class GuestApi(val types: Map<String, GuestType>, val tops: List<GuestTop>) {
  companion object {
    val empty = GuestApi(emptyMap(), emptyList())
  }
}

private val parser: KtPsiFactory by lazy {
  val env = KotlinCoreEnvironment.createForProduction(
    Disposer.newDisposable(),
    CompilerConfiguration.create(),
    EnvironmentConfigFiles.JVM_CONFIG_FILES,
  )
  KtPsiFactory(env.project)
}

internal fun readGuestApi(roots: List<File>): GuestApi {
  if (roots.isEmpty()) return GuestApi.empty
  val types = sortedMapOf<String, GuestType>()
  val tops = mutableListOf<GuestTop>()
  val files = roots.flatMap { root -> root.walkTopDown().filter { it.isFile && it.name.endsWith(".kt") }.sortedBy { it.invariantSeparatorsPath }.toList() }
  for (f in files) {
    val file = parser.createFile(f.name, f.readText().replace("\r\n", "\n"))
    val pkg = file.packageFqName.asString()
    for (d in file.declarations) {
      if (!d.isForScreens()) continue
      if (d is KtClassOrObject) {
        val name = d.name ?: continue
        // Two packages with one name: the shortest package is Compose's main one.
        val old = types[name]
        if (old == null || pkg.length < old.pkg.length) types[name] = GuestType(pkg, name, d)
      } else {
        tops += GuestTop(pkg, d)
      }
    }
  }
  return GuestApi(types, tops)
}

/** Public, not an error stub or deprecated, and not the generated API's own. */
private fun KtModifierListOwner.isForScreens(): Boolean {
  if (hasModifier(KtTokens.PRIVATE_KEYWORD) || hasModifier(KtTokens.INTERNAL_KEYWORD) || hasModifier(KtTokens.PROTECTED_KEYWORD)) return false
  return annotationEntries.none {
    val name = it.shortName?.asString()
    name == "Deprecated" || name == "RedwoodCodegenApi" || name == "KeliverGeneratedApi" || name == "KeliverErrorStub" || name == "InternalCallApi"
  }
}

/** Types of the wire: a declaration whose signature names one is not for a screen (`remote`, `wire`, `onHostReport`). */
private val wireType = Regex("""\b(?:Remote(?:Object|Report)\w*|\w+Wire|CallRecord)\b""")

private fun shortTypes(text: String): String = text.replace(Regex("\\s+"), " ")
  .replace(Regex("""\b(?:[a-z_][A-Za-z0-9_]*\.)+(?=[A-Z])"""), "")

private fun typeName(text: String?): String? = text?.let { shortTypes(it).substringBefore('<').removeSuffix("?") }

private fun parameters(list: List<KtParameter>): String = list.joinToString(", ") { p ->
  val vararg = if (p.isVarArg) "vararg " else ""
  val default = p.defaultValue?.text?.let { " = " + shortTypes(it).let { d -> if (d.length > 40) "…" else d } }.orEmpty()
  "$vararg${p.name}: ${shortTypes(p.typeReference?.text.orEmpty())}$default"
}

/** One member line's text, or null when it is plumbing or an `Any` override. */
private fun memberLine(d: KtDeclaration, receiverShown: String = ""): String? {
  if (d !is KtModifierListOwner || !d.isForScreens()) return null
  // A member extension keeps its receiver (`Density`'s `Dp.toPx()`); a top-level one is listed under its receiver, without it.
  val own = (d as? KtCallableDeclaration)?.receiverTypeReference?.text
    ?.takeIf { d.parent !is KtFile }?.let { shortTypes(it) + "." }.orEmpty()
  val receiver = receiverShown + own
  return when (d) {
    is KtNamedFunction -> {
      val name = d.name ?: return null
      if (name in setOf("equals", "hashCode", "toString")) return null
      val params = parameters(d.valueParameters)
      val result = d.typeReference?.text?.let(::shortTypes)?.takeIf { it != "Unit" }
      if (wireType.containsMatchIn(params) || (result != null && wireType.containsMatchIn(result))) return null
      val suspend = if (d.hasModifier(KtTokens.SUSPEND_KEYWORD)) "suspend " else ""
      "$suspend$receiver$name($params)" + result?.let { ": $it" }.orEmpty()
    }

    is KtProperty -> {
      val name = d.name ?: return null
      val type = d.typeReference?.text?.let(::shortTypes)
      if (name == "remote" || name == "wire" || (type != null && wireType.containsMatchIn(type))) return null
      val setter = d.setter
      val settable = d.isVar &&
        (setter == null || !(setter.hasModifier(KtTokens.PRIVATE_KEYWORD) || setter.hasModifier(KtTokens.INTERNAL_KEYWORD)))
      (if (settable) "var " else "") + receiver + name + type?.let { ": $it" }.orEmpty()
    }

    else -> null
  }
}

/** A property of the primary constructor (`class ScrollState(public val initial: Int)`). */
private fun constructorProperties(type: KtClassOrObject): List<String> = type.primaryConstructorParameters
  .filter { it.hasValOrVar() && it.isForScreens() }
  .mapNotNull { p ->
    val t = shortTypes(p.typeReference?.text.orEmpty())
    if (p.name == "remote" || p.name == "wire" || wireType.containsMatchIn(t)) null else (if (p.isMutable) "var " else "") + "${p.name}: $t"
  }

private fun superTypes(api: GuestApi, type: GuestType): List<GuestType> = type.node.superTypeListEntries
  .mapNotNull { e -> typeName(e.typeReference?.text)?.let(api.types::get) }
  .flatMap { listOf(it) + superTypes(api, it) }

/** The names a page calls a state: what a widget or modifier takes that is one of these is documented. */
private val stateName = Regex("""\w*(?:State|Requester|ScrollBehavior)""")

/** The state types [g] takes: its widgets', modifiers' and hand-written functions' parameter types, and the configured ones. */
internal fun takenStates(g: LlmsGroup): List<String> {
  val fromEditor = g.editor?.let { it.objectsAt("widgets") + it.objectsAt("modifiers") }.orEmpty()
    .flatMap { it.objectsAt("params") }
    .filter { it.textAt("kind") != "unsupported" }
    .mapNotNull { it.textAt("type")?.substringBefore('<')?.removeSuffix("?")?.substringAfterLast('.') }
  val fromHandWritten = g.handWritten.flatMap { h -> Regex(""":\s*([A-Z]\w*)""").findAll(h.signature).map { it.groupValues[1] }.toList() }
  return ((fromEditor + fromHandWritten).filter { stateName.matches(it) } + g.stateTypes).distinct().sorted()
}

/** What one state type's block says: how to make it, its members, and the enums they name. */
private class StateBlock(val type: GuestType, val makers: List<String>, val members: List<String>, val named: Set<String>)

/** The import of a call that is not the state's constructor: the block's heading names only the state's own. */
private fun importNote(pkg: String, name: String): String = " (`import $pkg.$name`)"

private fun stateBlock(api: GuestApi, type: GuestType): StateBlock {
  val makers = mutableListOf<String>()
  val node = type.node
  // Constructors a screen may call: `SnackbarHostState()`, `FocusRequester()`.
  if (node is KtClass && !node.isInterface() && !node.isEnum()) {
    val primary = node.primaryConstructor
    val constructors = listOfNotNull(primary).map { it to it.valueParameters } + node.secondaryConstructors.map { it to it.valueParameters }
    for ((c, params) in constructors) {
      val text = parameters(params)
      if (c.isForScreens() && !wireType.containsMatchIn(text)) makers += "`${type.name}($text)`"
    }
    if (primary == null && node.secondaryConstructors.isEmpty()) makers += "`${type.name}()`"
  }
  for (top in api.tops) {
    val fn = top.node as? KtNamedFunction ?: continue
    if (fn.receiverTypeReference != null || fn.name?.startsWith("remember") != true || typeName(fn.typeReference?.text) != type.name) continue
    // `droppedArguments`: what the factory's KDoc says it does not take.
    val without = Regex("Without (Compose's `.*)\\.").findAll(fn.docComment?.text.orEmpty()).joinToString("") { "$WITHOUT ${it.groupValues[1]})" }
    makers += "`${fn.name}(${parameters(fn.valueParameters)})`" + importNote(top.pkg, fn.name!!) + without
  }
  // `LocalFocusManager.current`.
  for (holder in api.types.values) {
    if (holder.node !is KtObjectDeclaration) continue
    val current = holder.node.declarations.filterIsInstance<KtProperty>().firstOrNull { it.name == "current" && typeName(it.typeReference?.text) == type.name }
    if (current != null) makers += "`${holder.name}.current`" + importNote(holder.pkg, holder.name)
    // `TopAppBarDefaults.pinnedScrollBehavior()`, declared by the object or by an interface it implements.
    for (t in listOf(holder) + superTypes(api, holder)) {
      for (fn in t.node.declarations.filterIsInstance<KtNamedFunction>()) {
        // Not an operator: `FocusRequesterFactory.component1()` is there for destructuring.
        if (!fn.isForScreens() || fn.hasModifier(KtTokens.OPERATOR_KEYWORD) || typeName(fn.typeReference?.text) != type.name) continue
        val text = parameters(fn.valueParameters)
        if (wireType.containsMatchIn(text)) continue
        makers += "`${holder.name}.${fn.name}($text)`" + importNote(holder.pkg, holder.name)
      }
    }
  }

  val family = listOf(type) + superTypes(api, type)
  val members = linkedMapOf<String, String>()
  for (t in family) {
    val declared = constructorProperties(t.node) + t.node.declarations.mapNotNull { memberLine(it) }
    // A member an earlier (nearer) type declares wins over its supertype's.
    for (line in declared) members.putIfAbsent(line.removePrefix("var ").removePrefix("suspend ").substringBefore(':').substringBefore(" ="), "`$line`")
  }
  val names = family.map { it.name }.toSet()
  for (top in api.tops) {
    val node2 = top.node
    val receiver = when (node2) {
      is KtNamedFunction -> node2.receiverTypeReference?.text
      is KtProperty -> node2.receiverTypeReference?.text
      else -> null
    }
    if (typeName(receiver) !in names) continue
    val line = memberLine(node2) ?: continue
    val name = (node2 as org.jetbrains.kotlin.psi.KtNamedDeclaration).name!!
    members.putIfAbsent("extension $line", "`$line`" + importNote(top.pkg, name))
  }
  val all = makers + members.values
  val named = all.flatMap { line -> Regex("""\b[A-Z]\w*""").findAll(line.substringBefore(" (`import").substringBefore(WITHOUT)).map { it.value }.toList() }.toSet()
  return StateBlock(type, makers.distinct().sorted(), members.values.sorted(), named)
}

private const val WITHOUT = " (without"

private fun isEnum(t: GuestType) = (t.node as? KtClass)?.isEnum() == true

private fun enumEntries(t: GuestType) = t.node.declarations.filterIsInstance<KtEnumEntry>().mapNotNull { it.name }

/**
 * The state types each group's page documents, in the groups' order: a type an earlier page has is not repeated, and a state a
 * documented one holds (`BottomSheetScaffoldState.bottomSheetState`) is documented with it. A widget that takes a state no guest
 * library declares fails the generation.
 */
internal fun stateSections(input: LlmsInput): Map<String, String> {
  val api = input.guestApi
  if (api.types.isEmpty()) return emptyMap()
  val done = mutableSetOf<String>()
  val doneEnums = mutableSetOf<String>()
  val out = mutableMapOf<String, String>()
  for (g in input.groups) {
    val queue = ArrayDeque(takenStates(g))
    val blocks = mutableListOf<StateBlock>()
    val enums = sortedSetOf<String>()
    while (queue.isNotEmpty()) {
      val name = queue.removeFirst()
      val type = requireNotNull(api.types[name]) {
        "${g.name}: a widget takes a `$name`, which no source root of llms.json's `stateSources` declares"
      }
      if (isEnum(type)) {
        enums += name
        continue
      }
      if (!done.add(name)) continue
      val block = stateBlock(api, type)
      blocks += block
      for (other in block.named.sorted()) {
        val t = api.types[other] ?: continue
        if (isEnum(t) || ownConstants(t).isNotEmpty()) {
          enums += other
        } else if (stateName.matches(other) && other !in done) {
          queue += other
        }
      }
    }
    val absent = g.stateNotes.keys - blocks.map { it.type.name }.toSet()
    require(absent.isEmpty()) { "${g.name}: llms.json's `stateNotes` names types its page does not document: $absent" }
    enums.removeAll(doneEnums)
    doneEnums += enums
    if (blocks.isEmpty() && enums.isEmpty()) continue
    out[g.name] = buildString {
      append("## State objects\n\n")
      append("Make one with a call listed under it (a `remember…` function is composable; keep a constructor's result in `remember { … }`). ")
      append("A `suspend` member runs in a coroutine: `val scope = rememberCoroutineScope()` (`import androidx.compose.runtime.rememberCoroutineScope`), ")
      append("then `scope.launch { … }` (`import kotlinx.coroutines.launch`), or call it in a `LaunchedEffect`.\n\n")
      for (b in blocks.sortedBy { it.type.name }) {
        append("### `").append(b.type.name).append("`: `import ").append(b.type.pkg).append('.').append(b.type.name).append("`\n\n")
        if (b.makers.isNotEmpty()) append("- Make: ").append(b.makers.joinToString("; ")).append('\n')
        b.members.forEach { append("- ").append(it).append('\n') }
        g.stateNotes[b.type.name]?.let { append("- Note: ").append(it).append('\n') }
        append('\n')
      }
      if (enums.isNotEmpty()) {
        append("### Their enums and constants\n\n")
        for (name in enums) {
          val t = api.types.getValue(name)
          append("- `${t.pkg}.$name`: ").append(enumEntries(t).ifEmpty { ownConstants(t) }.joinToString(", ") { "`$it`" }).append('\n')
        }
        append('\n')
      }
    }
  }
  return out
}

/**
 * What a screen writes after a mirror's name: its enum entries, its companion's values and factories of the type, and the classes
 * it nests that are one (`GridCells.Fixed(count: Int)`); for an object, its members; for a name in [propertiesOf], its
 * properties (`Typography`, `ColorScheme`). Null when there is nothing to list.
 */
internal fun constantsOf(api: GuestApi, pkg: String, name: String, propertiesOf: Set<String>): String? {
  val type = api.types[name]?.takeIf { it.pkg == pkg } ?: return null
  val node = type.node
  if (name in propertiesOf) {
    val properties = node.primaryConstructorParameters.filter { it.hasValOrVar() && it.isForScreens() }.mapNotNull { it.name } +
      node.declarations.filterIsInstance<KtProperty>().filter { it.isForScreens() }.mapNotNull { it.name }
    return properties.joinToString(", ").takeIf { it.isNotEmpty() }
  }
  if (name.endsWith("Defaults") || name.endsWith("WireCheck")) return null
  val out = mutableListOf<String>()
  out += enumEntries(type)
  // The companion's (an object's own) public members, whatever their type: `Alignment.CenterVertically` is an
  // `Alignment.Vertical`. Left out: what only the wire uses (`ExplicitNull`, a call record's factory).
  val holders = node.companionObjects.filter { it.isForScreens() } + listOfNotNull(node as? KtObjectDeclaration)
  for (holder in holders) {
    for (d in holder.declarations) {
      if (d !is KtModifierListOwner || !d.isForScreens()) continue
      when (d) {
        is KtProperty -> d.name?.takeIf { it != "ExplicitNull" }?.let { out += it }
        is KtNamedFunction -> {
          val plumbing = d.name in setOf("equals", "hashCode", "toString") || d.valueParameters.any { "DefaultsCall" in it.typeReference?.text.orEmpty() }
          if (!plumbing) out += "${d.name}(${d.valueParameters.joinToString(", ") { it.name.orEmpty() }})"
        }
      }
    }
  }
  // Nested: the objects and classes of a sealed type (`PageSize.Fill`, `GridCells.Fixed`), and an object's objects (`Icons.Filled`).
  for (nested in node.declarations.filterIsInstance<KtClassOrObject>()) {
    if (!nested.isForScreens() || (nested as? KtObjectDeclaration)?.isCompanion() == true) continue
    val isOne = nested.superTypeListEntries.any { typeName(it.typeReference?.text) == name }
    if (nested is KtObjectDeclaration && (isOne || node is KtObjectDeclaration)) {
      nested.name?.let { out += it }
    } else if (nested is KtClass && isOne) {
      out += "${nested.name}(${parameters(nested.primaryConstructorParameters)})"
    } else if (nested is KtClass) {
      // A part the type is built from, with its own constants (`LineHeightStyle.Trim.Both`).
      out += nested.companionObjects.flatMap { it.declarations }.filterIsInstance<KtProperty>()
        .filter { it.isForScreens() && typeName(it.typeReference?.text) == nested.name }
        .mapNotNull { p -> p.name?.let { "${nested.name}.$it" } }
    }
  }
  return out.distinct().joinToString(", ").takeIf { it.isNotEmpty() }
}

/** Longer lists (`TextStyle`, `darkColorScheme`) are Compose's own, every one optional: they would be most of the page. */
private const val MAX_FORM_PARAMETERS = 6

private fun form(name: String, parameters: List<KtParameter>): String? {
  if (parameters.size > MAX_FORM_PARAMETERS) return null
  val text = parameters(parameters)
  // `DefaultsCall` is how a `*Defaults` call travels: those values are made by the factories the widget pages list.
  if (wireType.containsMatchIn(text) || "DefaultsCall" in text) return null
  return "`$name($text)`"
}

/** A constructor names its class's own nested types bare; a screen writes them with their owner. */
private fun qualifyNested(type: KtClass, form: String): String = type.declarations.filterIsInstance<KtClassOrObject>()
  .mapNotNull { it.name }
  .fold(form) { text, nested -> text.replace(Regex("""(?<![\w.])$nested(?![\w.])"""), "${type.name}.$nested") }

/**
 * How a screen makes a mirror, or what a class of its own would implement: the public constructors of a concrete class and the
 * functions with the type's name (`ColorPainter(color: Color)`, the three `PaddingValues(…)`), and the members of an interface
 * that is not sealed (`SelectableDates`). A state has its own block on a widget's page. Null when there is nothing to list.
 */
internal fun formsOf(api: GuestApi, pkg: String, name: String): String? {
  // A lowercase name is a function (`tween`), not a type to construct.
  if (stateName.matches(name) || !name.first().isUpperCase()) return null
  val node = api.types[name]?.takeIf { it.pkg == pkg }?.node as? KtClass
  val forms = mutableListOf<String>()
  val concrete = node != null && !node.isInterface() && !node.isEnum() && !node.isAnnotation() && !node.isSealed() &&
    !node.hasModifier(KtTokens.ABSTRACT_KEYWORD)
  if (node != null && concrete) {
    for (c in listOfNotNull(node.primaryConstructor) + node.secondaryConstructors) {
      if (c.isForScreens() && c.valueParameters.isNotEmpty()) form(name, c.valueParameters)?.let { forms += qualifyNested(node, it) }
    }
  }
  for (top in api.tops) {
    val fn = top.node as? KtNamedFunction ?: continue
    if (top.pkg != pkg || fn.name != name || fn.receiverTypeReference != null) continue
    form(name, fn.valueParameters)?.let(forms::add)
  }
  val make = if (forms.isEmpty()) null else "Make: " + forms.distinct().joinToString("; ")
  if (node == null || !node.isInterface() || node.isSealed()) return make
  // An interface with a function that makes one (`Density`) has both.
  val members = node.declarations.mapNotNull { memberLine(it) }.distinct()
  return listOfNotNull(make, if (members.isEmpty()) null else "Members: " + members.joinToString("; ") { "`$it`" }).joinToString(". ").ifEmpty { null }
}

/** The constants of a type that has no public constructor, so that they are how a screen gets one (`FocusDirection.Next`). */
private fun ownConstants(t: GuestType): List<String> {
  val node = t.node as? KtClass ?: return emptyList()
  if (node.primaryConstructor?.hasModifier(KtTokens.INTERNAL_KEYWORD) != true) return emptyList()
  return node.companionObjects.flatMap { it.declarations }.filterIsInstance<KtProperty>()
    .filter { it.isForScreens() && typeName(it.typeReference?.text) == t.name }
    .mapNotNull { it.name }
}
