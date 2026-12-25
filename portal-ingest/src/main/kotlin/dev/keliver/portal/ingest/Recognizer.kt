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
package dev.keliver.portal.ingest

import dev.keliver.portal.COMPONENT_FORWARDS_MODIFIER_PROP
import dev.keliver.portal.ComponentEventSpec
import dev.keliver.portal.ComponentRegistry
import dev.keliver.portal.ComponentSlotSpec
import dev.keliver.portal.ComponentSpec
import dev.keliver.portal.Cond
import dev.keliver.portal.ELSE_TYPE
import dev.keliver.portal.EmptyComponentRegistry
import dev.keliver.portal.LegacyCatalog
import dev.keliver.portal.PropKind
import dev.keliver.portal.PropSpec
import dev.keliver.portal.RESERVED_COMPONENT_NAMES
import dev.keliver.portal.SLOT_PARAM_PROP_PREFIX
import dev.keliver.portal.WidgetNode
import dev.keliver.portal.document.Contract
import dev.keliver.portal.document.DocNode
import dev.keliver.portal.document.Handle
import dev.keliver.portal.document.PropValue
import dev.keliver.portal.document.UiDocument
import dev.keliver.portal.document.toConditional
import dev.keliver.portal.document.toWidgetTree
import dev.keliver.portal.isColorParamName
import dev.keliver.portal.isModifierType
import dev.keliver.portal.listElementType
import dev.keliver.portal.listKindOf
import dev.keliver.portal.marginProps
import dev.keliver.portal.propSourceType
import dev.keliver.portal.tokenFits
import dev.keliver.portal.widgetSpec
import org.jetbrains.kotlin.psi.KtBlockExpression
import org.jetbrains.kotlin.psi.KtCallExpression
import org.jetbrains.kotlin.psi.KtClass
import org.jetbrains.kotlin.psi.KtDestructuringDeclaration
import org.jetbrains.kotlin.psi.KtDotQualifiedExpression
import org.jetbrains.kotlin.psi.KtExpression
import org.jetbrains.kotlin.psi.KtFile
import org.jetbrains.kotlin.psi.KtFunctionType
import org.jetbrains.kotlin.psi.KtIfExpression
import org.jetbrains.kotlin.psi.KtLambdaArgument
import org.jetbrains.kotlin.psi.KtLambdaExpression
import org.jetbrains.kotlin.psi.KtNamedFunction
import org.jetbrains.kotlin.psi.KtNullableType
import org.jetbrains.kotlin.psi.KtParenthesizedExpression
import org.jetbrains.kotlin.psi.KtProperty
import org.jetbrains.kotlin.psi.psiUtil.collectDescendantsOfType

/**
 * The Portal Compose recognizer (design §3/§5): turns a screen .kt into a
 * parsed DocNode tree (TEMP handles — the Reconciler maps them onto the live
 * document) + the Contract from the sibling Bindings interface.
 * INVARIANT: anything outside the grammar lands in RawCode VERBATIM.
 */
data class Recognized(
  val root: DocNode.Widget,
  val contract: Contract,
  /** null when the file has no recognizable screen function. */
  val screenName: String?,
  /** M4: temp-handle -> the PSI expression it came from (write-back targeting). Transient. */
  val psiByHandle: Map<Long, KtExpression> = emptyMap(),
  /** M4: the KtFile the PSI refs belong to — mutate then read [KtFile.getText]. Transient. */
  val file: KtFile? = null,
  /** M4: the screen function's Bindings interface, if present, for contract write-back. */
  val bindingsInterface: KtClass? = null,
  /** K2: design-token resolution in this file (shadowing honoured), for write-back. Transient. */
  internal val tokenLookup: TokenLookup? = null,
  /** K3: condition reading in this file's screen context, for write-back. Transient. */
  internal val condParser: CondParser? = null,
  /** The screen function's bindings parameter (`b` by convention) — write-back spells a new condition with it. */
  internal val bindingsParam: String? = null,
  /** Why each RawCode node is not grammar, in source order — the screen's diagnostics. */
  val rawReasons: List<String> = emptyList(),
  internal val rawReasonByHandle: Map<Long, String> = emptyMap(),
  /** NF5 B2: the screen takes a kind's nullable route (`route: A?`): write-back reads and spells a field null-safely. */
  internal val nullableRoute: Boolean = false,
  /** NF5 B4c: what the editor tells the author about code it read fine (not an error, not RawCode): a marker that does nothing. */
  val notes: List<String> = emptyList(),
)

/** NF5 B4c: a `.revealsPrepared(…)` on a widget with no click does nothing: said as a note, the code is still read. */
internal fun revealsPreparedNotes(root: DocNode): List<String> {
  fun walk(n: DocNode): List<String> = when (n) {
    is DocNode.RawCode -> emptyList()
    is DocNode.Widget -> {
      val marked = n.modifiers.keys.any { it.substringAfter(':').startsWith("${HandModifiers.REVEALS_PREPARED}#") && '.' !in it }
      val clicks = n.props.containsKey("onClick") ||
        n.modifiers.keys.any { k -> k.substringAfter(':').let { it.startsWith("clickable#") || it.startsWith("combinedClickable#") } && '.' !in k }
      val here = if (marked && !clicks) {
        listOf("`.revealsPrepared(…)` on `${n.type.substringAfterLast('.').substringBefore('#')}` does nothing: this widget has no click")
      } else {
        emptyList()
      }
      here + n.children.flatMap(::walk)
    }
  }
  return walk(root)
}

/**
 * Name-resolution context for a body. Screens resolve `b.field`/`b.action()`;
 * component definitions resolve bare parameter names (`title` -> Bind,
 * `onClick` -> Action). Shared by both recognition modes.
 */
internal sealed interface NameCtx {
  data class Screen(
    val bindingsParam: String?,
    /** K4: each field the screen's Bindings interface declares → its declared type text. */
    val fieldTypes: Map<String, String> = emptyMap(),
    /**
     * K4: the type of a field [fieldTypes] does not list — null (an undeclared
     * field; contract write-back adds it) when the interface is read whole,
     * [UNKNOWN_TYPE] when it is not in the file or inherits from elsewhere.
     */
    val undeclared: String? = null,
    /**
     * K4: why a field [fieldTypes] does not list has a type that cannot be read
     * (no Bindings parameter, its interface not in the file or extending one
     * declared elsewhere) — a diagnostic, and the contract's
     * `unlistedFieldsUnknown`. Null = the interface is read whole.
     */
    val unknownWhy: String? = null,
    /**
     * NF5 B2: the screen takes a kind's route, `route: Route.Detail?` (null is the shell): [bindingsParam] names it,
     * and it is read null-safely — `route?.id`, `route?.title ?: ""` — and tested `route == null` / `route != null`.
     */
    val nullableRoute: Boolean = false,
  ) : NameCtx
  data class Component(
    val valueParams: Set<String>,
    val eventParams: Set<String>,
    val slotParams: Set<String>,
    /** K3: parameters whose declared type is nullable (a `== null` / `!= null` condition reads them). */
    val nullableParams: Set<String> = emptySet(),
    /**
     * K5: the signature declares `modifier: Modifier`, so the body's root may
     * forward it (`Column(modifier = modifier)`), as a component built to take
     * a caller's modifiers does.
     */
    val modifierParam: Boolean = false,
    /** K4: each parameter → its declared type text (a template reads only some types). */
    val paramTypes: Map<String, String> = emptyMap(),
  ) : NameCtx
}

/** C1: a recognized component definition — its signature spec + body tree. */
data class RecognizedComponent(
  val spec: ComponentSpec,
  val root: DocNode.Widget?,
  val functionName: String,
  val psiByHandle: Map<Long, KtExpression> = emptyMap(),
  val file: KtFile? = null,
  /** E14: the file's tokens and conditions as the body reads them — for [Recognizer.recognize] `asComponent`. */
  internal val tokenLookup: TokenLookup? = null,
  internal val condParser: CondParser? = null,
  internal val rawReasons: List<String> = emptyList(),
  internal val rawReasonByHandle: Map<Long, String> = emptyMap(),
)

object Recognizer {
  /**
   * Recognize a SCREEN. [components] lets calls to known project components
   * (e.g. `MenuRow(...)`) become Widget nodes instead of RawCode; default empty
   * keeps every existing caller primitive-only. [tokens] (K2) lets references
   * to the app's design-token constants (`C.Ink`) be values instead of RawCode.
   */
  fun recognize(
    fileName: String,
    source: String,
    components: ComponentRegistry = EmptyComponentRegistry,
    tokens: TokenTable = TokenTable.EMPTY,
    /** E14: read the file's component (its first `@Composable`) as a document, not a screen ([componentDocument]). */
    asComponent: Boolean = false,
  ): Recognized? {
    if (asComponent) return componentDocument(fileName, source, components, tokens)
    val file = PsiEnv.parse(fileName, LineEndings.toLf(source))
    val fn = screenFunction(file) ?: return null
    val bindingsParam = fn.valueParameters.firstOrNull()?.name // "b" by convention
    val body = fn.bodyExpression as? KtBlockExpression ?: return null
    val lookup = tokens.lookupFor(file, fileName, TokenTable.shadowedNames(fn))
    // K4: the contract is the interface the screen TAKES — its parameter's type as
    // Kotlin reads it (through a same-file typealias, past an annotation or `?`, into a
    // nested declaration; [screenBindings]) — never another one the file declares first.
    val target = screenBindings(fn, file)
    val ifaceClass = target.iface
    // A template reads a field only of a type it can read — in that interface, with
    // its same-file supertypes; a field it does not list is unknown when the interface
    // is not here or extends one declared elsewhere ([unknownWhy] says which).
    val decls = typeDecls(file)
    val ifaceTypes = ifaceClass?.let { memberTypes(it, decls) }
    val unknownWhy = unlistedFieldsWhy(target, ifaceTypes)
    // NF5 B2: route mode is a kind's, and only a kind's: a kind declared in this file calls this function and passes the route
    // whole (`{ route -> F(route) }`), and F's first parameter is declared nullable (`A?`, null = the shell). Any other screen,
    // whatever its first parameter, is read as it always was.
    val nullableRoute = ifaceClass == null &&
      fn.valueParameters.firstOrNull()?.typeReference?.typeElement is KtNullableType &&
      KindSyntax.declarations(file).any { it.contentFunction == fn.name && it.passesRouteWhole(fn) }
    val screenCtx = NameCtx.Screen(
      bindingsParam,
      fieldTypes = ifaceTypes?.types.orEmpty(),
      undeclared = if (unknownWhy != null) UNKNOWN_TYPE else null,
      unknownWhy = unknownWhy,
      nullableRoute = nullableRoute,
    )
    val walk = Walker(screenCtx, components, lookup, decls, composeContext(file))
    val root = walk.rootOf(body)
    val contract = ifaceClass?.let { iface ->
      Contract(
        // A property without a declared type is not silently a String: its type is unknown.
        fields = ifaceTypes?.types.orEmpty(),
        actions = iface.declarations.filterIsInstance<KtNamedFunction>().mapNotNull { it.name },
        actionParams = iface.declarations.filterIsInstance<KtNamedFunction>()
          .mapNotNull { f ->
            val p = f.valueParameters.firstOrNull()?.typeReference?.text ?: return@mapNotNull null
            (f.name ?: return@mapNotNull null) to p
          }.toMap(),
        unlistedFieldsUnknown = unknownWhy,
      )
    } ?: Contract(unlistedFieldsUnknown = unknownWhy)

    return Recognized(
      root, contract, fn.name, walk.psiByHandle, file, ifaceClass, lookup,
      // K6: as the walker reads a condition (an equality operand may be a token; a field's declared type decides it).
      CondParser { t ->
        (CondReader(screenCtx, lookup, { f -> if ('.' in f) null else screenCtx.fieldTypes[f] ?: screenCtx.undeclared }).read(t) as? CondRead.Ok)?.cond
      },
      bindingsParam, walk.rawReasons.toList(), walk.rawReasonByHandle.toMap(),
      nullableRoute = nullableRoute,
      notes = revealsPreparedNotes(root),
    )
  }

  /**
   * E14: a component's body as a document the editor edits as it edits a
   * screen's. Its parameters are the contract — value parameters as fields,
   * event parameters as actions — and the body reads them by their bare names
   * (the document's bindings parameter is [COMPONENT_PARAMS]). Null when the
   * body cannot be read (no block body, a signature the portal does not
   * support): such a component is edited in code.
   */
  private fun componentDocument(
    fileName: String,
    source: String,
    components: ComponentRegistry,
    tokens: TokenTable,
  ): Recognized? {
    val rc = recognizeComponent(fileName, source, components, tokens) ?: return null
    val root = rc.root ?: return null
    val spec = rc.spec
    val contract = Contract(
      fields = spec.props.associate { it.name to (spec.paramTypes[it.name] ?: UNKNOWN_TYPE) },
      actions = spec.events.map { it.name },
      actionParams = spec.events.mapNotNull { e -> e.paramType?.let { e.name to it } }.toMap(),
    )
    return Recognized(
      root, contract, rc.functionName, rc.psiByHandle, rc.file, null, rc.tokenLookup, rc.condParser,
      COMPONENT_PARAMS, rc.rawReasons, rc.rawReasonByHandle,
    )
  }

  /**
   * C1: recognize a COMPONENT definition file. Derives the [ComponentSpec] from
   * the @Composable signature (String/Int/Boolean/Double params -> props;
   * `() -> Unit`/`(T) -> Unit` params -> events; literal defaults parsed) and
   * the body tree (params act as binds/actions). A signature-valid component
   * whose body contains unsupported code registers as OPAQUE (still a real
   * device composable). [components] carries already-known components so nested
   * component calls in the body recognize.
   */
  fun recognizeComponent(
    fileName: String,
    source: String,
    components: ComponentRegistry = EmptyComponentRegistry,
    tokens: TokenTable = TokenTable.EMPTY,
  ): RecognizedComponent? = fingerprinted(recognizeComponent(fileName, source, components, tokens, null))

  internal fun recognizeComponentNamed(fileName: String, source: String, functionName: String): RecognizedComponent? =
    fingerprinted(recognizeComponent(fileName, source, EmptyComponentRegistry, TokenTable.EMPTY, functionName))

  /** U83: every spec carries the [ComponentFingerprint] of its definition file (the editor draws a known recipe only for its own). */
  private fun fingerprinted(rc: RecognizedComponent?): RecognizedComponent? {
    val file = rc?.file ?: return rc
    return rc.copy(spec = rc.spec.copy(fingerprint = ComponentFingerprint.of(file)))
  }

  private fun recognizeComponent(
    fileName: String,
    source: String,
    components: ComponentRegistry,
    tokens: TokenTable,
    functionName: String?,
  ): RecognizedComponent? {
    val file = PsiEnv.parse(fileName, LineEndings.toLf(source))
    val pkg = file.packageFqName.asString().takeIf { it.isNotEmpty() }
    val fn = with(KindSyntax) {
      if (functionName == null) {
        file.composables().firstOrNull()
      } else {
        file.declarations.filterIsInstance<KtNamedFunction>().firstOrNull { it.name == functionName && it.isComposable() }
      }
    } ?: return null
    val lookup = tokens.lookupFor(file, fileName, TokenTable.shadowedNames(fn))
    val name = fn.name ?: return null
    // U83: an `@KeliverAppComponent` belongs to the generated line, whose catalog has no legacy widget by this name (a 0.5
    // app's `StyledText` is not the legacy widget `StyledText`): only the document's own reserved names collide with it.
    val appComponent = fn.annotationEntries.any { it.shortName?.asString() == "KeliverAppComponent" }
    if (name in RESERVED_COMPONENT_NAMES || (!appComponent && widgetSpec(name) != null)) {
      return RecognizedComponent(
        ComponentSpec(
          name,
          emptyList(),
          emptyList(),
          emptyMap(),
          diagnostic = "name '$name' collides with a reserved/primitive widget",
          transparent = false,
          packageName = pkg,
        ),
        null,
        name,
        emptyMap(),
        file,
      )
    }

    val props = mutableListOf<PropSpec>()
    val events = mutableListOf<ComponentEventSpec>()
    val paramTypes = LinkedHashMap<String, String>()
    val defaults = LinkedHashMap<String, Any?>()
    val valueParams = LinkedHashSet<String>()
    val eventParams = LinkedHashSet<String>()
    val slots = mutableListOf<ComponentSlotSpec>()
    val optionalSlots = mutableListOf<String>()
    val nullableSlots = mutableListOf<String>()
    val nullableParams = LinkedHashSet<String>()
    for (p in fn.valueParameters) {
      val pName = p.name ?: continue
      val typeRef = p.typeReference
      val typeText = typeRef?.text ?: continue
      paramTypes[pName] = typeText
      // A default that references a design token (`color: Int = C.Ink`) previews as its value.
      p.defaultValue?.let {
        defaults[pName] = (parseLiteral(it.text.trim()) ?: lookup.lookup(it.text)?.value)?.let { l -> litValue(l) }
      }
      // K3: a nullable function type — `(() -> Unit)?` — is an optional event;
      // a nullable content slot is reported, never silently dropped.
      val nullable = typeRef.typeElement is KtNullableType
      if (nullable) nullableParams += pName
      val fnType = typeRef.typeElement as? KtFunctionType
        ?: (typeRef.typeElement as? KtNullableType)?.innerType as? KtFunctionType
      if (fnType != null) {
        if (typeText.contains("@Composable")) {
          when {
            nullable -> nullableSlots += pName
            p.defaultValue == null -> slots += ComponentSlotSpec(pName)
            else -> optionalSlots += pName
          }
          continue
        }
        val ret = fnType.returnTypeReference?.text
        if (ret == "Unit" || ret == null) {
          val argType = fnType.parameters.firstOrNull()?.typeReference?.text
          events += ComponentEventSpec(pName, argType, required = p.defaultValue == null)
          eventParams += pName
        }
        continue
      }
      // E10: an Int parameter named like a colour (`tintArgb`, `borderColor`) is a Color prop.
      val kind = scalarKind(typeText)?.let { if (it == PropKind.Int && isColorParamName(pName)) PropKind.Color else it }
      if (kind != null) {
        props += PropSpec(pName, kind, pName.replaceFirstChar { it.uppercaseChar() })
        valueParams += pName
      }
    }

    if (nullableSlots.isNotEmpty()) {
      return RecognizedComponent(
        ComponentSpec(
          name,
          props,
          events,
          paramTypes,
          defaults = defaults,
          diagnostic = "nullable content slots are not supported (found: ${nullableSlots.joinToString()}): " +
            "declare a required `@Composable () -> Unit` slot, or keep the component opaque",
          transparent = false,
          packageName = pkg,
        ),
        null,
        name,
        emptyMap(),
        file,
      )
    }

    if (optionalSlots.isNotEmpty()) {
      return RecognizedComponent(
        ComponentSpec(
          name,
          props,
          events,
          paramTypes,
          defaults = defaults,
          diagnostic = "optional content slots are not supported (found: ${optionalSlots.joinToString()})",
          transparent = false,
          packageName = pkg,
        ),
        null,
        name,
        emptyMap(),
        file,
      )
    }

    if (slots.size > 1) {
      return RecognizedComponent(
        ComponentSpec(
          name, props, events, paramTypes, slots, defaults,
          diagnostic = "multiple content slots are not supported (found: ${slots.joinToString { it.name }})",
          transparent = false, packageName = pkg,
        ),
        null,
        name,
        emptyMap(),
        file,
      )
    }

    val body = fn.bodyExpression as? KtBlockExpression
    if (body == null) {
      return RecognizedComponent(
        ComponentSpec(
          name, props, events, paramTypes, slots, defaults,
          diagnostic = "component has no block body", transparent = false, packageName = pkg,
        ),
        null,
        name,
        emptyMap(),
        file,
      )
    }
    val acceptsModifier = paramTypes["modifier"]?.let(::isModifierType) == true
    val compose = composeContext(file)
    // ED0: a List parameter is a binding a Repeat iterates (`tags.forEach { ... }`).
    if (compose != null) paramTypes.filter { (n, t) -> t.trim().startsWith("List<") && n !in eventParams }.keys.forEach { valueParams += it }
    // MS4-30: a `Color`, `Dp`, `TextUnit` or `Shape` parameter is a binding too; its default (when the value table reads it) is its wire JSON.
    if (compose != null) {
      for (p in fn.valueParameters) {
        val pName = p.name ?: continue
        val type = composeParamType(paramTypes[pName] ?: continue) ?: continue
        valueParams += pName
        p.defaultValue?.let { d -> (ComposeValues.read(d, type) as? ComposeValues.Read.Ok)?.let { defaults[pName] = it.json } }
      }
    }
    val ctx = NameCtx.Component(
      valueParams,
      eventParams,
      slots.mapTo(linkedSetOf()) { it.name },
      nullableParams,
      modifierParam = acceptsModifier,
      paramTypes = paramTypes,
    )
    val walk = Walker(
      ctx,
      components,
      lookup,
      typeDecls(file),
      compose,
      // MS4-17i: `fun MultiChoiceSegmentedButtonRowScope.ItalicButton(…)` reads its top-level widgets against that scope.
      receiverScope = fn.receiverTypeReference?.text?.trim()?.let { compose?.scopeNamed(it) },
    )
    val root = walk.rootOf(body)
    val hasRaw = containsRawCode(root)
    val slotCalls = countSlotCalls(root)
    // K3: when code outside the grammar hides the slot call, say what that code
    // is — "invoked exactly once (found 0)" would blame the slot instead.
    val invalidSlotUse = if (hasRaw) {
      null
    } else {
      slots.singleOrNull()?.let { slot ->
        when {
          slotCalls != 1 -> "content slot '${slot.name}' must be invoked exactly once (found $slotCalls)"
          root.type == "Slot" -> "content slot '${slot.name}' must be nested inside a grammar container"
          else -> null
        }
      }
    }
    val rawDiagnostic = "body contains code outside the portal grammar (opaque)" +
      (walk.rawReasons.firstOrNull()?.let { ": $it" } ?: "")
    val deps = collectComponentDeps(root, components.names())
    val spec = ComponentSpec(
      name = name,
      props = props,
      events = events,
      paramTypes = paramTypes,
      slots = slots,
      defaults = defaults,
      body = if (hasRaw || invalidSlotUse != null) null else docNodeToWidget(root),
      transparent = !hasRaw && invalidSlotUse == null,
      dependencies = deps,
      diagnostic = invalidSlotUse ?: if (hasRaw) rawDiagnostic else null,
      packageName = pkg,
    )
    return RecognizedComponent(
      spec,
      root,
      name,
      walk.psiByHandle,
      file,
      lookup,
      walk.condParser(),
      walk.rawReasons.toList(),
      walk.rawReasonByHandle.toMap(),
    )
  }

  /** ED0 (MS4-29): generated calls resolve only from this file's imports. */
  private fun composeContext(file: org.jetbrains.kotlin.psi.KtFile): ComposeContext? {
    if (!ComposeContext.mayImportGenerated(file)) return null
    val catalog = ComposeIngest.catalog()
    return ComposeContext(catalog, file)
  }

  private fun containsRawCode(n: DocNode): Boolean = when (n) {
    is DocNode.RawCode -> true
    is DocNode.Widget -> n.children.any { containsRawCode(it) }
  }

  private fun countSlotCalls(n: DocNode): Int = when (n) {
    is DocNode.RawCode -> 0
    is DocNode.Widget -> (if (n.type == "Slot") 1 else 0) + n.children.sumOf(::countSlotCalls)
  }

  private fun collectComponentDeps(n: DocNode, names: Set<String>): Set<String> {
    val out = mutableSetOf<String>()
    fun walk(x: DocNode) {
      if (x is DocNode.Widget) {
        if (x.type in names) out += x.type
        x.children.forEach { walk(it) }
      }
    }
    walk(n)
    return out
  }

  private fun docNodeToWidget(n: DocNode.Widget): WidgetNode =
    UiDocument("_", n, Contract(), 0, 0, LegacyCatalog).toWidgetTree()

  private fun composeParamType(typeText: String): String? = AppComponentEntry.composeParamType(typeText)

  private fun scalarKind(typeText: String): PropKind? = when (typeText.removeSuffix("?").trim()) {
    "String" -> PropKind.Text
    "Int" -> PropKind.Int
    "Boolean" -> PropKind.Bool
    "Double" -> PropKind.Double
    else -> null
  }

  private fun litValue(l: PropValue.Lit): Any? = l.s ?: l.i ?: l.d ?: l.b

  /**
   * Shared body walker for both recognition modes. Holds the temp-handle
   * counter + psiByHandle map; [ctx] drives bind/action resolution.
   */
  internal class Walker(
    private val ctx: NameCtx,
    private val components: ComponentRegistry,
    private val tokens: TokenLookup = TokenLookup { null },
    /** K4: the file's top-level classes and interfaces — a Repeat's item type is read here. */
    private val typeDecls: Map<String, KtClass> = emptyMap(),
    /** The generated catalog and imports that resolve into it; null = today's grammar. */
    private val compose: ComposeContext? = null,
    /** MS4-17i: the scope a component's own extension receiver gives (`fun MultiChoiceSegmentedButtonRowScope.ItalicButton()`), or null. */
    receiverScope: String? = null,
  ) {
    private val componentNames = components.names()

    /**
     * MS4-17i: the receiver scopes of the slots enclosing the statement being read, outermost first. Kotlin resolves a
     * scope-receiving widget (`NavigationBarItem`) to the NEAREST enclosing implicit receiver of its type, also through a
     * wrapper that gives another scope (`NavigationBar { AnimatedVisibility { NavigationBarItem(…) } }`), so a node is
     * matched against this chain, not only its parent's scope (§31).
     */
    private val scopeChain = ArrayList<String>().also { chain -> receiverScope?.let(chain::add) }

    /**
     * K4: each item variable in scope → its item type's members (null when the
     * type is not declared in this file: its members' types are not read).
     */
    private val itemTypes = HashMap<String, MemberTypes?>()
    private val itemValueTypes = HashMap<String, String>()

    /**
     * MS4-29: the parameters of the slot lambdas around the statement being read (`Scaffold { innerPadding -> }`), by the author's
     * name to their guest type. Only a whole argument of that type reads them (`Modifier.padding(innerPadding)`, `contentPadding =
     * innerPadding`): a Bind of the name, which the canvas gives the owner's real value.
     */
    private val slotParams = HashMap<String, String>()

    /**
     * MS4-29e: the Int index names in scope: the parameter of `items(count) { index -> }`, the first of `itemsIndexed { index, item -> }`
     * and a pager's `{ page -> }` (the implicit `it` of the one-parameter forms too). A template reads one as a bare binding.
     */
    private var indexNames: Set<String> = emptySet()

    /**
     * MS4-29f: the lambda parameters of `items(list) { name -> }` / `itemsIndexed(list) { i, name -> }` (and the implicit `it`) whose
     * list is a declared `List<String|Int|Long|Boolean>`, by name to the element type: a template reads one as a bare binding.
     */
    private val itemScalarTypes = HashMap<String, String>()

    /** K4: why the last template was refused for a reference's type — the argument's RawCode reason. */
    private var templateWhy: String? = null

    /** K6: why the last condition read was not grammar — the argument's RawCode reason. */
    private var condWhy: String? = null

    /**
     * K6: the derived Boolean locals of a component body read so far (name →
     * the condition each stands for), and those declared later in the body
     * (a use before the definition reads something else in Kotlin).
     */
    private val locals = LinkedHashMap<String, Cond>()
    private val pendingLocals = LinkedHashSet<String>()

    /** K7: the derived Int locals of a component body read so far (name → the expression each stands for). */
    private val intLocals = LinkedHashMap<String, PropValue>()

    /** K7: why the last arithmetic value read was not grammar — the argument's RawCode reason. */
    private var arithWhy: String? = null

    /** K6: a condition in this body's context — null when it is not grammar ([condWhy] says why). */
    private fun cond(text: String, itemScope: Set<String>): Cond? =
      when (val r = reader().read(text, itemScope)) {
        is CondRead.Ok -> r.cond
        is CondRead.No -> null.also { condWhy = r.why }
      }

    /** E14: conditions as this body reads them (its parameters and locals) — for write-back. */
    fun condParser(): CondParser = CondParser { t -> cond(t, emptySet()) }

    private fun reader(readOnly: Set<String> = emptySet(), known: Map<String, Cond> = locals) =
      CondReader(ctx, tokens, { f -> declaredType(PropValue.Bind(f)) }, known, pendingLocals, readOnly)
    private var temp = -1L
    val psiByHandle = mutableMapOf<Long, KtExpression>()

    /** K3: why each RawCode node is not grammar, in source order (component diagnostics). */
    val rawReasons = mutableListOf<String>()
    val rawReasonByHandle = mutableMapOf<Long, String>()
    private fun nextTemp() = Handle(temp--)
    private fun track(h: Handle, e: KtExpression): Handle {
      psiByHandle[h.v] = e
      return h
    }

    /** [expr] verbatim as RawCode, recording [reason]. */
    private fun raw(expr: KtExpression, reason: String): DocNode.RawCode {
      rawReasons += reason
      return rawNode(expr, ::nextTemp).let {
        rawReasonByHandle[it.handle.v] = reason
        it.copy(handle = track(it.handle, expr))
      }
    }

    fun rootOf(body: KtBlockExpression): DocNode.Widget {
      // K6: a component body's top-level `val x = <condition>` is a derived local — no node.
      val isLocal = { st: KtExpression -> ctx is NameCtx.Component && (st is KtProperty || st is KtDestructuringDeclaration) }
      if (ctx is NameCtx.Component) body.statements.filterIsInstance<KtProperty>().mapNotNullTo(pendingLocals) { it.name }
      // Top-level statements have no layout parent: no scope receiver in source.
      val single = body.statements.count { !isLocal(it) } == 1
      var seenNode = false
      val statements = body.statements.mapNotNull { st ->
        // MS4-29f (U71): a plain `val x = <expression>` that is no derived condition and comes BEFORE the first composable statement stays
        // code the editor does not touch (no node, no RawCode); a later one stays RawCode (a node moved above it would no longer compile),
        // as do a `var`, a delegated or annotated local and a name that shadows a parameter.
        if (isLocal(st)) {
          localWhy(st)?.let { if (!seenNode && isPlainValueLocal(st)) null else raw(st, it) }
        } else {
          seenNode = true
          statementToNode(st, emptySet(), null, isRoot = single)
        }
      }
      // MS4-30 slice 3 (U71): the made-up root's handle names the body itself, so write-back merges its children there.
      return statements.singleOrNull() as? DocNode.Widget
        ?: DocNode.Widget(track(nextTemp(), body), "Column", children = statements, synthetic = true)
    }

    /** MS4-29f: [st] is a body-level `val name = <initializer>` with no delegate, modifier or annotation that shadows no parameter. */
    private fun isPlainValueLocal(st: KtExpression): Boolean {
      val p = st as? KtProperty ?: return false
      val name = p.name ?: return false
      val c = ctx as? NameCtx.Component ?: return false
      // Compose-shaped files only: a legacy (Redwood schema) component stays opaque on a local it cannot read (K6's rule, its tests).
      if (compose == null) return false
      return !p.isVar && !p.hasDelegate() && p.modifierList == null && p.initializer != null &&
        name !in c.valueParams && name !in c.eventParams && name !in c.slotParams && name !in locals && name !in intLocals
    }

    /**
     * K6: reads the component-body statement [st] as a derived Boolean local
     * — `val name = <condition>` or `val name: Boolean = <condition>`, the
     * condition reading only parameters (never another local: locals stay
     * flat), [name] shadowing no parameter — and records it; null when it is
     * one, else why it is not (the component is then opaque).
     */
    private fun localWhy(st: KtExpression): String? {
      if (st is KtDestructuringDeclaration) return "`${st.text.oneLine()}`: a destructuring declaration is not a derived local (a local is `val x = <condition>`)"
      val p = st as KtProperty
      val name = p.name ?: return "`${p.text.oneLine()}` is not a derived local"
      pendingLocals -= name
      val shown = "`${p.text.oneLine()}`"
      val c = ctx as NameCtx.Component
      return when {
        p.isVar -> "`var $name` is not a derived local (a local is `val $name = <condition>`)"
        p.hasDelegate() -> "$shown is delegated; a derived local is `val $name = <condition>`"
        p.modifierList != null -> "$shown has modifiers or annotations; a derived local is `val $name = <condition>`"
        name in c.valueParams || name in c.eventParams || name in c.slotParams -> "$shown shadows the parameter `$name`"
        name in locals || name in intLocals -> "$shown declares `$name` twice"
        p.typeReference != null && plainType(p.typeReference!!.text) !in setOf("Boolean", "Int") ->
          "$shown is typed ${p.typeReference!!.text}, not a Boolean condition or (K7) an Int expression"
        p.initializer == null -> "$shown has no initializer"
        // K7: `val r = size / 2` (or `val r: Int = …`) — an Int expression over parameters.
        p.typeReference != null && plainType(p.typeReference!!.text) == "Int" ->
          intLocal(p.initializer!!).let { (v, why) -> if (v != null) null.also { intLocals[name] = v } else "$shown is not a derived Int local: $why" }
        else -> when (val r = reader(readOnly = (locals.keys + intLocals.keys).toSet(), known = emptyMap()).read(p.initializer!!.text)) {
          is CondRead.Ok -> null.also { locals[name] = r.cond }
          is CondRead.No -> if (p.typeReference != null) {
            "$shown is not a derived Boolean local: ${r.why}"
          } else {
            intLocal(p.initializer!!).let { (v, why) ->
              if (v != null) {
                null.also { intLocals[name] = v }
              } else {
                "$shown is not a derived local: as a Boolean condition, ${r.why}; as an Int expression, $why"
              }
            }
          }
        }
      }
    }

    /**
     * [parentType] is the widget whose content lambda holds [expr] — what a
     * scoped layout modifier (`Modifier.flex(…)`) resolves against. `if` and
     * `forEach` add no receiver, so Condition/Repeat pass it straight through.
     */
    private fun statementToNode(
      expr: KtExpression,
      itemScope: Set<String>,
      parentType: String?,
      isRoot: Boolean = false,
    ): DocNode {
      recognizeCondition(expr)?.let { (cond, thenStmts, elseBlock) ->
        val handle = track(nextTemp(), expr)
        val props = dev.keliver.portal.document.conditionNodeProps(cond)
        val thenNodes = thenStmts.map { statementToNode(it, itemScope, parentType) }
        // K3: `else { … }` is the Condition's last child, an Else node holding its statements.
        val elseNode = elseBlock?.let { block ->
          DocNode.Widget(
            track(nextTemp(), block),
            ELSE_TYPE,
            children = block.statements.map { statementToNode(it, itemScope, parentType) },
          )
        }
        return DocNode.Widget(handle, "Condition", props, children = thenNodes + listOfNotNull(elseNode))
      }
      recognizeRepeat(expr, ctx)?.let { (items, itemVar, bodyStmts) ->
        // K4: the item's members are typed by the list's element type, if it is declared here.
        val had = itemVar in itemTypes
        val outer = itemTypes[itemVar]
        itemTypes[itemVar] = itemMemberTypes(items)
        val outerSlot = slotParams.remove(itemVar) // the item hides an enclosing slot parameter of its name
        val children = try {
          bodyStmts.map { statementToNode(it, itemScope + itemVar, parentType) }
        } finally {
          outerSlot?.let { slotParams[itemVar] = it }
          if (had) itemTypes[itemVar] = outer else itemTypes.remove(itemVar)
        }
        return DocNode.Widget(
          track(nextTemp(), expr),
          "Repeat",
          mapOf("items" to PropValue.Lit("s", s = items), "item" to PropValue.Lit("s", s = itemVar)),
          children = children,
        )
      }
      if (compose != null) composeStatement(expr, itemScope, parentType)?.let { return it }

      val call = expr as? KtCallExpression
      val type = call?.calleeExpression?.text
      if (call != null &&
        ctx is NameCtx.Component &&
        type in ctx.slotParams &&
        call.valueArguments.isEmpty() &&
        call.lambdaArguments.isEmpty()
      ) {
        return DocNode.Widget(
          track(nextTemp(), expr),
          "Slot",
          mapOf("name" to PropValue.Lit("s", s = type)),
        )
      }
      // Primitive widget OR a known project component → editable Widget node.
      val known = type != null && (widgetSpec(type) != null || type in componentNames)
      if (call == null || !known) return raw(expr, rawReason(expr, call, type))

      val component = type?.let(components::spec)
      if (component != null) {
        val hasTrailingContent = call.lambdaArguments.isNotEmpty()
        val slot = component.slots.singleOrNull()
        if (hasTrailingContent && slot == null) return raw(expr, "`$type` takes no content, but is called with a trailing lambda")
        if (!hasTrailingContent && slot?.required == true) return raw(expr, "`$type` needs its content slot '${slot.name}' as a trailing lambda")
      }

      val props = mutableMapOf<String, PropValue>()
      val modifiers = mutableMapOf<String, PropValue>()
      // K1: Margin-valued widget props (Row/Column/Box `margin`) ride as four sides.
      val margins = widgetSpec(type!!)?.let { marginProps(it.props) }.orEmpty()
      val conds = CondParser { cond(it, itemScope) }
      val seenNames = HashSet<String>()
      for (arg in call.valueArguments) {
        if (arg is KtLambdaArgument) continue
        val name = arg.getArgumentName()?.asName?.asString()
          ?: return raw(expr, "`$type(…)` has a positional argument `${arg.text.oneLine()}`; grammar arguments are named")
        val ve = arg.getArgumentExpression() ?: return raw(expr, "`$type(…)` has an empty argument `$name`")
        if (!seenNames.add(name)) return raw(expr, "`$type(…)` argument `$name` given twice")
        templateWhy = null
        condWhy = null
        arithWhy = null
        fun offending() = raw(
          expr,
          (templateWhy ?: condWhy ?: arithWhy ?: localValueWhy(ve.text))?.let { "`$type(…)` argument `$name`: $it" }
            ?: "`$type(…)` argument `$name = ${ve.text.oneLine()}` is outside the portal grammar",
        )
        if (name == "modifier") {
          // K5: a component forwarding its own `modifier` parameter to its root.
          // The root is marked so preview expansion puts the instance's
          // modifiers first, then the body's own chain (`modifier.padding(8)`).
          if (ctx is NameCtx.Component && ctx.modifierParam) {
            val own = forwardedModifier(ve.text, conds)
            if (own != null && isRoot) {
              forwardedAt?.let {
                return raw(call, "the `modifier` parameter is forwarded to two widgets (here and at `${it.text.oneLine().take(40)}`); forward it to one")
              }
              forwardedAt = call
              props[COMPONENT_FORWARDS_MODIFIER_PROP] = PropValue.Lit("b", b = true)
              modifiers += own
              continue
            }
            // Forwarding anywhere else is opaque (correct) — say that is why.
            if (own != null) {
              return raw(
                expr,
                "`$type(modifier = ${ve.text.oneLine()})`: a component's `modifier` parameter is forwarded only at " +
                  "the body's single root call (not under `if`/`forEach`, in a nested call, or beside other statements)",
              )
            }
          }
          // MS4-30: an app component's instance in Compose-shaped code takes the Compose modifier chain (the canvas draws it;
          // write-back edits it through the component's own entry); the legacy grammar's chain stays the fallback.
          if (compose != null && component != null) {
            composeWhy = null
            val chain = composeChain(ve, compose!!.scopeOf(parentType), itemScope)
            if (chain != null && !chainForwarded) {
              modifiers += chain
              continue
            }
            if (chain == null && parseModifierChain(ve.text, parentType, tokens, conds) == null) {
              return raw(expr, "`$type(…)` argument `modifier = ${ve.text.oneLine()}`: ${composeWhy ?: "is outside the portal grammar"}")
            }
          }
          val mods = parseModifierChain(ve.text, parentType, tokens, conds) ?: return offending()
          modifiers += mods
          continue
        }
        if (name in margins) {
          val sides = MarginSyntax.parseValues(ve.text, conds) ?: return offending()
          dev.keliver.portal.MARGIN_SIDES.forEachIndexed { i, side -> props["$name.$side"] = sides[i] }
          continue
        }
        // MS4-30: an instance's `Color`/`Dp`/`TextUnit`/`Shape` argument is a Compose literal (its wire JSON) or a binding of that type.
        val composeType = if (compose != null) component?.paramTypes?.get(name)?.let(::composeParamType) else null
        if (composeType != null) {
          val bound = parseValue(ve, ctx, itemScope, componentNames) as? PropValue.Bind
          val callerType = (ctx as? NameCtx.Component)?.paramTypes?.get(ve.text.trim())?.let(::composeParamType)
          props[name] = when {
            bound != null && callerType == composeType -> bound
            bound != null && ve.text.trim() in (ctx as? NameCtx.Component)?.valueParams.orEmpty() ->
              return raw(expr, "`$type(…)` argument `$name`: `${ve.text.trim()}` is not a ${composeType.substringAfterLast('.')}")
            else -> when (val r = ComposeValues.read(ve, composeType)) {
              is ComposeValues.Read.Ok -> PropValue.Lit("c", s = r.json)
              is ComposeValues.Read.No -> return raw(expr, "`$type(…)` argument `$name`: ${r.why}")
            }
          }
          continue
        }
        val value = parseValue(ve, ctx, itemScope, componentNames)
          ?: tokenArg(type, name, ve.text)
          ?: templateArg(type, name, ve, itemScope)
          ?: listArg(type, name, ve, itemScope)
          ?: conditionalArg(type, name, ve, itemScope)
          ?: arithArg(type, name, ve, itemScope)
          ?: return offending()
        props[name] = value
      }
      val children = call.lambdaArguments.firstOrNull()
        ?.getLambdaExpression()?.bodyExpression?.statements.orEmpty()
        .map { statementToNode(it, itemScope, type) }
      return DocNode.Widget(track(nextTemp(), expr), type, props, modifiers, children)
    }

    // ── ED0 (docs/ED0_SPIKE.md): Compose-shaped code ────────────────────────────────────────────

    /** Why the last Compose argument or chain did not read (the RawCode reason). */
    private var composeWhy: String? = null

    /** MS4-30: whether the last [composeChain] started at the component's own `modifier` parameter. */
    private var chainForwarded = false

    /** MS4-30: the call that forwards the component's `modifier` parameter; a second such call keeps the body opaque. */
    private var forwardedAt: KtCallExpression? = null

    /**
     * A statement the generated catalog claims: a call the file's imports resolve to a generated
     * widget (a Compose node, or RawCode with the reason), or a call whose
     * resolution is not certain ([ComposeContext.callee]: RawCode, since read by its simple name it
     * could be taken for a legacy widget). Null = today's grammar reads it.
     */
    private fun composeStatement(expr: KtExpression, itemScope: Set<String>, parentType: String?): DocNode? {
      val cc = compose ?: return null
      val call = expr as? KtCallExpression ?: return null
      val simple = (call.calleeExpression as? org.jetbrains.kotlin.psi.KtNameReferenceExpression)?.getReferencedName() ?: return null
      return when (val c = cc.callee(simple, componentNames)) {
        is ComposeContext.Callee.Widget -> composeNode(call, c.fq, itemScope, parentType)
        is ComposeContext.Callee.Raw -> raw(expr, c.why)
        null -> null
      }
    }

    /** A call to the generated widget [fq]: its overload, arguments, modifier list and slots. */
    private fun composeNode(call: KtCallExpression, fq: String, itemScope: Set<String>, parentType: String?): DocNode {
      val cc = compose!!
      val scope = cc.scopeOf(parentType)
      composeWhy = null
      val allOverloads = cc.catalog.widgetOverloads(fq)
      // The nearest enclosing scope that some overload extends (the direct parent's first, then each outer slot's).
      val scopedOverloads = (listOfNotNull(scope) + scopeChain.asReversed()).distinct().firstNotNullOfOrNull { s ->
        allOverloads.filter { it.receiverScope == s }.takeIf { it.isNotEmpty() }
      }.orEmpty()
      val overloads = scopedOverloads.ifEmpty { allOverloads.filter { it.receiverScope == null } }
      val bound = ComposeSyntax.bind(call, overloads) { p, arg -> composeFits(p, arg, scope, itemScope) }
      val b = when (bound) {
        is ComposeSyntax.Bound.Ok -> bound.binding
        is ComposeSyntax.Bound.No -> return raw(call, bound.why)
      }
      val e = b.entry
      val props = LinkedHashMap<String, PropValue>()
      var modifiers: Map<String, PropValue> = emptyMap()
      for (p in e.params) {
        val arg = b.args[p.name] ?: continue
        when (p.kind) {
          "modifier" -> {
            modifiers = composeChain(arg.getArgumentExpression(), scope, itemScope)!!
            if (chainForwarded) {
              forwardedAt?.let {
                return raw(call, "the `modifier` parameter is forwarded to two widgets (here and at `${it.text.oneLine().take(40)}`); forward it to one")
              }
              forwardedAt = call
              props[COMPONENT_FORWARDS_MODIFIER_PROP] = PropValue.Lit("b", b = true)
            }
          }
          "slot", LAZY_CONTENT -> {}
          else -> props[p.name] = composeArg(p, arg, itemScope)!!
        }
      }
      // MS4-29c: a `LazyListScope` block's `item { }` / `items(list) { }` calls are this node's children.
      e.params.firstOrNull { it.kind == LAZY_CONTENT && isLazyListType(e.type) }?.let { p ->
        val lambda = ComposeSyntax.lambdaOf(b.args.getValue(p.name))!!
        if (isPageLambdaType(e.type)) {
          return DocNode.Widget(track(nextTemp(), call), e.type, props, modifiers, listOf(pageBlock(lambda, itemScope, carousel = isCarouselType(e.type))))
        }
        val blockScope = when {
          isLazyGridType(e.type) -> "lazy:grid:"
          isStaggeredGridType(e.type) -> "lazy:sgrid:"
          else -> "lazy:"
        }
        val children = lambda.bodyExpression?.statements.orEmpty().map { lazyBlock(it, itemScope, blockScope) }
        return DocNode.Widget(track(nextTemp(), call), e.type, props, modifiers, children)
      }
      val single = e.singleContentSlot
      val slotArgs = b.args.filterKeys { e.param(it)?.kind == "slot" }.entries.sortedBy { it.value.textOffset }
      fun slotChildren(name: String, arg: org.jetbrains.kotlin.psi.KtValueArgument, parentType: String): List<DocNode> {
        val lambda = ComposeSyntax.lambdaOf(arg)!!
        // MS4-29: the lambda's own parameter, read only where the generator's metadata gives the slot one we know (`padding`).
        val declaredParams = lambda.valueParameters
        var paramName: String? = null
        val slot = e.param(name)
        if (slot?.slotArg == "padding") {
          val d = declaredParams.singleOrNull()
          when {
            declaredParams.size > 1 -> return listOf(raw(lambda, "`$name`'s content takes one parameter (the PaddingValues), not ${declaredParams.size}"))
            d == null -> paramName = "it" // the implicit `it`
            d.name == null -> return listOf(raw(lambda, "a destructured slot parameter is outside the Compose ingest subset"))
            d.typeReference != null -> return listOf(raw(lambda, "slot parameter `${d.name}` of `$name` is written with a type; the ingest reads the plain `{ ${d.name} -> … }` form only"))
            d.name == "_" -> {} // declared and unused: nothing to read
            else -> paramName = d.name
          }
          paramName?.let { n ->
            val taken = when (val c = ctx) {
              is NameCtx.Screen -> n == c.bindingsParam
              is NameCtx.Component -> n in c.valueParams || n in c.eventParams || n in c.slotParams
            }
            if (taken) return listOf(raw(lambda, "slot parameter `$n` has the name of the ${if (ctx is NameCtx.Screen) "screen's Bindings" else "component's own parameter"}; rename it to read it"))
            // A name a Bindings field or a class property of the file also has would be written (or read back) as the field, not the
            // parameter: `Modifier.padding(b.padding)`, or the canvas giving the field the slot's value. Refused by name, as `b` is.
            val clash = when {
              (ctx as? NameCtx.Screen)?.fieldTypes?.containsKey(n) == true -> "the screen's Bindings field"
              lambda.containingFile.collectDescendantsOfType<org.jetbrains.kotlin.psi.KtProperty>().any { it.isMember && it.name == n } ->
                "a class property of this file"
              // The Bindings are declared elsewhere: a field of that name is seen only where the body reads it (`b.padding`).
              (ctx as? NameCtx.Screen)?.bindingsParam?.let { b -> readsBindingsField(lambda, b, n) } == true -> "a Bindings field this body reads (`${(ctx as NameCtx.Screen).bindingsParam}.$n`)"
              else -> null
            }
            if (clash != null) return listOf(raw(lambda, "slot parameter `$n` has the name of $clash; rename it to read it"))
          }
        } else if (declaredParams.isNotEmpty()) {
          val n = declaredParams.first().name ?: "(destructured)"
          val what = when (slot?.slotArg) {
            "placer" -> "a composable to place"
            "constraints" -> "a scope, not a parameter"
            "inline" -> "inline content"
            "state" -> "a state of the screen's"
            else -> "not one this slot's metadata declares"
          }
          return listOf(raw(lambda, "slot parameter `$n` of `$name` is $what; only a PaddingValues slot parameter is read"))
        }
        paramName?.let { props[SLOT_PARAM_PROP_PREFIX + name] = PropValue.Lit("s", s = it) }
        // A name this lambda declares shadows an enclosing slot parameter, item scalar, index and item type of the same name.
        val shadowed = paramName?.let { slotParams[it] }
        val outerScalar = paramName?.let { itemScalarTypes.remove(it) }
        val outerIndexNames = indexNames
        val hadItemType = paramName != null && paramName in itemTypes
        val outerItemType = paramName?.let { itemTypes[it] }
        if (paramName != null) {
          slotParams[paramName] = ComposeValues.PADDING_VALUES
          indexNames = outerIndexNames - paramName
          itemTypes.remove(paramName)
        }
        // The content gives its scope to what it holds (a slot with no receiver adds none: the outer one stays visible).
        val given = cc.scopeOf(parentType)
        if (given != null) scopeChain += given
        try {
          return lambda.bodyExpression?.statements.orEmpty().map { statementToNode(it, itemScope, parentType) }
        } finally {
          if (given != null) scopeChain.removeAt(scopeChain.lastIndex)
          if (paramName != null) {
            if (shadowed != null) slotParams[paramName] = shadowed else slotParams.remove(paramName)
            outerScalar?.let { itemScalarTypes[paramName] = it }
            indexNames = outerIndexNames
            if (hadItemType) itemTypes[paramName] = outerItemType else itemTypes.remove(paramName)
          }
        }
      }
      val children = if (single != null) {
        slotChildren(single.name, b.args.getValue(single.name), e.type)
      } else {
        slotArgs.map { (name, arg) ->
          val lambda = ComposeSyntax.lambdaOf(arg)!!
          DocNode.Widget(
            track(nextTemp(), lambda),
            "slot:$name",
            children = slotChildren(name, arg, "${e.type}/$name"),
          )
        }
      }
      return DocNode.Widget(track(nextTemp(), call), e.type, props, modifiers, children)
    }

    /**
     * MS4-29d: a pager's `pageContent` lambda (`{ page -> … }`) is one `lazy:page` node holding the lambda's statements; the page
     * parameter's name is its `item` (`it` when the lambda declares none). One lambda serves every page, so the node is the
     * lambda, not a call, and its content is a `PagerScope` body (no lazy-item modifiers).
     */
    private fun pageBlock(lambda: KtLambdaExpression, itemScope: Set<String>, carousel: Boolean = false): DocNode {
      val params = lambda.valueParameters
      if (params.size > 1) return raw(lambda, if (carousel) "a carousel's item content takes one parameter (the item index)" else "a pager's page content takes one parameter (the page index)")
      if (params.any { it.name == null }) return raw(lambda, "a destructured page parameter is outside the Compose ingest subset")
      val name = params.singleOrNull()?.name ?: "it"
      val scope = if (name == "_") itemScope else itemScope + name
      val outerIndex = indexNames
      indexNames = if (name == "_") outerIndex else outerIndex + name
      val outerSlot = slotParams[name] // the page parameter hides an enclosing slot parameter of its name
      slotParams.remove(name)
      val children = try {
        // MS4-29e: a carousel item's content is in CarouselItemScope (`maskClip`), a pager's page in none.
        lambda.bodyExpression?.statements.orEmpty().map { statementToNode(it, scope, if (carousel) "lazy:carousel" else "lazy:page") }
      } finally {
        outerSlot?.let { slotParams[name] = it }
        indexNames = outerIndex
      }
      return DocNode.Widget(track(nextTemp(), lambda), "lazy:page", mapOf("item" to PropValue.Lit("s", s = name)), children = children)
    }

    /**
     * MS4-29c: one statement of a lazy list's content. `item { … }`, `items(source) { x -> … }` and `itemsIndexed(source) { i, x -> … }`
     * are nodes of the types `lazy:item` / `lazy:items` / `lazy:itemsIndexed` that hold the block's statements as children. The source,
     * `key` and `contentType` stay code references (a String literal of the source text, as a `Repeat`'s list does), and the item's
     * names are `item` / `index`. Anything else in the block is RawCode with the reason.
     */
    private fun lazyBlock(st: KtExpression, itemScope: Set<String>, blockScope: String = "lazy:"): DocNode {
      val call = st as? KtCallExpression
        ?: return raw(st, "a lazy list's content holds `item { }`, `items(…) { }` and `itemsIndexed(…) { }` calls only")
      val name = call.calleeExpression?.text.orEmpty()
      if (name !in LAZY_BLOCKS || call.typeArgumentList != null) {
        return raw(st, "`${call.calleeExpression?.text}(…)` is not `item { }`, `items(…) { }` or `itemsIndexed(…) { }`")
      }
      val props = LinkedHashMap<String, PropValue>()
      var lambda: KtLambdaExpression? = call.lambdaArguments.firstOrNull()?.getLambdaExpression()
      // `item(key, contentType)` and `items(source, key, contentType)`, positional or named.
      val order = if (name == "item") listOf("key", "contentType") else listOf("items", "key", "contentType")
      var position = 0
      for (arg in call.valueArguments) {
        if (arg is org.jetbrains.kotlin.psi.KtLambdaArgument) continue
        val expression = arg.getArgumentExpression() ?: return raw(st, "`$name(…)` has an empty argument")
        val given = arg.getArgumentName()?.asName?.asString()
        val key = given ?: order.getOrNull(position++) ?: return raw(st, "`$name(…)` has more positional arguments than its parameters")
        when (key) {
          "itemContent", "content" -> lambda = ComposeSyntax.lambdaOf(arg) ?: return raw(st, "`$key` is not a `{ … }` lambda")
          "items", "count" -> props["items"] = PropValue.Lit("s", s = expression.text.trim())
          "key", "contentType" -> props[key] = PropValue.Lit("s", s = expression.text.trim())
          else -> return raw(st, "`$name(…)` argument `$key` is outside the lazy-list subset")
        }
      }
      if (lambda == null) return raw(st, "`$name(…)` has no `{ … }` content")
      if (name != "item" && "items" !in props) return raw(st, "`$name(…)` has no list")
      val params = lambda.valueParameters
      val expected = when (name) {
        "item" -> 0
        "items" -> 1
        else -> 2
      }
      if (params.size > expected) return raw(st, "`$name` content takes at most $expected parameter(s)")
      val names = params.map { it.name }
      if (names.any { it == null }) return raw(st, "a destructured parameter of `$name` content is outside the Compose ingest subset")
      val declared = names.filterNotNull().filter { it != "_" }
      val implicit = if (name == "items" && params.isEmpty()) listOf("it") else emptyList()
      val itemName: String?
      when (name) {
        "items" -> itemName = names.firstOrNull() ?: "it"
        "itemsIndexed" -> {
          itemName = names.getOrNull(1) ?: "it"
          props["index"] = PropValue.Lit("s", s = names.getOrNull(0) ?: "_")
        }
        else -> itemName = null
      }
      if (itemName != null) props["item"] = PropValue.Lit("s", s = itemName)
      val scope = itemScope + declared + implicit
      // K4: the item's members are typed by the list's element type, when the source is a declared field.
      val field = props["items"]?.let { (it as PropValue.Lit).s }?.let { source ->
        when (ctx) {
          is NameCtx.Screen -> ctx.bindingsParam?.let { Regex("^${Regex.escape(it)}\\.([A-Za-z_][A-Za-z0-9_]*)$").find(source)?.groupValues?.get(1) }
          is NameCtx.Component -> source.takeIf { it in ctx.valueParams }
        }
      }
      // MS4-29e: `items(count) { index -> }` (an Int count) and `itemsIndexed`'s first parameter are indices, not items.
      val countItems = name == "items" && isCountSource(props["items"]?.let { (it as PropValue.Lit).s }.orEmpty())
      val indexName = when {
        countItems -> itemName
        name == "itemsIndexed" -> names.getOrNull(0) ?: "_"
        else -> null
      }?.takeIf { it != "_" }
      val typed = if (itemName != null && field != null && !countItems) itemName else null
      val had = typed != null && typed in itemTypes
      val outer = typed?.let { itemTypes[it] }
      if (typed != null) itemTypes[typed] = itemMemberTypes(field!!)
      // MS4-29f: a name this block declares shadows an outer scalar item; its own item is one when the list's element is a scalar.
      val outerScalars = HashMap(itemScalarTypes)
      (declared + implicit).forEach { itemScalarTypes.remove(it) }
      // The same names hide an enclosing slot parameter (`Scaffold { padding -> … items(xs) { padding -> } }`, an implicit `it`).
      val outerSlotParams = HashMap(slotParams)
      (declared + implicit).forEach { slotParams.remove(it) }
      // An item named like an enclosing index (a pager's implicit `it`, an outer `index`) would read as that index: not read.
      if (typed != null && typed !in indexNames) scalarElementType(field!!)?.let { itemScalarTypes[typed] = it }
      val outerIndex = indexNames
      // A name this block declares (or its implicit `it`) shadows an index of an enclosing block.
      indexNames = (outerIndex - declared.toSet() - implicit.toSet()) + listOfNotNull(indexName)
      val children = try {
        lambda.bodyExpression?.statements.orEmpty().map { statementToNode(it, scope, "$blockScope$name") }
      } finally {
        indexNames = outerIndex
        slotParams.clear()
        slotParams.putAll(outerSlotParams)
        if (typed != null) if (had) itemTypes[typed] = outer else itemTypes.remove(typed)
        itemScalarTypes.clear()
        itemScalarTypes.putAll(outerScalars)
      }
      return DocNode.Widget(track(nextTemp(), call), "lazy:$name", props, children = children)
    }

    /** Null when [arg] reads as [p]'s kind; else why not. */
    private fun composeFits(p: ComposeCatalog.Param, arg: org.jetbrains.kotlin.psi.KtValueArgument, scope: String?, itemScope: Set<String>): String? {
      composeWhy = null
      return when (p.kind) {
        "modifier" -> if (composeChain(arg.getArgumentExpression(), scope, itemScope) != null) null else composeWhy
        "slot" -> if (ComposeSyntax.lambdaOf(arg) != null) null else "a slot takes a `{ … }` lambda"
        LAZY_CONTENT -> if (ComposeSyntax.lambdaOf(arg) != null) null else "a lazy list's content takes a `{ … }` lambda"
        "block" -> if (composeArg(p, arg, itemScope) != null) null else composeWhy
        else -> if (composeArg(p, arg, itemScope) != null) null else composeWhy ?: "`${arg.text.oneLine()}` is outside the grammar"
      }
    }

    /**
     * A Compose argument's value: an event as an action; a binding (a screen field, a component
     * parameter, an item — `tag` in `for (tag in tags)` too); a String literal or template, an Int,
     * Boolean or Float literal; `null` where the parameter is nullable; any other type through the
     * value table ([ComposeValues], kept as its wire JSON in a `"c"` literal).
     */
    private fun composeArg(p: ComposeCatalog.Param, arg: org.jetbrains.kotlin.psi.KtValueArgument, itemScope: Set<String>): PropValue? {
      val ve = arg.getArgumentExpression() ?: return null.also { composeWhy = "an empty argument" }
      val t = ve.text.trim()
      fun no(why: String): PropValue? = null.also { composeWhy = why }
      if (p.kind == "block") {
        // MS4-17i: a `Modifier.semantics { … }` block, kept as its recorded commands (SemanticsBlocks).
        val lambda = ComposeSyntax.lambdaOf(arg) ?: return no("a block takes a `{ … }` lambda")
        return when (val r = SemanticsBlocks.read(lambda)) {
          is ComposeValues.Read.Ok -> PropValue.Lit("c", s = r.json)
          is ComposeValues.Read.No -> no(r.why)
        }
      }
      if (p.kind == HandModifiers.KIND_REF) {
        // NF5 B4c: `revealsPrepared(OrderKind)`: the kind's name, as written; any other expression stays code.
        val name = (ve as? org.jetbrains.kotlin.psi.KtNameReferenceExpression)?.getReferencedName()
          ?: return no("`${t.oneLine()}` is not a kind's name (`.revealsPrepared(OrderKind)`)")
        return PropValue.Lit("s", s = name)
      }
      if (p.kind == "event") {
        return parseValue(ve, ctx, itemScope, componentNames) as? PropValue.Action
          ?: no("`${t.oneLine()}` is not an action (`{ b.x() }`, `b::x`, or a component's event parameter)")
      }
      if (t == "null") return if (p.nullable) PropValue.Lit("c", s = "null") else no("`null` for the non-null `${p.name}`")
      // MS4-29: a slot lambda's parameter is read as a WHOLE argument of its own type, never inside an expression or a template.
      if (slotParams.isNotEmpty()) {
        val own = slotParams[t]
        if (own != null) {
          return if (own == p.type?.removeSuffix("?")) {
            PropValue.Bind(t)
          } else {
            no("slot parameter `$t` is a ${own.substringAfterLast('.')}, not a ${p.type?.substringAfterLast('.') ?: "value of `${p.name}`"}")
          }
        }
        mentionedSlotParam(ve)?.let {
          return no("slot parameter `$it` is read only as a whole argument (`Modifier.padding($it)`, `contentPadding = $it`), not inside `${t.oneLine().take(60)}`")
        }
      }
      if (t in itemScope) {
        val actualType = itemValueTypes[t]
        // U76: as a binding, an item of a type not known to be a TextFieldValue is not one.
        return if (if (p.kind == "textFieldValue") actualType == p.type else (actualType == null || actualType == p.type)) {
          PropValue.Bind(t)
        } else {
          no("`$t` is a ${actualType?.substringAfterLast('.') ?: "binding of an unknown type"} binding, not a ${p.type?.substringAfterLast('.')}")
        }
      }
      when (val v = parseValue(ve, ctx, itemScope, componentNames)) {
        is PropValue.Bind -> {
          // MS4-30: a `Color`/`Dp`/`TextUnit`/`Shape` component parameter feeds only an argument of that type.
          // U76: a screen's Bindings field declared `TextFieldValue` is one too.
          val declared = (ctx as? NameCtx.Component)?.paramTypes?.get(v.field)?.let(::composeParamType)
            ?: (ctx as? NameCtx.Screen)?.fieldTypes?.get(v.field)?.let(::composeParamType)?.takeIf { it == AppComponentEntry.TEXT_FIELD_VALUE }
          val plain = (ctx as? NameCtx.Component)?.paramTypes?.get(v.field)?.takeIf { declared == null }
          // U76: a binding of a type the recognizer cannot read is a `String` (the common field); it fits a `TextFieldValue` parameter only
          // as a component parameter declared with that type, so `TextField(value = b.name, …)` stays the `String` overload.
          if (p.kind == "textFieldValue" && declared != p.type) {
            return no("`${v.field}` is not known to be a TextFieldValue (a binding fits one as a component parameter or a Bindings field of that type)")
          }
          return if (plain != null && p.type in setOf(ComposeValues.COLOR, ComposeValues.DP, ComposeValues.TEXT_UNIT, ComposeValues.SHAPE)) {
            no("`${v.field}` is a ${plain.trim()} parameter, not a ${p.type?.substringAfterLast('.')}")
          } else if (declared == null || declared == p.type) {
            v
          } else {
            no("`${v.field}` is a ${declared.substringAfterLast('.')} parameter, not a ${p.type?.substringAfterLast('.')}")
          }
        }
        is PropValue.Action -> return no("an action is not a ${p.type?.substringAfterLast('.')}")
        else -> {}
      }
      val type = p.type ?: return no("`${p.name}` has no value type")
      return when (type) {
        "kotlin.String", "kotlin.Any" -> parseLiteral(t)?.takeIf { it.tag == "s" }
          ?: TemplateSyntax.parse(ve) { templateRef(it, itemScope) }
          ?: no("`${t.oneLine()}` is not a String literal, template or binding")
        "kotlin.Int" -> parseLiteral(t)?.takeIf { it.tag == "i" }
          ?: when (t) {
            "Int.MAX_VALUE" -> PropValue.Lit("i", i = Int.MAX_VALUE)
            else -> no("`${t.oneLine()}` is not an Int literal or binding")
          }
        "kotlin.Boolean" -> parseLiteral(t)?.takeIf { it.tag == "b" } ?: no("`${t.oneLine()}` is not a Boolean literal or binding")
        "kotlin.Float" -> ComposeValues.floatLiteral(ve)?.let { PropValue.Lit("d", d = it.toDouble()) }
          ?: no("`${t.oneLine()}` is not a Float literal (`1f`) or binding")
        else -> when (val r = ComposeValues.read(ve, type)) {
          is ComposeValues.Read.Ok -> PropValue.Lit("c", s = r.json)
          is ComposeValues.Read.No -> no(r.why)
        }
      }
    }

    /** Whether [lambda]'s body reads the field [field] of the Bindings parameter [bindings] (`b.padding`, `b::padding`). */
    private fun readsBindingsField(lambda: KtLambdaExpression, bindings: String, field: String): Boolean {
      val body = lambda.bodyExpression ?: return false
      return body.collectDescendantsOfType<KtDotQualifiedExpression>().any { it.receiverExpression.text == bindings && it.selectorExpression?.text?.substringBefore('(') == field } ||
        body.collectDescendantsOfType<org.jetbrains.kotlin.psi.KtCallableReferenceExpression>().any {
          it.receiverExpression?.text == bindings && it.callableReference.getReferencedName() == field
        }
    }

    /**
     * MS4-29: a slot parameter in scope that [e] names other than as a call's own name, a selector (`x.innerPadding`) or an
     * argument label: a use in an expression, which the ingest does not read. Names inside string literals are not uses
     * (`Text("take it easy")` with an implicit `it`); a `$it` / `${it}` template entry is.
     */
    private fun mentionedSlotParam(e: KtExpression): String? {
      val refs = (listOf(e) + e.collectDescendantsOfType<KtExpression>()).filterIsInstance<org.jetbrains.kotlin.psi.KtNameReferenceExpression>()
      return refs.firstOrNull { r ->
        val parent = r.parent
        r.getReferencedName() in slotParams &&
          !(parent is org.jetbrains.kotlin.psi.KtDotQualifiedExpression && parent.selectorExpression === r) &&
          !(parent is KtCallExpression && parent.calleeExpression === r) &&
          parent !is org.jetbrains.kotlin.psi.KtValueArgumentName
      }?.getReferencedName()
    }

    /**
     * A `Modifier.a(…).b(…)` chain as the ordered element map ([ComposeSyntax] keys). An element is
     * a generated modifier the file imports (or, scoped, one of the content's [scope]); null with
     * [composeWhy] when any element is not.
     */
    private fun composeChain(expr: KtExpression?, scope: String?, itemScope: Set<String>): Map<String, PropValue>? {
      val cc = compose!!
      // MS4-30: a component that declares `modifier: Modifier` may start the chain at it (`modifier`, `modifier.padding(8.dp)`).
      val forwarded = (ctx as? NameCtx.Component)?.modifierParam == true && ComposeSyntax.chain(expr, "modifier") != null
      chainForwarded = forwarded
      val calls = ComposeSyntax.chain(expr, if (forwarded) "modifier" else "Modifier")
        ?: return null.also {
          composeWhy = if ((ctx as? NameCtx.Component)?.modifierParam == true && expr?.text?.let { Regex("(?<![.\\w])modifier\\b").containsMatchIn(it) } == true) {
            "`${expr.text.oneLine()}` uses the `modifier` parameter other than as the start of a chain (`modifier`, `modifier.padding(8.dp)`)"
          } else {
            "`${expr?.text?.oneLine()}` is not a `Modifier.…` chain"
          }
        }
      if (calls.count { it.calleeExpression?.text == HandModifiers.REVEALS_PREPARED } > 1) {
        composeWhy = "`.revealsPrepared(…)` is written twice in one chain: a row reveals one kind"
        return null
      }
      val out = LinkedHashMap<String, PropValue>()
      calls.forEachIndexed { i, c ->
        val name = c.calleeExpression!!.text
        val all = cc.catalog.modifiersNamed(name)
        // A top-level extension the file declares shadows an imported one (a scope's member still wins).
        val candidates = all.filter { m -> if (m.scope == null) cc.imports(m) && !cc.declares(name) else m.scope == scope }
        if (candidates.isEmpty()) {
          composeWhy = when {
            all.isEmpty() -> "`.$name(…)` is not a generated modifier"
            cc.declares(name) && all.any { it.scope == null } -> "`.$name(…)` is declared in this file too, so it may not be the generated modifier"
            all.all { it.scope != null } -> "`.$name(…)` is a member of ${all.mapNotNull { it.scope?.substringAfterLast('.') }.distinct().joinToString("/")}, not of this content's scope (${scope?.substringAfterLast('.') ?: "none"})"
            else -> "`.$name(…)` is not imported from a generated group"
          }
          return null
        }
        val bound = ComposeSyntax.bind(c, candidates) { p, arg -> composeFits(p, arg, scope, itemScope) }
        val b = when (bound) {
          is ComposeSyntax.Bound.Ok -> bound.binding
          is ComposeSyntax.Bound.No -> return null.also { composeWhy = bound.why }
        }
        out[ComposeSyntax.elementKey(i, b.entry)] = PropValue.Lit("b", b = true)
        for (p in b.entry.params) {
          val arg = b.args[p.name] ?: continue
          out[ComposeSyntax.argKey(i, b.entry, p.name)] = composeArg(p, arg, itemScope) ?: return null
        }
      }
      return out
    }

    /**
     * K5: `modifier` (nothing of its own) or `modifier.ext(…)…` (the body's own
     * chain after the caller's). The root has no layout parent in the body, so
     * a scoped modifier in that chain is not grammar. Null = neither.
     */
    private fun forwardedModifier(text: String, conds: CondParser): Map<String, PropValue>? {
      val t = text.trim()
      if (t == "modifier") return emptyMap()
      val rest = Regex("^modifier\\s*(\\..*)$", RegexOption.DOT_MATCHES_ALL).find(t)?.groupValues?.get(1) ?: return null
      // K3: the own chain takes a conditional value as a `Modifier.…` chain does.
      return parseModifierChain("Modifier$rest", null, tokens, conds)
    }

    /**
     * K2: a design-token reference as the value of [type]'s [name] — only
     * where it resolves and its kind is the argument's plain literal kind;
     * otherwise (unknown, private elsewhere, cyclic, a kind mismatch) null,
     * so the call stays RawCode rather than becoming silently wrong.
     */
    private fun tokenArg(type: String, name: String, text: String): PropValue.Token? {
      val token = tokens.lookup(text) ?: return null
      return token.takeIf { tokenFits(LegacyCatalog.propSourceType(type, name, components), litValue(it.value)) }
    }

    /**
     * K4: a string template as the value of [type]'s [name] — only on a String
     * prop or parameter, and only when every embedded expression is a grammar
     * reference ([templateRef]); otherwise null (the call stays RawCode).
     */
    private fun templateArg(type: String, name: String, ve: KtExpression, itemScope: Set<String>): PropValue.Template? {
      if (LegacyCatalog.propSourceType(type, name, components) != "String") return null
      return TemplateSyntax.parse(ve) { templateRef(it, itemScope) }
    }

    /**
     * K4: a reference inside a template — a binding (a screen field `b.x`, an
     * item field `item.x`, a component parameter) or a design token of a
     * literal kind. Anything else (`${a + b}`, `${x.uppercase()}`, a literal)
     * is not grammar.
     */
    private fun templateRef(e: KtExpression, itemScope: Set<String>): PropValue? =
      indexRef(e) ?: scalarItemRef(e, itemScope) ?: templateRefValue(e, itemScope)

    /**
     * MS4-29f: a template part that is the bare name of a lazy block's item whose list is a declared scalar list (`List<String>`,
     * `Int`, `Long`, `Boolean`: the types a template prints alike on the device and in the preview). A member or call on it is not read.
     */
    private fun scalarItemRef(e: KtExpression, itemScope: Set<String>): PropValue? {
      val name = (e as? org.jetbrains.kotlin.psi.KtNameReferenceExpression)?.getReferencedName() ?: return null
      return PropValue.Bind(name).takeIf { name in itemScope && name in itemScalarTypes }
    }

    /**
     * MS4-29e: a template part over a lazy block's or a pager's Int index: the bare name, or arithmetic over it and Int literals
     * (`index + 1`, `page * 2`). Any other name or operand is not read here (null).
     */
    private fun indexRef(e: KtExpression): PropValue? {
      if (indexNames.isEmpty()) return null
      val t = e.text.trim()
      if (t in indexNames) return PropValue.Bind(t)
      val read = ArithSyntax.readInt(e) { x ->
        val n = x.text.trim()
        if (n in indexNames) {
          ArithSyntax.Operand(PropValue.Bind(n), null)
        } else {
          ArithSyntax.Operand(null, "`${n.oneLine()}` is not an index or an Int literal (a template over an index reads those only)")
        }
      }
      return (read as? ArithRead.Ok)?.value?.takeIf { it is PropValue.Arith }
    }

    private fun templateRefValue(e: KtExpression, itemScope: Set<String>): PropValue? =
      when (val v = parseValue(e, ctx, itemScope, componentNames)) {
        // K4: only a type the device (Kotlin/JS) and the preview print alike — never a
        // Double/Float (`1` vs `1.0`) or a nullable value (`null` vs nothing).
        is PropValue.Bind -> {
          val type = declaredType(v)
          if ('.' in v.field && v.field.substringBefore('.') in itemScalarTypes) {
            // MS4-29f: `name.length` of a `List<String>` item is a member of a String, not a field the item type could declare.
            null.also { templateWhy = "a template does not read `${e.text.trim()}`: `${v.field.substringBefore('.')}` is a ${itemScalarTypes[v.field.substringBefore('.')]} item, not a record with fields" }
          } else if (dev.keliver.portal.templateRefTypeFits(type)) {
            v
          } else {
            null.also { templateWhy = refusedRefWhy(e.text.trim(), type!!) }
          }
        }
        null -> tokens.lookup(e.text)
        else -> null
      }

    /** K4: why a screen field spelled [ref] (`b.x`) has no readable type, when the screen's interface does not list it. */
    private fun screenUnknownWhy(ref: String): String? {
      val screen = ctx as? NameCtx.Screen ?: return null
      if (ref.substringBefore('.') != screen.bindingsParam || ref.substringAfter('.') in screen.fieldTypes) return null
      return screen.unknownWhy
    }

    /** K4: why a template does not read the reference spelled [ref], declared [type]. */
    private fun refusedRefWhy(ref: String, type: String): String = when {
      type == UNKNOWN_TYPE ->
        "a template does not read `$ref`: " +
          (screenUnknownWhy(ref) ?: "its type is not declared where ingest reads it (a property without a type, or inherited from a type in another file)") +
          " — only a String, Int, Long or Boolean prints alike on the device and in the preview"
      else -> "a template does not read `$ref`, declared $type — only a String, Int, Long or Boolean prints alike on the device and in the preview"
    }

    /**
     * K4: the declared type of a binding — a screen field's in the Bindings
     * interface, a component parameter's, an item field's in its item type;
     * [UNKNOWN_TYPE] when it cannot be read; null when undeclared (an item
     * type not declared in this file, a field contract write-back adds).
     */
    private fun declaredType(b: PropValue.Bind): String? = when {
      b.field in itemScalarTypes -> itemScalarTypes[b.field]
      '.' in b.field -> itemTypes[b.field.substringBefore('.')]?.typeOf(b.field.substringAfter('.'))
      ctx is NameCtx.Screen -> ctx.fieldTypes[b.field] ?: ctx.undeclared
      ctx is NameCtx.Component -> ctx.paramTypes[b.field]
      else -> null
    }

    /** MS4-29e: whether `items(`[source]`)` counts: an Int literal, a field declared Int, or a `size`/`count()`. */
    private fun isCountSource(source: String): Boolean = when {
      Regex("^\\d+$").matches(source) -> true
      Regex("\\.(size|count\\(\\))$").containsMatchIn(source) -> true
      else -> (parseValue(PsiEnv.factory.createExpression(source), ctx) as? PropValue.Bind)?.let(::declaredType)?.removePrefix("kotlin.") == "Int"
    }

    /** MS4-29f: the element type of the list field [items] when it is a scalar a template prints alike on the device and in the preview. */
    private fun scalarElementType(items: String): String? {
      val listType = when (ctx) {
        is NameCtx.Screen -> ctx.fieldTypes[items]
        is NameCtx.Component -> ctx.paramTypes[items]
      }
      return listElementName(listType)?.takeIf { it in setOf("String", "Int", "Long", "Boolean") }
    }

    /** K4: the members of the element type of the list field [items], when that type is declared in this file. */
    private fun itemMemberTypes(items: String): MemberTypes? {
      val listType = when (ctx) {
        is NameCtx.Screen -> ctx.fieldTypes[items]
        is NameCtx.Component -> ctx.paramTypes[items]
      }
      val cls = listElementName(listType)?.let(typeDecls::get) ?: return null
      return memberTypes(cls, typeDecls)
    }

    /**
     * K4: `listOf(…)` as the value of a catalogued widget's `List<Int>` /
     * `List<String>` prop — each element a literal or a design token of the
     * element kind, or a binding. A list of literals is the plain literal.
     */
    private fun listArg(type: String, name: String, ve: KtExpression, itemScope: Set<String>): PropValue? {
      if (widgetSpec(type) == null) return null
      val tag = listKindOf(LegacyCatalog.propSourceType(type, name, components)) ?: return null
      val element = listElementType(tag)
      val items = ListSyntax.elements(ve)?.map { e ->
        val lit = parseLiteral(e.text.trim())
        when {
          lit != null -> lit.takeIf { it.tag == (if (tag == "ls") "s" else "i") } ?: return null
          // A bound element is declared as the element type, if at all.
          else -> (parseValue(e, ctx, itemScope, componentNames) as? PropValue.Bind)
            ?.let { b -> b.takeIf { declaredType(b)?.takeIf { it != UNKNOWN_TYPE }?.let { plainType(it) == element } ?: true } ?: return null }
            ?: tokens.lookup(e.text)?.takeIf { tokenFits(element, litValue(it.value)) }
            ?: return null
        }
      } ?: return null
      return dev.keliver.portal.document.canonicalValue(PropValue.ListOf(tag, items))
    }

    /**
     * K3: `if (<condition>) A else B` as the value of [type]'s [name] — the
     * condition in the grammar ([parseCond]) and each branch a value the
     * argument takes by itself (a literal, token, bind or action) or `null`.
     * A branch never nests another `if`; a lambda branch is written in
     * parentheses or as a reference (a bare `{ … }` would be the if's block).
     */
    private fun conditionalArg(type: String, name: String, ve: KtExpression, itemScope: Set<String>): PropValue.Conditional? {
      val ifExpr = ve as? KtIfExpression ?: return null
      val cond = cond(ifExpr.condition?.text ?: return null, itemScope) ?: return null
      fun branch(e: KtExpression?): Pair<Boolean, PropValue?> {
        val x = (e as? KtParenthesizedExpression)?.expression ?: e ?: return false to null
        if (x is KtIfExpression || x is KtBlockExpression) return false to null
        if (x.text.trim() == "null") return true to null
        val v = parseValue(x, ctx, itemScope, componentNames) ?: tokenArg(type, name, x.text)
          ?: templateArg(type, name, x, itemScope) ?: arithArg(type, name, x, itemScope) ?: return false to null
        return true to v
      }
      val (okT, whenTrue) = branch(ifExpr.then)
      val (okF, whenFalse) = branch(ifExpr.`else`)
      if (!okT || !okF || (whenTrue == null && whenFalse == null)) return null
      if ((whenTrue == null || whenFalse == null) && !nullFits(type, name)) return null
      return cond.toConditional(whenTrue, whenFalse)
    }

    /**
     * K7: an arithmetic value of [type]'s [name] — an Int expression where
     * source takes an Int (a widget's Int prop, a component's Int
     * parameter), a derived Int local read whole, or an Int used as a Dp on
     * a catalogued widget's Dp prop. Null when it is none ([arithWhy] says
     * why, when it is arithmetic outside the grammar).
     */
    private fun arithArg(type: String, name: String, ve: KtExpression, itemScope: Set<String>): PropValue? {
      val read = when (LegacyCatalog.propSourceType(type, name, components)) {
        "Int" -> {
          if (ctx is NameCtx.Component) intLocals[ve.text.trim()]?.let { return it }
          ArithSyntax.readInt(ve, operands(itemScope, dp = false))
        }
        "Dp" -> if (widgetSpec(type) != null) ArithSyntax.readDp(ve, operands(itemScope, dp = true)) else return null
        else -> return null
      }
      return when (read) {
        is ArithRead.Ok -> read.value
        is ArithRead.No -> null.also { arithWhy = read.why }
        ArithRead.NotArith -> null
      }
    }

    /**
     * K7: an operand of an arithmetic value in this body — a binding of an
     * Int field (a screen field the Bindings interface declares `Int`, or
     * does not declare: the contract types it; an item field; a component
     * parameter declared `Int`), an Int design token, or (a component) a
     * derived Int local, inlined. A type ingest cannot read is accepted where
     * the expression is an Int (`fontSize = b.x / 2` compiles only for an
     * Int-like `x`) but not as a Dp (`b.x.dp` compiles for a Double too).
     */
    private fun operands(
      itemScope: Set<String>,
      dp: Boolean,
      readOnly: Set<String> = emptySet(),
      known: Map<String, PropValue> = intLocals,
    ): ArithSyntax.Operands = ArithSyntax.Operands { e ->
      val t = e.text.trim()
      val shown = t.oneLine()
      fun no(why: String) = ArithSyntax.Operand(null, why)
      if (ctx is NameCtx.Component && t !in itemScope) {
        known[t]?.let { return@Operands ArithSyntax.Operand(it, null) }
        if (t in readOnly) return@Operands no("it reads the local `$t`: a derived local reads only parameters (locals stay flat)")
        if (t in pendingLocals) return@Operands no("`$t` is used before its definition (its `val $t = …` comes after this use)")
        if (t in locals) return@Operands no("`$t` is a derived Boolean local, not an Int")
      }
      when (val v = parseValue(e, ctx, itemScope, componentNames)) {
        is PropValue.Bind -> {
          val declared = declaredType(v)
          val unreadable = declared == UNKNOWN_TYPE || (declared == null && '.' in v.field)
          when {
            unreadable && dp -> no(
              "the type of `$shown` is not readable here (" +
                (screenUnknownWhy(t) ?: "its type is not declared where ingest reads it") + "): an Int used as a Dp reads only a field declared Int",
            )
            unreadable || declared == null -> ArithSyntax.Operand(v, null)
            plainType(declared) == "Int" -> ArithSyntax.Operand(v, null)
            else -> no("`$shown` is declared $declared, not an Int (only Int arithmetic is grammar: Kotlin computes a Long, a Double or a Float otherwise, and a nullable value does not compute)")
          }
        }
        null -> tokens.lookup(t)?.let { tok ->
          if (tok.value.tag == "i") {
            ArithSyntax.Operand(tok, null)
          } else {
            no("design token ${tok.ref} is not an Int (an operand is an Int)")
          }
        } ?: no("`$shown` is not an Int operand (an Int literal, an Int binding or parameter, or an Int design token; a call or any other expression is not grammar)")
        else -> no("`$shown` is not an Int operand")
      }
    }

    /** K7: a derived Int local's expression — an Int expression over parameters, or one Int parameter — or why not. */
    private fun intLocal(init: KtExpression): Pair<PropValue?, String?> {
      val ops = operands(emptySet(), dp = false, readOnly = (locals.keys + intLocals.keys).toSet(), known = emptyMap())
      return when (val r = ArithSyntax.readInt(init, ops)) {
        is ArithRead.Ok -> r.value to null
        is ArithRead.No -> null to r.why
        ArithRead.NotArith -> if (ArithSyntax.intLiteral(init) != null) {
          null to "a derived Int local reads a parameter (`${init.text.oneLine()}` is a literal: write it where it is used)"
        } else {
          val o = ops.read(init)
          (o.value as? PropValue.Bind)?.let { it to null } ?: (null to (o.why ?: "`${init.text.oneLine()}` is not an Int expression"))
        }
      }
    }

    /** K6: why a derived local (`active`, `!active`) is not an argument's value by itself. */
    private fun localValueWhy(text: String): String? {
      val n = text.trim().removePrefix("!").trim()
      if (n !in locals && n !in pendingLocals) return null
      if (n in intLocals) return null
      return "a derived local is read only in a condition (`if ($n) A else B`, or `if ($n) { … }`), not as a value"
    }

    /**
     * `if (<condition>) { … }` with an optional `else { … }` (K3) — the
     * condition's every term over a screen binding `b.x` or a component
     * parameter (never an item field: a Condition's fields are screen
     * contract members). An `else if` chain is not grammar.
     */
    private fun recognizeCondition(expr: KtExpression): Triple<Cond, List<KtExpression>, KtBlockExpression?>? {
      val ifExpr = expr as? KtIfExpression ?: return null
      val cond = cond(ifExpr.condition?.text ?: return null, emptySet()) ?: return null
      if (cond.terms.any { '.' in it.field }) return null
      val block = ifExpr.then as? KtBlockExpression ?: return null
      val elseBlock = when (val e = ifExpr.`else`) {
        null -> null
        is KtBlockExpression -> e
        else -> return null
      }
      return Triple(cond, block.statements, elseBlock)
    }

    /**
     * K3: whether `null` is a value of [type]'s [name] — the rule edits apply
     * too: a catalog widget's event (every catalog event is nullable), or a
     * project component parameter whose declared type is nullable.
     */
    private fun nullFits(type: String, name: String): Boolean {
      widgetSpec(type)?.let { return name in it.events }
      return isNullableType(components.spec(type)?.paramTypes?.get(name))
    }

    /** Why [expr] — not a widget, component or grammar construct — is RawCode. */
    private fun rawReason(expr: KtExpression, call: KtCallExpression?, type: String?): String = when {
      expr is KtIfExpression -> {
        val c = expr.condition?.text?.oneLine()
        val why = expr.condition?.text?.let { (reader().read(it) as? CondRead.No)?.why }
        when {
          why != null -> why
          expr.`else` is KtIfExpression -> "`else if` chains are outside the portal grammar (nest an `if` in the else block)"
          else -> "`if (${c ?: "…"})` needs block branches `{ … }`"
        }
      }
      call != null && type != null -> "`$type(…)` is not a widget or project component"
      else -> "`${expr.text.oneLine()}` is not a widget call or grammar construct"
    }
  }

  /** Extracts (items, itemVar, body) from `b.items.forEach {..}` or a bare `items.forEach {..}`. */
  private fun recognizeRepeat(expr: KtExpression, ctx: NameCtx): Triple<String, String, List<KtExpression>>? {
    val dot = expr as? KtDotQualifiedExpression ?: return null
    val recv = dot.receiverExpression.text.trim()
    val items = when (ctx) {
      // A kind's route has no list to repeat over: its fields are read as text only.
      is NameCtx.Screen -> ctx.bindingsParam?.takeIf { !ctx.nullableRoute }?.let {
        Regex("^${Regex.escape(it)}\\.([A-Za-z_][A-Za-z0-9_]*)$").find(recv)?.groupValues?.get(1)
      }
      is NameCtx.Component -> recv.takeIf { it in ctx.valueParams }
    } ?: return null
    val call = dot.selectorExpression as? KtCallExpression ?: return null
    if (call.calleeExpression?.text != "forEach") return null
    val lambda = call.lambdaArguments.firstOrNull()?.getLambdaExpression() as? KtLambdaExpression ?: return null
    val itemVar = lambda.valueParameters.firstOrNull()?.name ?: "it"
    val body = lambda.bodyExpression?.statements ?: return null
    return Triple(items, itemVar, body)
  }

  private fun rawNode(expr: KtExpression, nextTemp: () -> Handle): DocNode.RawCode {
    val text = expr.text
    val hint = when {
      text.startsWith("if") || text.startsWith("when") -> "condition"
      ".forEach" in text || text.startsWith("for ") || text.startsWith("repeat") -> "loop"
      "remember" in text || "LaunchedEffect" in text -> "effect"
      else -> null
    }
    return DocNode.RawCode(nextTemp(), text, hint)
  }

  /** Literal / bind / action argument expressions. Null = not in the grammar. */
  private fun parseValue(
    expr: KtExpression,
    ctx: NameCtx,
    itemScope: Set<String> = emptySet(),
    componentNames: Set<String> = emptySet(),
  ): PropValue? {
    val t = expr.text.trim()
    // ── Component mode: bare parameter names are the binds/actions. ──
    if (ctx is NameCtx.Component) {
      if (t in ctx.valueParams) return PropValue.Bind(t)
      // `onClick = onClick` (event passed through) / `{ onClick() }` / `{ onClick(it) }`.
      if (t in ctx.eventParams) return PropValue.Action(t)
      Regex("^\\{\\s*([A-Za-z_][A-Za-z0-9_]*)\\(\\)\\s*}$").find(t)?.let {
        if (it.groupValues[1] in ctx.eventParams) return PropValue.Action(it.groupValues[1])
      }
      Regex("^\\{\\s*([A-Za-z_][A-Za-z0-9_]*)\\(it\\)\\s*}$").find(t)?.let {
        if (it.groupValues[1] in ctx.eventParams) return PropValue.Action(it.groupValues[1], arg = "it")
      }
      Regex("^\\{\\s*([A-Za-z_][A-Za-z0-9_]*)\\((.+)\\)\\s*}$", RegexOption.DOT_MATCHES_ALL).find(t)?.let { m ->
        val raw = m.groupValues[2].trim()
        if (m.groupValues[1] in ctx.eventParams && parseLiteral(raw) != null) {
          return PropValue.Action(m.groupValues[1], arg = raw)
        }
      }
      // item.subfield inside a Repeat, then literals — shared tail below.
      Regex("^([A-Za-z_][A-Za-z0-9_]*)\\.([A-Za-z_][A-Za-z0-9_]*)$").find(t)?.let { m ->
        if (m.groupValues[1] in itemScope) return PropValue.Bind("${m.groupValues[1]}.${m.groupValues[2]}")
      }
      return parseLiteral(t)
    }
    val bindingsParam = (ctx as NameCtx.Screen).bindingsParam
    // b.field / b::action / { b.action() }
    if (bindingsParam != null && ctx.nullableRoute) {
      // NF5 B2: a kind's route is `A?`, and ONE spelling is read in each place, the one the writer spells there: in the data
      // branch (`if (route == null) … else { HERE }`) the smart-cast `route.x`; everywhere else `route?.x ?: ""`. Any other
      // spelling (`route?.x` without a default, `route.x` outside the data branch) is code: written back it would change.
      val field = "([A-Za-z_][A-Za-z0-9_]*)"
      val re = if (KindSyntax.inDataBranch(expr, bindingsParam)) {
        "^${Regex.escape(bindingsParam)}\\.$field$"
      } else {
        "^${Regex.escape(bindingsParam)}\\?\\.$field\\s*\\?:\\s*\"\"$"
      }
      Regex(re).find(t)?.let { return PropValue.Bind(it.groupValues[1]) }
    } else if (bindingsParam != null) {
      Regex("^${Regex.escape(bindingsParam)}\\.([A-Za-z_][A-Za-z0-9_]*)$").find(t)
        ?.let { return PropValue.Bind(it.groupValues[1]) }
      Regex("^${Regex.escape(bindingsParam)}::([A-Za-z_][A-Za-z0-9_]*)$").find(t)
        ?.let { return PropValue.Action(it.groupValues[1]) }
      // `{ _ -> b.x() }`: the exporter's form for an event whose payload the action ignores.
      Regex("^\\{\\s*(?:_\\s*->\\s*)?${Regex.escape(bindingsParam)}\\.([A-Za-z_][A-Za-z0-9_]*)\\(\\)\\s*}$").find(t)
        ?.let { return PropValue.Action(it.groupValues[1]) }
      // P2: single-arg actions — { b.name(it) } (event payload) and
      // { b.name(item.field) } (item-scoped data, e.g. a row id).
      Regex("^\\{\\s*${Regex.escape(bindingsParam)}\\.([A-Za-z_][A-Za-z0-9_]*)\\(it\\)\\s*}$").find(t)
        ?.let { return PropValue.Action(it.groupValues[1], arg = "it") }
      Regex("^\\{\\s*${Regex.escape(bindingsParam)}\\.([A-Za-z_][A-Za-z0-9_]*)\\(([A-Za-z_][A-Za-z0-9_]*)\\.([A-Za-z_][A-Za-z0-9_]*)\\)\\s*}$").find(t)
        ?.let { m ->
          if (m.groupValues[2] in itemScope) {
            return PropValue.Action(m.groupValues[1], arg = "${m.groupValues[2]}.${m.groupValues[3]}")
          }
        }
      // P1-4: LITERAL action args — { b.open("ROUTE") } / { b.pick(3) } — the
      // commonest idiom in ported native code. The arg keeps its SOURCE text so
      // export/write-back stay byte-identical. Also matches the `{ _ -> ... }`
      // form the exporter emits when the event has an ignored payload param.
      Regex("^\\{\\s*(?:_\\s*->\\s*)?${Regex.escape(bindingsParam)}\\.([A-Za-z_][A-Za-z0-9_]*)\\((.+)\\)\\s*}$", RegexOption.DOT_MATCHES_ALL).find(t)
        ?.let { m ->
          val raw = m.groupValues[2].trim()
          if (parseLiteral(raw) != null) return PropValue.Action(m.groupValues[1], arg = raw)
        }
    }
    // P1-B: item.subfield inside a Repeat → an item-scoped Bind ("item.subfield").
    Regex("^([A-Za-z_][A-Za-z0-9_]*)\\.([A-Za-z_][A-Za-z0-9_]*)$").find(t)?.let { m ->
      if (m.groupValues[1] in itemScope) return PropValue.Bind("${m.groupValues[1]}.${m.groupValues[2]}")
    }
    return parseLiteral(t)
  }

  internal fun parseLiteral(t: String): PropValue.Lit? = when {
    t == "true" -> PropValue.Lit("b", b = true)
    t == "false" -> PropValue.Lit("b", b = false)
    Regex("^-?\\d+$").matches(t) -> PropValue.Lit("i", i = t.toInt())
    Regex("^-?\\d*\\.\\d+$").matches(t) -> PropValue.Lit("d", d = t.toDouble())
    // A template, raw string or concatenation is not a literal (null -> preserved as code).
    t.length >= 2 && t.startsWith('"') && t.endsWith('"') ->
      dev.keliver.portal.parseKotlinStringLiteral(t)?.let { PropValue.Lit("s", s = it) }
    // A Dp: `Dp(16.0)`, or (K1) `16.dp` / `16.5.dp`. `Dp(16)` does not compile (Dp takes a Double).
    t.startsWith("Dp(") || t.endsWith(".dp") -> MarginSyntax.parseDp(t)?.let { PropValue.Lit("d", d = it) }
    t.startsWith("listOf(") && t.endsWith(")") -> parseList(t.removePrefix("listOf(").removeSuffix(")"))
    t.startsWith("Constraint.") -> PropValue.Lit("i", i = if (t.endsWith("Fill")) 1 else 0)
    t.startsWith("CrossAxisAlignment.") -> enumLit(t, listOf("Start", "Center", "End", "Stretch"))
    t.startsWith("MainAxisAlignment.") -> enumLit(t, listOf("Start", "Center", "End", "SpaceBetween", "SpaceAround", "SpaceEvenly"))
    t.startsWith("Overflow.") -> PropValue.Lit("i", i = if (t.endsWith("Scroll")) 1 else 0)
    else -> null
  }

  private fun enumLit(t: String, names: List<String>): PropValue.Lit? =
    names.indexOf(t.substringAfterLast('.')).takeIf { it >= 0 }?.let { PropValue.Lit("i", i = it) }

  private fun parseList(inner: String): PropValue.Lit? {
    val items = inner.split(',').map { it.trim() }.filter { it.isNotEmpty() }
    if (items.isEmpty()) return PropValue.Lit("li", li = emptyList())
    return when {
      items.all { it.length >= 2 && it.startsWith('"') && it.endsWith('"') } -> {
        // STRING_LIST ("ls"): listOf("A", "B") — commas inside strings aren't in
        // the exporter's output grammar, so the simple split is round-trip safe.
        PropValue.Lit("ls", ls = items.map { dev.keliver.portal.parseKotlinStringLiteral(it) ?: return null })
      }
      items.all { it.endsWith("f") } -> {
        val floats = items.map { it.removeSuffix("f").toFloatOrNull() ?: return null }
        PropValue.Lit("lf", lf = floats)
      }
      else -> {
        val ints = items.map { it.toIntOrNull() ?: return null }
        PropValue.Lit("li", li = ints)
      }
    }
  }

  /**
   * "Modifier.padding(8).animateContentSize()" → {"Padding.allDp": 8, "AnimateContentSize": true}.
   * [parentType] is the node's layout parent (null = none): scoped layout
   * modifiers (`flex`, `margin`, `size(Dp, Dp)`, …) only resolve under a
   * parent that is one of their scopes. Null = not in the grammar.
   */
  internal fun parseModifierChain(
    text: String,
    parentType: String? = null,
    tokens: TokenLookup? = null,
    conds: CondParser? = null,
  ): Map<String, PropValue>? {
    val segments = ModifierChain.segments(text) ?: return null
    val resolved = ModifierChain.resolve(segments, parentType, tokens, conds) ?: return null
    val out = LinkedHashMap<String, PropValue>()
    resolved.forEach { out += it.props }
    return out
  }
}
