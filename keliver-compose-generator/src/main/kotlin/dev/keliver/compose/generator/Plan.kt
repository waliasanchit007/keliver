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

/** What the generator does with one declaration. */
sealed interface Plan {
  val decl: DeclInfo

  /** Generated: a wire widget or modifier, a stub, a renderer; [dropped] parameters also get an ERROR overload. */
  data class Generated(
    override val decl: DeclInfo,
    val entry: LockEntry,
    val params: List<Classified>,
    /**
     * For an overload Compose now hides (design §3): the visible overload its renderer calls, with
     * the parameters both share; the hidden one keeps its tags and wire shape but gets no stub.
     */
    val successor: DeclInfo? = null,
  ) : Plan {
    val hidden: Boolean get() = successor != null

    /** The parameters the renderer passes: all, or for a hidden overload those its successor has. */
    val called: List<Classified>
      get() = successor?.let { s -> params.filter { c -> s.params.any { it.name == c.param.name } } } ?: params

    val dropped: List<Classified> get() = params.filter { it.kind == ParamKind.DROP }

    /** The parameters the function the renderer calls has that travel inside the `style` ([ParamKind.CARRIED]); a hidden overload's are its successor's. */
    val carried: List<ParamInfo> get() = (successor ?: decl).let { d -> d.params.filter { "${d.spec}#${it.name}" in TypeMap.carriedParams } }
    val wire: List<Classified> get() = params.filter { it.kind == ParamKind.VALUE || it.kind == ParamKind.EVENT || it.kind == ParamKind.SLOT || it.kind == ParamKind.LAZY }

    /** The windowed content's scope (a lazy list's, a grid's or a pager's, TypeMap.lazyScopes); null when none. */
    val lazyScope: LazyScope?
      get() = params.firstNotNullOfOrNull { c -> lazyScopeOf(c.param.type).takeIf { c.kind == ParamKind.LAZY } }

    /** The state parameter a lazy layout's window follows (`LazyListState`, `LazyGridState`, `PagerState`…). */
    val lazyState: Classified?
      get() {
        val state = lazyScope?.state ?: return null
        return params.firstOrNull { it.param.type.fq == state && it.kind == ParamKind.VALUE }
      }
  }

  /** Not generated: one ERROR stub with Compose's signature and [message]. */
  data class ErrorStub(override val decl: DeclInfo, val params: List<Classified>, val message: String) : Plan
}

class Config(
  val group: String,
  val schemaPackage: String,
  val schemaName: String,
  val dependencies: List<Pair<Int, String>>,
  val declarations: List<String>,
  val errors: List<Pair<String, String>>,
  val typeMessages: Map<String, String>,
  val icons: List<String>,
  val extras: List<String>,
  /**
   * Gate B-e: declarations whose Float, Dp and Color parameters accept an animated reference
   * (`animate*AsState`): the stub sends the target and an `ExtraAnimated` element, and the renderer
   * wraps the argument in the real `animate*AsState`.
   */
  val animated: List<String> = emptyList(),
  /** Hand-written modifiers of the group (`ExtraAnimated`), as [extras] are widgets. */
  val extraModifiers: List<String> = emptyList(),
  /**
   * NF3: declarations that render a scroll container (a scroll modifier, a lazy list). Their
   * renderers add `pressScrollContainer(state, enabled)` (hand-written, next to the press signal's
   * renderer) after the container, so a press inside it waits until it is a tap, not a scroll.
   * Each takes a `state` and may take `enabled` or `userScrollEnabled`.
   */
  val scrollContainers: List<String> = emptyList(),
  /**
   * NF5 B3b follow-up: declarations that take an `onDismissRequest` yet are no window a touch lands in (a tooltip). Every OTHER
   * declaration with an `onDismissRequest` is a window of its own (a menu, a dialog, a sheet): its renderer observes the window's
   * pointers for the host (`observeHostInput`), which the content's root observer never sees (a window is a root of its own).
   */
  val notWindows: List<String> = emptyList(),
  /**
   * Declarations that are a window though they take no `onDismissRequest` (a rich tooltip's popup, an app's own window): the same
   * rule's other half, so a miss is not silent. Listing a declaration in both lists is refused.
   */
  val windows: List<String> = emptyList(),
  /**
   * Declarations that are no window but take back themselves, around their `content` slot (a drawer's sheet, an expanded search bar). A
   * `BackHandler` in that slot is newer than theirs, so it runs first, as in a window: the slot has the same hidden `windowBack` event.
   */
  val contentBack: List<String> = emptyList(),
  /**
   * MS4-03: the schema package of the group whose hand-written host runtime this group's renderers
   * use (`dev.keliver.compose.core`): its applier ([sharedRuntime]), converters and widget base. A
   * group with a base is a set of widgets only (coil's `AsyncImage`): its own modifiers, extras and
   * icons would need a dispatch across groups, which the generator does not have.
   */
  val base: String? = null,
  /**
   * MS4-14c: the schema carries `@ComposeGroup("<group>")`, the marker the baseline-profile rule reads to treat the group's
   * `composeui` package as generated. False for an app's components group (AppComponents.kt): it is not a generated Compose group.
   */
  val composeGroupMarker: Boolean = true,
  /**
   * MS4-03: this group's applier (`applyGenerated`) is public, behind `@RedwoodCodegenApi`, so the
   * renderers of a group based on it ([base]) apply the guest's modifiers as this group's own do.
   */
  val sharedRuntime: Boolean = false,
  /** NF5 A1: the group's frame rules, or null for none (FrameRules.kt). */
  val frameRules: FrameRulesConfig? = null,
  /** The group's drawing layers, or null for none: every member then weighs as plain (DrawingLayers.kt). */
  val drawingLayers: DrawingLayersConfig? = null,
  /**
   * MS4-07: Compose packages the group includes whole. Each public declaration of one that the group
   * does not generate becomes an error stub (ErrorStubs.kt), so no public name there is an
   * "unresolved reference" in a guest.
   */
  val includePackages: List<String> = emptyList(),
  /** MS4-07: curated messages for those stubs, first match wins (by name, or by a type in the signature). */
  val stubMessages: List<StubMessage> = emptyList(),
  /** MS4-07: declarations the desktop jars lack (Android-only) that still fail with a message. */
  val extraStubs: List<ExtraStub> = emptyList(),
  /**
   * Design §60: classes (fully qualified, `*` as in [stubMessages]) a screen makes with a `*Defaults` factory and not with Compose's
   * constructor (`androidx.compose.material3.*Colors`): the constructor is an error stub that names this group's factories.
   */
  val factoryOnly: List<String> = emptyList(),
  /**
   * MS4-43 (G2): host-owned state classes the group exposes as remote objects, each `fq` or
   * `fq#<remember function>` (the factory defaults to `remember<Name>`). RemoteObjectEmit.kt.
   */
  val remoteObjects: List<String> = emptyList(),
  /**
   * MS4-17: remote objects whose proxy and host dispatcher are written by hand (`TextFieldState`: editing is a
   * lambda). A widget parameter of one binds as a generated remote object's does (the wire, the report event),
   * and the renderer takes the real state from `handWrittenRemoteHost` (core-composeui's FoundationRemote.kt)
   * instead of the generated registry. No class is generated.
   */
  val handWrittenRemoteObjects: List<String> = emptyList(),
  /**
   * [remoteObjects] whose `remember*` factory is written by hand, on both sides (`DatePickerState`: its `selectableDates` is a guest
   * interface whose answers are computed ahead). Everything else of the class is generated: the proxy, the tags (`<Name>Tags`, which
   * the guest's factory uses), the host's dispatcher and creator. The creator calls `rememberHost<Name>(wire)` of the group's host
   * package. The lock records every parameter of Compose's factory.
   */
  val handWrittenFactories: List<String> = emptyList(),
  /**
   * §45.9: `<class fq>.<property>|<guest type fq>|<guest decode function>|<host encode function>`: a remote object's field of a type that is
   * not primitive, carried as JSON by the two hand-written functions (a grid's `layoutInfo`). Only a group whose host is core's runtime.
   */
  val jsonFields: List<String> = emptyList(),
  /**
   * §45.9: a lazy list over a `LazyListState` has the event the fields a screen reads of its state come back by
   * (`content.scroll`, [listScrollReport]). Only a group whose host runs remote objects (core) can report them.
   */
  val listFields: Boolean = false,
  /**
   * MS4-47 slice 2 (design §41): `<pkg>.<Owner>:<supertype fq>` entries. The guest's `object <Owner>` (a `*Defaults` object) is written by
   * this group's guest, as an owner of object-member widgets is (§32: one object cannot be declared in two modules), and implements the
   * hand-written interface `<supertype>`, whose members have bodies (`TopAppBarDefaults.pinnedScrollBehavior`, which needs the guest's
   * `TopAppBarState` proxy and so cannot be in keliver-compose-values). The Owner must have a generated member, or no object is written.
   */
  val objectSupertypes: List<String> = emptyList(),
  /**
   * MS4-17: `<declaration spec>#<parameter>` entries left out of the guest's function: the renderer does not
   * pass them, so Compose's own default applies on the host (`TextField(state)`'s `contentPadding`, whose default
   * reads the label's position, and `labelPosition`, whose type is not mirrored). The parameter must have a default.
   */
  val dropParams: List<String> = emptyList(),
  /**
   * Design §46: `<declaration spec>#<parameter>` to the Kotlin expression the host passes for a parameter that stays in the guest's function
   * (Compose's own signature) but never crosses: `interactionSource` (the host owns its press state) and `indication` (always null in the guest).
   */
  val hostConstants: Map<String, String> = emptyMap(),
  /**
   * Design §61: `<declaration spec>#<parameter>` of a widget with a `style`: a nullable parameter (default null) that travels inside that
   * style (`TextStyle.carried`, by the parameter's name) instead of as a property, so nothing on the wire of a released widget changes. The
   * stub calls `dev.keliver.compose.internal.carry<Parameter>`, the renderer `carried<Parameter>`; both are written by hand.
   */
  val carriedParams: List<String> = emptyList(),
  /**
   * MS4-18 remainder (design §32): `<declaration spec>#<parameter>` (a widget) or `<pkg>.<Owner>.<factory>#<parameter>` (a `*Defaults`
   * factory) whose default is a design token of the theme (`NavigationDrawerTokens.ActiveIndicatorShape.value`, internal to Compose).
   * The default is written as the public theme value the token stands for (`MaterialTheme.shapes.…`, `CircleShape`,
   * `MaterialTheme.colorScheme.…`) before anything else reads it, so the parameter crosses (a guest can pass one) instead of being
   * left to the host. Without an entry a token default stays what [dropParams]'s sibling rule makes it: the host's own.
   */
  val themeTokenDefaults: List<String> = emptyList(),
  /**
   * MS4-50 (design §35): `<widget spec>#<parameter>=<default text>` entries that replace a widget parameter's default by text a guest can
   * write and the host reads the same way (`WideNavigationRailItem`'s `iconPosition = WideNavigationRailItemDefaults.iconPositionFor(railExpanded)`,
   * a factory of a call-record type the guest cannot mirror, becomes `if (railExpanded) …Start else …Top`, Compose's own function body).
   * The entry's text names its imports by simple name from the widget's file or `import:<fq>` suffixes (`;import:`-separated).
   * MS4-17f (§30.3): a `;host:<text>` part gives the host renderer's own text where it differs (the renderer has no local for a slot such as
   * `label`, only `p_labelPresent`); the parts after the guest's text (`;host:`, `;import:`) may come in any order ([parseDefaultOverride]).
   * U86: `;host:omit` is for a default that is internal to Compose and has no public text (`DropdownMenu`'s `DefaultMenuProperties`): the
   * guest's text is then a marker that is never sent, and the host calls Compose WITHOUT the argument. A value the app writes is always sent.
   */
  val defaultOverrides: List<String> = emptyList(),
  /**
   * `<lock entry name>#<parameter>` (`GenText1#style`) to the default's text as the generator now writes it, where that is the value the
   * lock records written differently (Compose renamed or respelled it). The lock keeps its text. For another value there is
   * [defaultOverrides]: a default never changes (DefaultsLock.kt).
   */
  val sameDefaults: Map<String, String> = emptyMap(),
  /** `<lock entry name>#<parameter>` to a default that is another value on purpose, with the reason (DefaultsLock.kt). */
  val changedDefaults: Map<String, ChangedDefault> = emptyMap(),
  /**
   * MS4-17f (design §30.3): `<pkg>.<Owner>.<factory>#<parameter>` of a `Color` parameter whose default Compose computes from the theme
   * with arithmetic a guest cannot do (`SwitchDefaults.colors(disabledCheckedThumbColor = onSurface.copy(0.38f).compositeOver(surface))`:
   * a theme colour in the guest is a reference, which has no value to blend). The guest's default is `Color.Unspecified`, "not passed"
   * (sent only when the guest gives another colour), and the host's is Compose's expression, so an unset colour is Compose's own.
   */
  val unspecifiedDefaults: List<String> = emptyList(),
  /**
   * MS4-18 remainder (design §32): `remember*` factories (`<package>.<function>`) of the group's remote objects that also send an
   * enum argument whose default is one of its entries (`rememberSwipeToDismissBoxState(initialValue = Settled)`). Elsewhere such a
   * parameter is left to Compose's default, as it was before.
   */
  val enumDefaultFactories: List<String> = emptyList(),
  /**
   * Design §58: `<package>.<remember function>#<argument>` of the group's remote objects: an `(Enum) -> Boolean` argument
   * (`confirmValueChange`) that the guest asks ahead for every entry and sends the answers of.
   */
  val askedAheadArguments: List<String> = emptyList(),
  /**
   * Design §58: `<class fq>#<remember function>|<argument>=<field>,…|<field>=<field>!=<Entry>,…`: a second `remember*` function of one of
   * [remoteObjects] (`rememberStandardBottomSheetState` of `SheetState`), with the arguments a saved state restores and the Boolean
   * fields that follow from another field before the host's first report (`isVisible=currentValue!=Hidden`). The first argument the
   * class's own factory does not have tells the host which function to call; it is always sent.
   */
  val moreFactories: List<String> = emptyList(),
  /**
   * Design §58: `<class fq>|<remember function>|<argument>:<remote object fq>|<argument>:<type fq>…`: a state class that only holds others
   * (`BottomSheetScaffoldState`: a `SheetState` and a `SnackbarHostState`). A widget's parameter of it crosses as its first part, a
   * remote object of the group; the guest's class and its `remember*` function are written by hand (`remote`, `onHostReport`). A slot that
   * takes another part (`snackbarHost: (SnackbarHostState) -> Unit`) is called by the guest with the one of the state it passed.
   */
  val stateHolders: List<String> = emptyList(),
  /**
   * Design §58: members of a generated remote object whose two ends are written by hand, because what crosses is not the member's own
   * type (`SnackbarHostState.currentSnackbarData`: an object with functions). The generator keeps the tag, the lock line and the dispatch.
   */
  val handWrittenMembers: List<HandWrittenMember> = emptyList(),
  /**
   * Design §58: constants of a `*Defaults` object (`<package>.<Owner>Defaults.<name>`) that only a hand-written function's default names
   * (`SnackbarDefaults.actionColor`), as if a generated parameter's default named them.
   */
  val extraConstants: List<String> = emptyList(),
  /**
   * Platform locals slice (design §45.8): remote-object COMMANDS (`pkg.Owner.name`) that also send an enum argument whatever its default
   * is, copied from the source as written (`showSnackbar(duration = if (actionLabel == null) Short else Indefinite)`). The host takes
   * the argument as optional: a bundle from before it was sent (no key) is the command called without it, so Compose's own default.
   */
  val enumDefaultCommands: List<String> = emptyList(),
  /**
   * Design §45.8: arguments with a default the guest cannot copy, of a remote object's command (`pkg.Owner.name#argument`) or factory
   * (`pkg.rememberX#argument`). The guest's is nullable: left out (null) nothing is sent and the host makes the call without it, so
   * Compose's own default stands. A command's may also be an `AnimationSpec<Float>`. One per function, counting [enumDefaultCommands].
   */
  val optionalArguments: List<String> = emptyList(),
  /**
   * Arguments the guest's function does not have, of a remote object's factory, generated or hand-written (`pkg.rememberX#argument`), or
   * command (`pkg.Owner.name#argument`), each with its reason: a generated one's KDoc gives it, and a factory's is in the guide.
   */
  val droppedArguments: Map<String, String> = emptyMap(),
  /**
   * MS4-18 remainder (design §32): public enums (`androidx.compose.material3.SwipeToDismissBoxValue`) a widget's event may carry
   * (`SwipeToDismissBox.onDismiss`). The value crosses as the entry's name and the guest's stub reads it back to the guest's copy
   * of the enum, which a remote object of the group declares ([remoteObjects]: the same rule as a state's enum field, G2).
   */
  val eventEnums: List<String> = emptyList(),
  /** §50: a library's value an event carries → the class of keliver-compose-values that carries it ([TypeMap.eventValues]). */
  val eventValues: Map<String, String> = emptyMap(),
  /**
   * MS4-17 (H1): declarations (`TextField(value: String, onValueChange, …)`) whose renderer keeps the field's text
   * on the host and reconciles it with the guest's `value` (core-composeui's `TextValueReconciler.kt`), because the
   * guest answers a message later and Compose's `String` overload would redraw the old text under the next
   * keystroke. The renderer calls the `TextFieldValue` overload of the same function.
   */
  val reconcileStringValue: List<String> = emptyList(),
  /**
   * MS4-17d (design §30): Compose types whose values cross as G1 call records when a widget takes one as its
   * own parameter (`KeyboardOptions`, `VisualTransformation`). Each must be one of the values' `widgetAliases`
   * (its widget-API name is a typealias the values module generates); a group with a base may not list any.
   */
  val callRecordTypes: List<String> = emptyList(),
  /**
   * MS4-17h (design §40): `*Defaults` objects (`androidx.compose.material3.TooltipDefaults`) the values owner writes into its GUEST
   * module (keliver-compose-core-compose) instead of keliver-compose-values, because one of their factories takes a call record
   * (`TooltipAnchorPosition`), whose mirror and `callRecordWire` that module sees and values does not (the calls module depends on
   * values). The object's factories keep their tags in the values owner's lock; nothing on the wire changes.
   */
  val guestDefaultsOwners: List<String> = emptyList(),
  /**
   * MS4-17h (design §40): scopes a group WITH a base declares itself (`androidx.compose.material3.ExposedDropdownMenuBoxScope`), because
   * its members are this group's own declarations (a member widget, a scoped modifier) that no base's guest has. The group writes the
   * scope's mirror interface, its instance and its schema marker; the base declares nothing of it.
   */
  val ownScopes: List<String> = emptyList(),
  /**
   * MS4-51b (design §37): the group's widget and modifier parameters of a per-frame lambda shape the binding serves
   * ([TypeMap.perFrame]: `() -> Float`, `Density.() -> IntOffset`) cross as their probed form instead of being error
   * stubs. The guest's probe is keliver-compose-values'; the host's evaluator is core's runtime, so a group with a base
   * may not set it.
   */
  val perFrameBindings: Boolean = false,
  /**
   * §46: `WindowInsets` is a mirrored type of this group: the guest describes an inset (`keliver-compose-values`' class), the host's Compose
   * resolves it. Only for a group whose guest module sees the values module (core and the groups based on it).
   */
  val windowInsets: Boolean = false,
  /**
   * §46b: a group based on one that renders `ExtraInteraction` (core): its widgets' `interactionSource` is accepted too. Core says so
   * with `"Interaction"` in its `extraModifiers`, which a based group does not list.
   */
  val interactionSources: Boolean = false,
  /**
   * MS4-51b slice 2a (design §37.1): the remote objects' members that are per-frame inputs, each
   * `<class>#<member>=<lo>..<hi>;<usual lo>..<usual hi>` (a `Float` field by its name, or a no-argument `Float` function
   * that is a field in disguise by `name()`, as `requireOffset()`): the field's domain and usual range, which the probe
   * ladders over. Each is a `types` line of the class's lock entry (`@perFrame.<member>`), so a change is refused.
   */
  val perFrameFields: List<String> = emptyList(),
  /**
   * SIZE_OPTIONS step 3: declarations this group gave to another group before the freeze, each
   * `widget <spec>` or `remote <fq>` and the group that owns it now. The lock drops the entry and records
   * the move ([LockBuilder.move]); a frozen lock refuses it. The declaration is no longer in
   * [declarations] or [remoteObjects].
   */
  val moved: List<MovedDecl> = emptyList(),
  /**
   * MS4-18 (design §29): widgets of an optional group based on this one (`DatePicker(…)` in material3-pickers), by
   * their spec as the group lists them. This group (the values owner, core) resolves their parameters' defaults as it
   * does a [moved] widget's, so it writes the `*Defaults` factories they name (the guest stubs in keliver-compose-values,
   * the host replay, the lock entries) and the group only names them (`--factories-lock`). Every factory-made type such a
   * widget takes gets a public converter (as [publicConverters] lists by hand). A factory that no widget of this group takes
   * must then have a [corpusExempt] entry with its reason: its samples are the group's.
   */
  val factoriesOf: List<String> = emptyList(),
  /**
   * A suffix for the guest's file names (`Generated<suffix>.kt`, `GeneratedRemote<suffix>.kt`) when the
   * group writes into a guest package another group's module also writes (the optional material3 groups
   * and core, both in `dev.keliver.compose.material3`): two modules with the same file name in one
   * package would be one JVM facade class each, and clash in an app that links both.
   */
  val guestFileSuffix: String = "",
  /**
   * Factory-made types (`androidx.compose.material3.TimePickerColors`) whose host converter (`toCompose`) is public behind
   * `@RedwoodCodegenApi` instead of internal, because a renderer of a group based on this one takes the type.
   */
  val publicConverters: List<String> = emptyList(),
  /**
   * MS4-05a: the group writes a same-source corpus (CorpusEmit.kt) and its coverage report. Off when
   * the config has no `corpus` object.
   */
  val corpus: Boolean = false,
  /** MS4-05a: declarations (by spec) that get no sample, each with its reason (a row of the report). */
  val corpusExempt: List<Pair<String, String>> = emptyList(),
  /**
   * MS4-17b (design §31): `*Defaults` members the guest computes itself (`SegmentedButtonDefaults.itemShape`), by
   * `<owner fq>.<member>`, each one of [GuestComputedDefaults.known]; the values owner writes them into the owner's object.
   */
  val guestComputedDefaults: List<String> = emptyList(),
  /**
   * MS4-17b (design §31): `*Defaults` factories no parameter default names, by `<owner fq>.<function>`, generated as if one
   * did: the only makers of a required parameter's type (TooltipBox's `positionProvider`, which
   * `TooltipDefaults.rememberPlainTooltipPositionProvider()` makes). The values owner writes them; a group with a base
   * that takes the type lists them too, to name the owner's (its corpus samples them), and may list only ones the owner's
   * lock has (`--factories-lock`, as for any factory it names).
   */
  val extraFactories: List<String> = emptyList(),
  /**
   * MS4-20c (design §36): top-level functions (`<package>.<name>`, every overload) the guest writes by hand, so the group
   * writes no error stub for them: a stub twin of a hand-written function shadows it where a call names the package by
   * import (`togetherWith`'s `Any?` twin won over the real infix one).
   */
  val handWrittenFunctions: List<String> = emptyList(),
  /**
   * MS4-48 slice 1 (design §42.2): scope types whose guest instance is made per call by a hand-written composable, instead of
   * the shared `<Scope>Instance` object: `<scope fq>` to `<package>.<function>`, where the function is
   * `@Composable fun <function>(content: @Composable (<Scope>) -> Unit)`. A slot that gives the scope is composed inside the
   * function's lambda, so every call has its own scope object (the identity a shared element's `animatedVisibilityScope`
   * names) and the function may provide the call's place in the composition (a stack of enclosing scopes). The interface is
   * still generated; no `<Scope>Instance` is written for it. Only for a group without a base.
   */
  val scopeWrappers: Map<String, String> = emptyMap(),
  /**
   * MS4-05b: declarations (by spec) whose same-source samples are hand-written in another module's tests
   * (coil's: keliver-compose-coil-composeui's CoilSameSourceTest, with a fake image loader), not generated
   * into core's corpus. The report names the test and its sample ids; the row is covered, not exempt.
   */
  val corpusCoveredBy: List<CorpusCoveredBy> = emptyList(),
  /**
   * MS4-20c (design §36.1): samples for hand-written guest API that has no lock entry (`AnimatedContent`, `Crossfade`: extras
   * 505 and 506, outside the lock), written in the config. Each is one sample, in the corpus like a generated one, with a row
   * of its own in the report (kind `hand-written`).
   */
  val corpusHandSamples: List<CorpusHandSample> = emptyList(),
) {
  /** The Compose versions read (for the schema's header), or null. */
  var input: String? = null

  /**
   * The factory-made types whose host converter is public: [publicConverters], and every such type a [factoriesOf] or
   * [moved] widget takes (set by [generate] once the defaults are resolved).
   */
  var publicConverterTypes: Set<String> = emptySet()
    get() = field + publicConverters
}

/**
 * See [Config.handWrittenMembers]: member [key] of the remote object [owner] (a field's name, a command's `name(p:Type,…)`, or the member
 * of a field's value, `currentSnackbarData.dismiss()`), recorded in the lock as [type]. [guest] is its text in the guest's class (null:
 * another member's text uses it); [read] is the host's expression for a field, [invoke] the one for a command, over `state` and `args`.
 * `{tag}` in a text is the member's lock tag, `{tag:<key>}` another's. With neither, [guest] takes the place of the guest's text of a
 * command that crosses, and the host keeps the generated one.
 */
data class HandWrittenMember(val owner: String, val key: String, val type: String, val guest: String?, val read: String?, val invoke: String?) {
  val guestOnly: Boolean get() = read == null && invoke == null
}

/** See [Config.corpusCoveredBy]: [spec]'s samples are [samples] (ids, `#defaults` and `#explicit`) in the test [by]. */
data class CorpusCoveredBy(val spec: String, val by: String, val samples: List<String>)

/** See [Config.corpusHandSamples]: sample [id] of the API [api], written as [body] with Compose's [imports] (the guest copy's are rewritten). */
data class CorpusHandSample(val id: String, val api: String, val imports: List<String>, val body: String, val notes: String)

/** A declaration this group gave to group [to] (see [Config.moved]): a widget by its spec, or a remote object by its class. */
data class MovedDecl(val kind: String, val id: String, val to: String)

const val DESIGN = "docs/COMPOSE_GENERATOR_DESIGN.md"

fun dropMessage(config: Config, c: Classified): String {
  c.reason?.takeIf { it.startsWith("default: ") }?.let {
    return "Keliver: '${c.param.name}': its $it ($DESIGN §5). Leave it out."
  }
  if (c.reason == CONFIG_DROPPED) {
    return "Keliver: '${c.param.name}': the generated API leaves it to the host's own default; it cannot be set from the guest yet ($DESIGN §26). Leave it out."
  }
  if (c.reason == CALL_RECORD_ELSEWHERE) {
    return "Keliver: '${c.param.name}': a ${c.param.type.canonical()} crosses as a widget's own (non-null) parameter only, not yet as a modifier's or a nullable one ($DESIGN §30). Leave it out."
  }
  if (c.reason == "nullable with a non-null default") {
    return "Keliver: '${c.param.name}': an explicit null for a parameter whose default is not null needs a wire marker this type lacks ($DESIGN §5). Leave it out."
  }
  if (TypeMap.isMapped(c.param.type)) {
    return "Keliver: '${c.param.name}': a nullable modifier value is Gate B ($DESIGN §8). Leave it out."
  }
  val why = config.typeMessages[c.param.type.fq]
    ?: config.typeMessages[c.param.type.functionParams.firstOrNull()?.fq ?: ""]
    ?: slotMessage(c.param.name, c.param.type)
    ?: "a ${c.param.type.canonical()} cannot cross to the host in this version of the generated API ($DESIGN §11)."
  return "Keliver: '${c.param.name}': $why"
}

/**
 * MS4-09: why a function-typed parameter of a kind the generator does not build cannot cross, and what
 * to write instead (the kind decides the message; [slotKind]). Null for a type that is not a function
 * or whose kind has no message of its own.
 */
fun slotMessage(name: String, t: TypeRef): String? {
  if (!t.isFunction) return null
  val shape = t.canonical()
  return when (slotKind(t)) {
    SlotKind.K12 ->
      "`$shape` is a value Compose re-reads every frame, and a guest cannot be asked for one per frame (K12). " +
        perFrameAlternative(name, t.functionReturn!!) + " ($DESIGN §10)"
    SlotKind.K7 ->
      "`$shape` is a composable the host chooses from its own state (K7), and a binding cannot choose a composable. " +
        "Leave it out for the widget's own, or compose the alternatives yourself from a state the guest holds ($DESIGN §9)."
    SlotKind.K13 ->
      "`$shape` must answer the host at once (K13), and the guest runs a message away. " +
        "Handle the change in an event that does not need an answer, and decide in the guest ($DESIGN §11)."
    SlotKind.K14 ->
      "`$shape` runs on every pointer event, on the host (K14). Use `Modifier.clickable` for a tap, `combinedClickable` for a long press or a double tap, `Modifier.draggable` or `anchoredDraggable` for a drag, and `Modifier.transformable` for a pinch ($DESIGN §11)."
    SlotKind.K10 ->
      "`$shape` is a block the host runs (K10), and the guest does not record it here. " + recordedAlternative((t.receiver ?: t.functionParams.firstOrNull())?.fq) + " ($DESIGN §10)."
    SlotKind.K5 ->
      "`$shape` is a slot that takes guest data and keeps the old content for a transition (K5); the guest builds that for AnimatedContent and Crossfade only ($DESIGN §28). " +
        "Use one of those, or show each state with AnimatedVisibility (enter = fadeIn(), exit = fadeOut())."
    SlotKind.K11 ->
      "`$shape` is an event that carries a value only the host has (K11); that value type has no decoder for the guest yet ($DESIGN §9)."
    else -> null
  }
}

/**
 * The declarative alternative to a K12 lambda returning [ret], in that type's own terms. What the guest has today is stated
 * as it is (review of #351, Low 3): the value-taking overload exists only where Compose has one and the guest generates it.
 * The guest's `animate*AsState` are `animateFloatAsState`, `animateDpAsState` and `animateColorAsState`.
 */
private fun perFrameAlternative(name: String, ret: TypeRef): String = when (ret.fq) {
  "kotlin.Float", "kotlin.Double" ->
    "Where the widget has an overload that takes the value itself (`$name = 0.4f`), pass that; `animateFloatAsState` gives an animated one."
  "androidx.compose.ui.unit.Dp" ->
    "Where the widget has an overload that takes the value itself (`$name = 8.dp`), pass that; `animateDpAsState` gives an animated one."
  "androidx.compose.ui.graphics.Color" ->
    "Where the widget has an overload that takes the value itself (`$name = Color.Red`), pass that; `animateColorAsState` gives an animated one."
  "androidx.compose.ui.unit.IntOffset", "androidx.compose.ui.geometry.Offset" ->
    "Give the position as `Dp` values instead (`Modifier.offset(x = 8.dp, y = 4.dp)`), animated with `animateDpAsState`."
  "androidx.compose.ui.unit.IntSize", "androidx.compose.ui.geometry.Size" ->
    "Give the size as `Dp` values instead (`Modifier.size(width, height)`), animated with `animateDpAsState`."
  else ->
    "Pass the value itself (`$name = …`) where the widget has an overload for it; `animateFloatAsState`, `animateDpAsState` and `animateColorAsState` give animated ones."
}

/** What a screen writes instead of a K10 block on [receiver] that is not recorded: the recorded modifiers the guest has. */
private fun recordedAlternative(receiver: String?): String {
  val scope = receiver.orEmpty().substringAfterLast('.')
  return when {
    scope.startsWith("Semantics") -> "Use Modifier.semantics { … } or clearAndSetSemantics { … }"
    scope.startsWith("Focus") -> "Use Modifier.focusProperties { … }"
    scope.startsWith("GraphicsLayer") -> "Use Modifier.graphicsLayer { … }"
    scope.startsWith("KeyboardAction") -> "Use the named actions (`KeyboardActions(onDone = { … })`)"
    "Draw" in scope -> "Draw with Canvas(modifier) { … }, Modifier.drawBehind { … } or Modifier.drawWithContent { … }"
    else -> "Leave it out"
  }
}

/** The main stub's signature without dropped parameters, to find overloads that would clash. */
fun mainSignature(p: Plan.Generated): String =
  p.decl.mirrorPkg + "/" + (p.decl.owner ?: p.decl.objectOwner ?: p.decl.widgetReceiver?.simpleName ?: "") + "#" + p.decl.name + "(" +
    p.params.filter { it.kind != ParamKind.DROP }.joinToString(",") { it.param.type.canonical() } + ")"

/** Parameters that travel as properties, children or events (the modifier has its own channel). */
fun wireNames(params: List<Classified>): List<String> =
  params.filter { it.kind == ParamKind.VALUE || it.kind == ParamKind.EVENT || it.kind == ParamKind.SLOT || it.kind == ParamKind.LAZY }
    .map { it.param.name }

/**
 * §50: the parameter whose loading the declaration's events report ([TypeMap.eventValues]: an image's `model`), or null. The guest numbers
 * its requests (`model.request`), and an event carries the number back: one of an earlier model is dropped.
 */
fun requestParam(params: List<Classified>): Classified? =
  params.firstOrNull { it.kind == ParamKind.VALUE && it.param.type.fq == TypeMap.IMAGE_MODEL }?.takeIf { params.any(::isEventValue) }

/**
 * §59: a text field's `visualTransformation`, or null. An app's own one runs in the guest: what it gave for the field's `value` crosses
 * beside the record of Compose's own ones, as `<name>Result` (`TransformedTextWire`).
 */
fun transformationParam(params: List<Classified>): Classified? = params.firstOrNull {
  it.kind == ParamKind.VALUE && it.param.type.fq == TypeMap.VISUAL_TRANSFORMATION
}?.takeIf { TypeMap.VISUAL_TRANSFORMATION in TypeMap.callRecord && params.any { p -> p.kind == ParamKind.VALUE && p.param.name == "value" } }

/** Whether the parameter is an event that carries a library's value ([TypeMap.eventValues]). */
fun isEventValue(c: Classified): Boolean =
  c.kind == ParamKind.EVENT && c.param.type.functionParams.singleOrNull()?.let { it.fq in TypeMap.eventValues } == true

/** Extra tagged properties a parameter needs: a lazy list's window (`content.before` …). */
fun syntheticNames(params: List<Classified>, decl: DeclInfo, listFields: Boolean = false): List<String> = params.filter { it.kind == ParamKind.LAZY }
  .flatMap { c ->
    LAZY_SYNTHETIC.map { "${c.param.name}.$it" } + listOfNotNull("${c.param.name}.scroll".takeIf { listScrollReport(params, listFields) }) +
      lazyScopeOf(c.param.type)!!.members.map { "${c.param.name}.$it" }
  } +
  // MS4-17 (review N1): a `String` field whose text the host reconciles carries the count of the guest's handled
  // value-change events, sent with `value` (so the host can tell "the guest answered and kept its text").
  listOfNotNull(TypeMap.reconciled[decl.spec]?.let { "$it.answered" }) +
  listOfNotNull(requestParam(params)?.let { it.param.name + REQUEST_SUFFIX }) +
  listOfNotNull(transformationParam(params)?.let { it.param.name + RESULT_SUFFIX }) +
  // A remote object's state (MS4-43): the event its host report comes back by.
  params.filter { it.kind == ParamKind.VALUE && it.param.type.fq in TypeMap.remoteState }.map { "${it.param.name}.report" } +
  // MS4-17d: IME-action handlers (design §30): the event the host's action comes back by.
  params.filter { it.kind == ParamKind.VALUE && it.param.type.fq in TypeMap.actionBinding }.map { "${it.param.name}.event" } +
  // MS4-09: a nullable slot's "present" flag, and a slot's measured argument (a padding handle, the constraints event).
  params.filter { it.kind == ParamKind.SLOT }.flatMap { c ->
    listOfNotNull(
      c.presentWireName.takeIf { c.present },
      "${c.param.name}.padding".takeIf { c.slotArg == SlotArg.PADDING },
      "${c.param.name}.paddingReport".takeIf { c.slotArg == SlotArg.PADDING },
      "${c.param.name}.constraints".takeIf { c.slotArg == SlotArg.CONSTRAINTS },
    )
  }

val LAZY_SYNTHETIC: List<String> = listOf("before", "after", "viewport")

/**
 * A windowed content's own members (design §56): `content.sticky` (which items stick) and `content.pinned` (which of those outside the
 * window are among its children), `content.spans` (the cells each item takes), and `content.lanes`, the event a grid whose spans read
 * the line's size learns it by. The texts have the default "" and the event is a nullable lambda, so an entry may gain them later.
 */
val LazyScope.members: List<String>
  get() = listOfNotNull("sticky".takeIf { sticky }, "pinned".takeIf { sticky }, "spans".takeIf { spans }, "lanes".takeIf { cells != null })

/**
 * The synthetic members an existing entry may gain (each has a default, or is a nullable event): [LazyScope.members], §45.9's report, and
 * the report of a state holder an existing widget gains with its state (§58; an older bundle sends neither).
 */
val LATE_SYNTHETIC: Set<String> =
  setOf("content.scroll", "content.sticky", "content.pinned", "content.spans", "content.lanes", "scaffoldState.report")

/**
 * §45.9: a lazy list over a `LazyListState` (a `LazyColumn`, a `LazyRow`) also has the event its observed fields come back by
 * (`content.scroll`, a `RemoteReport`): the grids and pagers' states are remote objects with a report event of their own.
 */
fun listScrollReport(params: List<Classified>, enabled: Boolean): Boolean =
  enabled && params.any { it.kind == ParamKind.LAZY } && params.any { it.kind == ParamKind.VALUE && it.param.type.fq == LAZY_LIST_STATE }

const val LAZY_LIST_STATE: String = "androidx.compose.foundation.lazy.LazyListState"

/**
 * The visible overload a hidden one maps to: a configured, visible declaration with the same
 * package, owner and name that takes every parameter the hidden one takes and gives each parameter
 * it adds a default (Compose's way of adding a parameter), so a call with the hidden one's
 * arguments resolves to it. The one adding the fewest wins.
 */
fun successorOf(hidden: DeclInfo, decls: List<DeclInfo>): DeclInfo? = decls
  .filter { !it.isHidden && it.pkg == hidden.pkg && it.owner == hidden.owner && it.name == hidden.name }
  .filter { d -> hidden.params.all { h -> d.params.any { it.name == h.name } } }
  .filter { d -> d.params.filter { p -> hidden.params.none { it.name == p.name } }.all { it.hasDefault } }
  .minByOrNull { d -> d.params.size }

/**
 * What a plan's wire carries, parameter by parameter: equal shapes mean an equal wire apart from tags. With the default the host
 * fills in for what a bundle leaves out: a successor whose default is another one is not its predecessor (DefaultsLock.kt).
 */
private fun wireShape(p: Plan.Generated): List<String> = p.wire.map { c ->
  val t = c.param.type
  val hostFillsIn = if (c.defaultCase == DefaultCase.EXPRESSION) normalDefault(defaultRecord(c.param).orEmpty()) else ""
  "${c.param.name}:${c.kind}:${TypeMap.wireType(t, t.nullable || c.defaultCase == DefaultCase.EXPRESSION)}:${c.defaultCase}:${c.explicitNull}:${c.slotArg}:${c.present}:${c.hostDefaultSlot}:$hostFillsIn"
}

/**
 * The entry each visible overload's stub sends (design §3): its own, unless a hidden predecessor's
 * wire carries exactly the same parameters, in which case the predecessor's. Compose adding a
 * parameter that does not travel yet (material3's `Text(autoSize)`, foundation's
 * `clickable(interactionSource)`) then changes nothing on the wire, and a guest built now still
 * renders on a host built before the new entry existed. The new entry stays in the lock; the stub
 * moves to it once one of the added parameters travels.
 */
fun sentAs(plans: List<Plan.Generated>): Map<Plan.Generated, Plan.Generated> = plans.filter { !it.hidden }.mapNotNull { v ->
  plans.filter { h -> h.hidden && h.successor == v.decl && wireShape(h) == wireShape(v) }
    .minByOrNull { it.entry.tag }
    ?.let { v to it }
}.toMap()

/** Why [expr] cannot be copied into a guest stub (it names a `*Defaults` member with no mirror), or null. */
fun defaultsProblem(defaults: DefaultsMirror?, expr: String, decl: DeclInfo): String? =
  defaults?.resolve(expr, decl.imports, decl.pkg)?.filterIsInstance<DefaultsMirror.Member.Unsupported>()?.firstOrNull()
    ?.let { "`${it.ownerFq.substringAfterLast('.')}.${it.name}`: ${it.reason}" }

/**
 * MS4-08 (design §5, case 3): a widget's nullable parameter whose default the guest cannot write has three values that mean different
 * things: left out (Compose's own default), an explicit `null`, and a value. The guest's default becomes a stand-in no screen passes:
 *
 * - a border (`FilterChip(border)`): sent as null, and the host evaluates Compose's text ([ParamInfo.hostDefaultText]); an explicit
 *   `null` is sent as `BorderStroke.ExplicitNull`, as where the guest can write the default.
 * - a slot (`DatePicker(title)`, whose default names Compose's internal paddings): its "present" flag is null, and the host leaves the
 *   argument out of its call ([Classified.hostDefaultSlot]).
 *
 * Every other parameter with such a default is not nullable (an explicit `null` does not compile in Compose either) and stays the host's.
 * A hidden overload has no stub and keeps its wire.
 */
fun splitHostOnlyDefaults(d: DeclInfo, defaults: DefaultsMirror) {
  if (d.kind != DeclKind.WIDGET || d.isHidden) return
  for (p in d.params) {
    val text = p.defaultText?.takeIf { p.hasDefault && p.type.nullable && p.hostDefaultText == null } ?: continue
    if ("${d.spec}#${p.name}" in TypeMap.droppedParams || isLiteralDefault(text)) continue
    val nonPublic = defaults.nonPublicOwner(text, d.imports, d.pkg) != null
    if (defaultsProblem(defaults, text, d) == null && !nonPublic) continue
    if (p.type.fq == TypeMap.BORDER_STROKE && !nonPublic) {
      p.hostDefaultText = text
      p.defaultText = TypeMap.BORDER_STROKE_DEFAULT
    } else if (slotArg(p.type) == SlotArg.NONE && p.type.receiver == null) {
      p.defaultText = TypeMap.SLOT_DEFAULT
    }
  }
}

/**
 * A `*Defaults` factory overload: a call the guest records and the host makes (design §6). As for a
 * widget's parameters (§5), the guest records only the arguments that differ from their defaults,
 * and the host evaluates each missing one with Compose's own default expression, in order, so a
 * default that depends on the theme or on an earlier argument (`contentColorFor(containerColor)`)
 * is the host's, as in native Compose.
 */
data class FactoryPlan(
  val decl: DeclInfo,
  val entry: LockEntry?,
  val params: List<Classified>,
  /** Each parameter's default in the guest: Compose's text, with non-public values snapshotted as mirrors. */
  val guestDefaults: Map<String, String>,
  /** The same defaults on the host: Compose's text, with non-public values snapshotted as Compose values. */
  val hostDefaults: Map<String, String> = emptyMap(),
  /** Why this overload is an ERROR stub instead, or null. */
  val error: String? = null,
)

/** The factory-form `dropParams` entries (`pkg.Owner.name#param`, no parameter list) that dropped nothing. */
fun unmatchedFactoryDrops(entries: List<String>, matched: Set<String>): List<String> =
  entries.filter { !it.substringBeforeLast('#').endsWith(")") && it !in matched }

fun planFactories(config: Config, defaults: DefaultsMirror, lock: LockBuilder): List<FactoryPlan> {
  val matchedFactoryDrops = mutableSetOf<String>()
  val matchedUnspecified = mutableSetOf<String>()
  return defaults.all.filterIsInstance<DefaultsMirror.Member.Factory>().flatMap { f ->
    f.overloads.map { o ->
      // MS4-17 (M1): a `dropParams` entry `<pkg>.<Owner>.<factory>#<parameter>` leaves a defaulted parameter that
      // cannot cross (`TextFieldDefaults.colors(selectionColors)`) out of the guest's factory: the host's call does
      // not pass it, so Compose's own default applies (named arguments) and the colours can be styled.
      val params = classify(o) { expr -> defaultsProblem(defaults, expr, o) }.filterNot { c ->
        val key = "${o.pkg}.${o.owner}.${o.name}#${c.param.name}"
        (c.param.hasDefault && c.kind != ParamKind.VALUE && key in TypeMap.droppedParams).also { if (it) matchedFactoryDrops += key }
      }
      val guestDefaults = mutableMapOf<String, String>()
      val hostDefaults = mutableMapOf<String, String>()
      var problem = params.firstOrNull { it.kind != ParamKind.VALUE }?.let { c ->
        "Keliver: '${c.param.name}': ${c.reason ?: c.param.type.canonical()} cannot cross to the host ($DESIGN §6)."
      }
      // MS4-17h (§40): a call record is a factory's argument as it is a widget's (§30): the guest sends the record
      // (`callRecordWire`) in the DefaultsCall's arguments and the host replays it (`replayAs`). A nullable one has no
      // explicit-null form on a factory's wire, so it is refused.
      problem = problem ?: params.firstOrNull { it.param.type.fq in TypeMap.callRecord && it.param.type.nullable }?.let { c ->
        "Keliver: '${c.param.name}': a nullable call record is not a `*Defaults` factory's argument ($DESIGN §40)."
      }
      for (c in params) {
        val text = c.param.defaultText ?: continue
        // Non-public values (`FilledButtonTokens.ContainerElevation`, `DisabledAlpha`) become literals.
        val ownerFq = o.owner?.let { "${o.pkg}.$it" }
        val locals = o.params.map { it.name }.toSet()
        val guest = defaults.snapshotTokens(text, o.imports, o.pkg, mirror = true, factoryOwnerFq = ownerFq, locals = locals)
        val host = defaults.snapshotTokens(text, o.imports, o.pkg, mirror = false, factoryOwnerFq = ownerFq, locals = locals)
        if (guest == null || host == null) {
          // The ERROR stub then has no default here (the text would not compile in the guest).
          problem = problem ?: "Keliver: '${c.param.name}': its default `$text` names a value that could not be read ($DESIGN §5)." +
            if (o.returns.fq == TypeMap.BORDER_STROKE) " Leave the widget's `border` out for this one, or pass a `BorderStroke(width, color)`." else ""
          continue
        }
        val unspecified = "${o.pkg}.${o.owner}.${o.name}#${c.param.name}" in config.unspecifiedDefaults
        if (unspecified) matchedUnspecified += "${o.pkg}.${o.owner}.${o.name}#${c.param.name}"
        guestDefaults[c.param.name] = if (unspecified) "dev.keliver.compose.ui.graphics.Color.Unspecified" else guest
        hostDefaults[c.param.name] = host
      }
      val returns = o.returns.fq
      if (problem == null && returns !in TypeMap.opaque && returns != "androidx.compose.foundation.BorderStroke") {
        problem = "Keliver: a factory of ${o.returns.canonical()} is not mirrored ($DESIGN §6)."
      }
      if (problem == null && o.returns.nullable) problem = "Keliver: a factory that may return null is not mirrored."
      if (problem != null) {
        // MS4-17: an error stub keeps no defaults (the `OutlinedTextFieldDefaults.contentPadding` default names an
        // internal constant the guest cannot import, and a call to the stub is an error anyway).
        FactoryPlan(o, null, params, emptyMap(), emptyMap(), problem)
      } else {
        val recorded = guestDefaults.mapValues { (n, guest) -> defaultRecord(guest, hostDefaults[n]) }
        FactoryPlan(o, lock.factory(o, params.map { it.param.name }, recorded), params, guestDefaults, hostDefaults)
      }
    }
  }.also { _ ->
    // MS4-17 (review N6): a factory-form `dropParams` entry that dropped nothing is a typo that would silently bring
    // the error stub back.
    val unmatched = unmatchedFactoryDrops(config.dropParams, matchedFactoryDrops)
    require(unmatched.isEmpty()) { "dropParams: no defaulted, non-crossing factory parameter matches $unmatched" }
    val unmatchedUnspecified = unmatchedUnspecifiedDefaults(config.unspecifiedDefaults, matchedUnspecified)
    require(unmatchedUnspecified.isEmpty()) { "unspecifiedDefaults: no factory parameter with a default matches $unmatchedUnspecified" }
  }
}

/** The `unspecifiedDefaults` entries that matched no defaulted factory parameter (the config's typo, which would silently keep a blend the guest cannot compute). */
fun unmatchedUnspecifiedDefaults(entries: List<String>, matched: Set<String>): List<String> = entries.filter { it !in matched }

/** This plan with its entry's defaults recorded in the lock (DefaultsLock.kt). */
private fun Plan.Generated.recorded(lock: LockBuilder): Plan.Generated = copy(entry = lock.record(this))

fun plan(config: Config, decls: List<DeclInfo>, lock: LockBuilder, defaults: DefaultsMirror? = null): List<Plan> {
  val seen = mutableSetOf<String>()
  return decls.map { decl ->
    // MS4-17b: a widget's default naming Compose's non-public API (RichTooltip's `ElevationTokens.Level0`) cannot be written
    // by the guest or the host's renderer (a factory's is snapshotted instead, FactoryPlan); the host's own default applies.
    val params = classify(decl) { expr ->
      defaultsProblem(defaults, expr, decl)
        ?: defaults?.nonPublicOwner(expr, decl.imports, decl.pkg)?.let { "`$expr` names Compose's non-public `$it`; the host's default applies" }
    }
    val blocking = params.firstOrNull { it.kind == ParamKind.BLOCK }
    if (decl.isHidden) {
      // Compose kept this overload for binary compatibility only. An old guest may still send its
      // tag, so it keeps its lock entry and wire shape; its renderer calls the current overload.
      val entry = lock.existing(decl) ?: error(
        "${decl.spec}: hidden in this Compose (${decl.deprecationMessage ?: "deprecated, HIDDEN"}) and not in the lock; " +
          "configure its visible successor instead",
      )
      val successor = successorOf(decl, decls) ?: error(
        "${decl.spec}: hidden in this Compose (${decl.deprecationMessage ?: "deprecated, HIDDEN"}); " +
          "add its visible successor to the config so the hidden overload's renderer can call it",
      )
      require(blocking == null) { "${decl.spec}: hidden, and its ${blocking!!.param.name} cannot cross" }
      return@map Plan.Generated(decl, lock.keep(decl, wireNames(params)).also { check(it.tag == entry.tag) }, params, successor).recorded(lock)
    }
    when {
      blocking != null -> Plan.ErrorStub(decl, params, dropMessage(config, blocking))
      decl.kind == DeclKind.WIDGET && !decl.isComposable -> Plan.ErrorStub(decl, params, "Keliver: not a composable widget.")
      // Design §46: several `() -> Unit` events cross (`combinedClickable`'s click, long click and double click); one with an argument does not.
      params.count { it.kind == ParamKind.EVENT } > 1 && decl.kind != DeclKind.WIDGET &&
        !params.filter { it.kind == ParamKind.EVENT }.all { it.param.type.functionParams.isEmpty() } ->
        Plan.ErrorStub(decl, params, "Keliver: a modifier with more than one lambda is Gate B ($DESIGN §8).")
      else -> {
        val probe = Plan.Generated(decl, LockEntry(0, "", emptyMap(), 0), params)
        if (!seen.add(mainSignature(probe))) {
          val dropped = probe.dropped.joinToString { "'${it.param.name}'" }
          Plan.ErrorStub(decl, params, "Keliver: this overload's $dropped cannot cross to the host, and without them it is another overload. Leave them out.")
        } else {
          val animated = decl.spec in config.animated
          val entry = if (decl.kind == DeclKind.WIDGET) {
            lock.widget(decl, wireNames(params), syntheticNames(params, decl, config.listFields), animated)
          } else {
            lock.modifier(decl, wireNames(params), animated)
          }
          Plan.Generated(decl, entry, params).recorded(lock)
        }
      }
    }
  }
}
