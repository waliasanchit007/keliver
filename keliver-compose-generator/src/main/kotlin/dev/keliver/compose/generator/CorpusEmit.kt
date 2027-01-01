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

/**
 * MS4-05a: the same-source corpus, generated per lock entry. For every widget, modifier and
 * `*Defaults` factory a group generates, one all-defaults sample (the required parameters only) and
 * one all-explicit sample (a representative argument for every parameter that crosses). Each sample is
 * ONE piece of Kotlin written against Compose's names; the guest copy's imports name the generated
 * guest API (`dev.keliver.compose.*`) and the native copy's name Compose (`androidx.compose.*`), the
 * rewrite the hand-written same-source samples use (SameSourceFilesTest). The oracle (CorpusTest, in
 * keliver-compose-core-composeui's sameSourceTest) renders both and counts differing pixels.
 *
 * An entry that cannot have a sample is never skipped silently: its row in the coverage report (in
 * SkipUI's per-API table format) says why. The report's check lists the entries with neither a
 * sample nor a reason (there must be none).
 */
class CorpusEmitter(
  private val config: Config,
  private val plans: List<Plan>,
  private val factories: List<FactoryPlan>,
  private val lock: Lock,
) {
  enum class Support(val label: String) { FULL("full"), PARTIAL("partial"), DEFAULTS_ONLY("defaults only"), NONE("none") }

  /** [exempt]: [notes] is a reason written in the group's config (`corpus.exempt`), the only reason that counts as covered. */
  class Row(val api: String, val kind: String, val support: Support, val samples: List<String>, val notes: String, val exempt: Boolean = false)

  class Result(val guest: String, val native: String, val rows: List<Row>, val report: String, val sampleCount: Int)

  private class Arg(val expr: String, val imports: Set<String> = emptySet())

  private fun arg(expr: String, vararg imports: String) = Arg(expr, imports.toSet())

  /** One generated function: its body lines (indented by the caller) and the names it imports. */
  private class Sample(val id: String, val optIns: Set<String>, val body: String, val imports: Set<String>)

  private val exempt: Map<String, String> = config.corpusExempt.toMap()
  private val coveredBy: Map<String, CorpusCoveredBy> = config.corpusCoveredBy.associateBy { it.spec }
  private val factoryByReturn: Map<String, List<FactoryPlan>> =
    factories.filter { it.entry != null && it.error == null }.groupBy { it.decl.returns.fq }
  private val remotes: Map<String, String> = config.remoteObjects.associate { spec ->
    val fq = spec.substringBefore('|').substringBefore('#')
    val named = spec.substringBefore('|').substringAfter('#', "")
    fq to named
  }

  private fun rememberRemote(fq: String): Arg? {
    val name = fq.substringAfterLast('.')
    val pkg = packageOf(fq)
    return when (name) {
      "PagerState" -> arg("rememberPagerState { 3 }", "$pkg.rememberPagerState")
      "CarouselState" -> arg("rememberCarouselState { 5 }", "$pkg.rememberCarouselState")
      "DrawerState" -> arg("rememberDrawerState(DrawerValue.Closed)", "$pkg.rememberDrawerState", "androidx.compose.material3.DrawerValue")
      // Compose has no remember function for it: a screen remembers the public constructor, in the guest as in Compose.
      "SnackbarHostState" -> arg("remember { SnackbarHostState() }", "$pkg.SnackbarHostState", "androidx.compose.runtime.remember")
      "SheetState" -> arg("rememberModalBottomSheetState()", "$pkg.rememberModalBottomSheetState")
      else -> arg("remember$name()", "$pkg.remember$name")
    }
  }

  // The `Text` slot content, and the two coloured boxes (different sizes: arrangement, alignment and
  // weights are visible) every container's content slot gets.
  private val boxes = "Box(Modifier.size(24.dp, 16.dp).background(Color(0xFFCC6633))); Box(Modifier.size(12.dp, 28.dp).background(Color(0xFF33AA66)))"
  private val boxesImports = setOf(
    "androidx.compose.foundation.layout.Box",
    "androidx.compose.foundation.layout.size",
    "androidx.compose.foundation.background",
    "androidx.compose.ui.Modifier",
    "androidx.compose.ui.graphics.Color",
    "androidx.compose.ui.unit.dp",
  )
  private val textImports = setOf("androidx.compose.material3.Text")

  private fun lambdaHead(n: Int) = when (n) {
    0 -> "{ "
    else -> "{ " + List(n) { "_" }.joinToString(", ") + " -> "
  }

  /**
   * Each Color parameter gets a colour of its own, so a renderer that mixes two up shows: containers are
   * pale and the colours drawn on them dark, and no two parameters of one declaration share a value
   * (the disabled ones differ from the enabled ones).
   */
  private fun colorFor(name: String, decl: DeclInfo): String {
    FIXED_COLORS[name]?.let { return it }
    // By POSITION in the declaration: the n-th palette-coloured parameter of its class gets the n-th
    // entry, so two parameters of one declaration never share a value (and the choice is deterministic).
    val pale = isPaleColor(name)
    val position = decl.params.filter { it.type.fq == "androidx.compose.ui.graphics.Color" && it.name !in FIXED_COLORS && isPaleColor(it.name) == pale }
      .indexOfFirst { it.name == name }
    check(position >= 0) { "corpus colour: `$name` is not a Color parameter of ${decl.spec}" }
    val palette = if (pale) PALETTE_PALE else PALETTE_DARK
    // A wrap-around would hand two parameters one value: lengthen the palette instead.
    check(position < palette.size) { "corpus colour: ${decl.spec} has more than ${palette.size} ${if (pale) "pale" else "dark"} Color parameters: lengthen the palette in CorpusEmit" }
    return palette[position]
  }

  /** A container (pale); a content colour is drawn ON one, so it is dark whatever else the name says (`clockDialSelectedContentColor`). */
  private fun isPaleColor(name: String) = !name.endsWith("ContentColor") && (name.endsWith("ContainerColor") || name.endsWith("Color") && name.startsWith("clockDial"))

  /** A representative argument for [c] (an explicit call), or null when this generator has none. */
  private fun represent(c: Classified, decl: DeclInfo, explicit: Boolean = true): Arg? {
    val p = c.param
    val t = p.type
    val name = p.name
    if (c.kind == ParamKind.MODIFIER) {
      // Only a widget that draws nothing of its own (Box(modifier), Spacer) is invisible unless the modifier
      // gives it a size and a colour; every other widget keeps its own size (a size would hide its arguments).
      val empty = decl.name == "Spacer" || (decl.name == "Box" && decl.params.none { it.type.isFunction && it.type.composable })
      return if (empty) {
        arg(
          "Modifier.size(40.dp, 24.dp).background(Color(0xFFDDE6F5))",
          "androidx.compose.ui.Modifier",
          "androidx.compose.foundation.layout.size",
          "androidx.compose.foundation.background",
          "androidx.compose.ui.graphics.Color",
          "androidx.compose.ui.unit.dp",
        )
      } else {
        arg("Modifier.padding(4.dp)", "androidx.compose.ui.Modifier", "androidx.compose.foundation.layout.padding", "androidx.compose.ui.unit.dp")
      }
    }
    if (t.isFunction) {
      if (t.suspend) return null
      if (c.kind == ParamKind.LAZY) {
        val scope = lazyScopeOf(t)
        return if (scope?.pager == true) {
          arg("{ page -> Text(\"Page \$page\") }", *textImports.toTypedArray())
        } else {
          arg("{ item { $boxes }; item { $boxes } }", *boxesImports.toTypedArray())
        }
      }
      // §46: a sheet's `contentWindowInsets` lambda returns insets, not content.
      if (TypeMap.isInsetsLambda(t)) return arg("{ WindowInsets(0) }", "androidx.compose.foundation.layout.WindowInsets")
      if (t.composable) {
        // A content slot gets boxes (arrangement, alignment) and a Text (the content colour shows in it);
        // Scaffold's content takes its padding, so the bars' sizes show.
        val padded = t.functionParams.singleOrNull()?.fq == "androidx.compose.foundation.layout.PaddingValues"
        return when {
          padded -> arg(
            "{ padding -> Column(Modifier.padding(padding)) { $boxes; Text(\"content\") } }",
            *(boxesImports + textImports + "androidx.compose.foundation.layout.Column" + "androidx.compose.foundation.layout.padding").toTypedArray(),
          )
          name == "content" -> arg("${lambdaHead(t.functionParams.size)}$boxes; Text(\"content\") }", *(boxesImports + textImports).toTypedArray())
          else -> arg("${lambdaHead(t.functionParams.size)}Text(\"$name\") }", *textImports.toTypedArray())
        }
      }
      // MS4-51b: a per-frame value lambda (design §37) takes a constant one here; the same-source PerFrameTest follows animations.
      TypeMap.perFrameOf(t)?.let {
        return when (t.functionReturn?.fq) {
          "kotlin.Float" -> arg("{ 0.4f }")
          "androidx.compose.ui.unit.IntOffset" -> arg("{ IntOffset(8, 4) }", "androidx.compose.ui.unit.IntOffset")
          else -> null
        }
      }
      if (t.functionReturn?.fq != "kotlin.Unit") return null
      return arg("${lambdaHead(t.functionParams.size)}}")
    }
    // §46: an explicit window inset (the modifiers' required one, and the explicit form of a widget's), so the corpus draws the described path
    // as well as the host's default; the harness injects none, so native and guest agree on its size alone.
    if (t.fq == TypeMap.WINDOW_INSETS) {
      return arg("WindowInsets(4.dp, 2.dp, 4.dp, 2.dp)", TypeMap.WINDOW_INSETS, "androidx.compose.ui.unit.dp")
    }
    remotes[t.fq]?.let { return rememberRemote(t.fq) }
    // MS4-17: `TextFieldState` is a hand-written remote object: the guest has the same-named `rememberTextFieldState()`.
    if (t.fq == "androidx.compose.foundation.text.input.TextFieldState") {
      // "Sample", as the String samples' text: an empty field draws nothing, so its text colours would never show.
      return arg("rememberTextFieldState(\"Sample\")", "androidx.compose.foundation.text.input.rememberTextFieldState")
    }
    // The factory with the most parameters: its call has arguments, so it is not the parameter's own default.
    // MS4-18: a factory with no parameter to set (`TimePickerDefaults.layoutType()`) has one call, the default's own; the
    // parameter then gets no explicit argument (the row says so) rather than one equal to its default.
    factoryByReturn[t.fq]?.maxByOrNull { f -> f.params.count { it.kind == ParamKind.VALUE } }?.let { f ->
      return factoryCall(f).takeIf { it.expr != p.defaultText?.trim() }
    }
    return when (t.fq) {
      // The opposite of the default (a parameter with none: true in the defaults sample, false in the explicit one).
      "kotlin.Boolean" -> arg(
        when {
          // softWrap = false would put the long text on one line and hide maxLines/minLines: keep the wrapping.
          keepsSoftWrap(decl, name) -> "true"
          p.defaultText == "true" -> "false"
          p.defaultText == "false" -> "true"
          else -> if (explicit) "false" else "true"
        },
      )
      "kotlin.Int" -> arg(
        when {
          // A wrapped, truncated, padded-out text: a several-line text cut at two lines (the long `text` below;
          // softWrap stays true beside these, or the text would be one line and hide both limits).
          name == "maxLines" -> "2"
          name == "minLines" -> "2"
          // MS4-18: an index into the widget's own children (a tab row's indicator reads the selected tab's position).
          name.endsWith("Index") -> "0"
          else -> "3"
        },
      )
      // MS4-17c: a closed float range (a range slider's selection, or a slider's `valueRange`: not its default 0f..1f).
      TypeMap.FLOAT_RANGE -> arg(if (name == "valueRange") "0f..2f" else "0.25f..0.75f")
      "kotlin.Long" -> arg("500L")
      "kotlin.Double" -> arg("0.5")
      "kotlin.Float" -> arg(
        when (name) {
          "weight" -> "1f"
          "ratio" -> "1.5f"
          "degrees" -> "15f"
          "scale" -> "0.8f"
          else -> "0.5f"
        },
      )
      "kotlin.String" -> arg(
        when {
          // MS4-18: a date-format skeleton (`DatePickerDefaults.dateFormatter`) must be a valid pattern; none of its defaults.
          name.endsWith("Skeleton") -> "\"yMd\""
          name.contains("escription") -> "\"Description\""
          // Long enough to wrap onto several lines in the 360 dp slot (with softWrap left on), so maxLines and minLines show.
          name == "text" -> "\"Sample text that is long enough to wrap onto several lines when it is drawn in the narrow slot, so that the line limits show\""
          else -> "\"Sample\""
        },
      )
      "androidx.compose.ui.unit.Dp" -> arg(
        when {
          // MS4-50b (§35): a multi-browse carousel's preferred item width: 16 dp (the default) with 16 dp spacing, 24 dp padding and a
          // 96 dp small item leaves no valid keyline arrangement and Compose draws nothing, so the sample says a width that has one.
          name == "preferredItemWidth" -> "120.dp"
          name.startsWith("max") -> "96.dp"
          // Larger than the 24 dp child the hosted box wraps, so a minimum shows.
          name.startsWith("min") -> "40.dp"
          // A border's width (the modifier's, or a border factory's: `SegmentedButtonDefaults.borderStroke`, which became every
          // BorderStroke parameter's representative in MS4-17b) stays thin, so the content it is drawn over still shows.
          name == "thickness" || name == "width" && (decl.name == "border" || decl.name == "borderStroke") -> "2.dp"
          else -> "16.dp"
        },
        "androidx.compose.ui.unit.dp",
      )
      "androidx.compose.ui.unit.TextUnit" -> arg(
        when (name) {
          "fontSize" -> "20.sp"
          "letterSpacing" -> "2.sp"
          "lineHeight" -> "30.sp"
          else -> "14.sp"
        },
        "androidx.compose.ui.unit.sp",
      )
      "androidx.compose.ui.graphics.Color" -> arg("Color(${colorFor(name, decl)})", "androidx.compose.ui.graphics.Color")
      // MS4-17b: a segmented button's required shape is, in the defaults sample, the one Compose's samples pass.
      "androidx.compose.ui.graphics.Shape" -> if (decl.name == "SegmentedButton" && !explicit) {
        arg("SegmentedButtonDefaults.itemShape(index = 0, count = 2)", "androidx.compose.material3.SegmentedButtonDefaults")
      } else {
        arg("RoundedCornerShape(8.dp)", "androidx.compose.foundation.shape.RoundedCornerShape", "androidx.compose.ui.unit.dp")
      }
      "androidx.compose.ui.graphics.FilterQuality" -> arg("FilterQuality.Low", "androidx.compose.ui.graphics.FilterQuality")
      "androidx.compose.ui.text.TextStyle" -> arg("MaterialTheme.typography.titleMedium", "androidx.compose.material3.MaterialTheme")
      "androidx.compose.ui.text.font.FontWeight" -> arg("FontWeight.Bold", "androidx.compose.ui.text.font.FontWeight")
      "androidx.compose.ui.text.font.FontStyle" -> arg("FontStyle.Italic", "androidx.compose.ui.text.font.FontStyle")
      "androidx.compose.ui.text.font.FontFamily" -> arg("FontFamily.Serif", "androidx.compose.ui.text.font.FontFamily")
      "androidx.compose.ui.text.style.TextAlign" -> arg("TextAlign.Center", "androidx.compose.ui.text.style.TextAlign")
      "androidx.compose.ui.text.style.TextOverflow" -> arg("TextOverflow.Ellipsis", "androidx.compose.ui.text.style.TextOverflow")
      "androidx.compose.ui.text.style.TextDecoration" -> arg("TextDecoration.Underline", "androidx.compose.ui.text.style.TextDecoration")
      "androidx.compose.ui.Alignment" -> arg("Alignment.BottomEnd", "androidx.compose.ui.Alignment")
      "androidx.compose.ui.Alignment.Horizontal" -> arg("Alignment.End", "androidx.compose.ui.Alignment")
      "androidx.compose.ui.Alignment.Vertical" -> arg("Alignment.Bottom", "androidx.compose.ui.Alignment")
      "androidx.compose.foundation.layout.Arrangement.Horizontal", "androidx.compose.foundation.layout.Arrangement.Vertical" ->
        arg("Arrangement.spacedBy(6.dp)", "androidx.compose.foundation.layout.Arrangement", "androidx.compose.ui.unit.dp")
      "androidx.compose.foundation.layout.PaddingValues" -> arg(
        "PaddingValues(horizontal = 12.dp, vertical = 8.dp)",
        "androidx.compose.foundation.layout.PaddingValues",
        "androidx.compose.ui.unit.dp",
      )
      "androidx.compose.foundation.ScrollState" -> arg("rememberScrollState()", "androidx.compose.foundation.rememberScrollState")
      "androidx.compose.ui.layout.ContentScale" -> arg("ContentScale.Crop", "androidx.compose.ui.layout.ContentScale")
      "androidx.compose.ui.graphics.vector.ImageVector" -> arg("Icons.Filled.Info", "androidx.compose.material.icons.Icons", "androidx.compose.material.icons.filled.Info")
      "androidx.compose.ui.graphics.painter.Painter" -> arg(
        "rememberVectorPainter(Icons.Filled.Info)",
        "androidx.compose.ui.graphics.vector.rememberVectorPainter",
        "androidx.compose.material.icons.Icons",
        "androidx.compose.material.icons.filled.Info",
      )
      "androidx.compose.ui.graphics.ColorFilter" -> arg("ColorFilter.tint(Color(0xFF3366CC))", "androidx.compose.ui.graphics.ColorFilter", "androidx.compose.ui.graphics.Color")
      "androidx.compose.ui.graphics.Brush" -> arg(
        "Brush.horizontalGradient(listOf(Color(0xFF3366CC), Color(0xFFCC6633)))",
        "androidx.compose.ui.graphics.Brush",
        "androidx.compose.ui.graphics.Color",
      )
      "androidx.compose.ui.semantics.Role" -> arg("Role.Button", "androidx.compose.ui.semantics.Role")
      "androidx.compose.foundation.layout.IntrinsicSize" -> arg("IntrinsicSize.Min", "androidx.compose.foundation.layout.IntrinsicSize")
      "androidx.compose.ui.state.ToggleableState" -> arg("ToggleableState.On", "androidx.compose.ui.state.ToggleableState")
      "androidx.compose.foundation.BorderStroke" -> arg("BorderStroke(1.dp, Color(0xFF3366CC))", "androidx.compose.foundation.BorderStroke", "androidx.compose.ui.unit.dp", "androidx.compose.ui.graphics.Color")
      "androidx.compose.animation.EnterTransition" -> arg("fadeIn()", "androidx.compose.animation.fadeIn")
      "androidx.compose.animation.ExitTransition" -> arg("fadeOut()", "androidx.compose.animation.fadeOut")
      "androidx.compose.foundation.lazy.grid.GridCells" -> arg("GridCells.Fixed(2)", "androidx.compose.foundation.lazy.grid.GridCells")
      "androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridCells" -> arg("StaggeredGridCells.Fixed(2)", "androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridCells")
      "androidx.compose.foundation.pager.PageSize" -> arg("PageSize.Fixed(120.dp)", "androidx.compose.foundation.pager.PageSize", "androidx.compose.ui.unit.dp")
      "androidx.compose.foundation.lazy.LazyListState" -> arg("rememberLazyListState()", "androidx.compose.foundation.lazy.rememberLazyListState")
      "androidx.compose.animation.core.FiniteAnimationSpec", "androidx.compose.animation.core.AnimationSpec" ->
        arg("tween(300)", "androidx.compose.animation.core.tween")
      // MS4-17d (design §30): call records as a widget's own parameter.
      "androidx.compose.foundation.text.KeyboardOptions" -> arg(
        "KeyboardOptions(keyboardType = KeyboardType.Email, imeAction = ImeAction.Next)",
        "androidx.compose.foundation.text.KeyboardOptions",
        "androidx.compose.ui.text.input.KeyboardType",
        "androidx.compose.ui.text.input.ImeAction",
      )
      // MS4-17e (§30.2): the secure fields' obfuscation mode (a call record) and character.
      "androidx.compose.foundation.text.input.TextObfuscationMode" ->
        arg("TextObfuscationMode.Hidden", "androidx.compose.foundation.text.input.TextObfuscationMode")
      "kotlin.Char" -> arg("'*'")
      // MS4-18 slice 2: Scaffold's floating action button position (a call record of the values lock).
      "androidx.compose.material3.FabPosition" -> arg("FabPosition.Center", "androidx.compose.material3.FabPosition")
      // §52: the lines `alignBy` and `paddingFrom` take (call records of the values lock).
      "androidx.compose.ui.layout.AlignmentLine", "androidx.compose.ui.layout.HorizontalAlignmentLine" ->
        arg("FirstBaseline", "androidx.compose.ui.layout.FirstBaseline")
      // MS4-17h (§40): call records a `*Defaults` factory's and a scoped modifier's argument take.
      "androidx.compose.material3.TooltipAnchorPosition" -> arg("TooltipAnchorPosition.Above", "androidx.compose.material3.TooltipAnchorPosition")
      "androidx.compose.material3.ExposedDropdownMenuAnchorType" ->
        arg("ExposedDropdownMenuAnchorType.PrimaryNotEditable", "androidx.compose.material3.ExposedDropdownMenuAnchorType")
      "androidx.compose.ui.text.input.VisualTransformation" -> arg("PasswordVisualTransformation()", "androidx.compose.ui.text.input.PasswordVisualTransformation")
      "androidx.compose.foundation.text.input.TextFieldLineLimits" ->
        arg("TextFieldLineLimits.SingleLine", "androidx.compose.foundation.text.input.TextFieldLineLimits")
      // A dialog wider than the platform's own, a menu or popup that takes the focus, a popup moved from its alignment.
      "androidx.compose.ui.window.DialogProperties" ->
        arg(
          if (p.defaultText == "DialogProperties()") "DialogProperties(usePlatformDefaultWidth = false)" else "DialogProperties()",
          "androidx.compose.ui.window.DialogProperties",
        )
      "androidx.compose.ui.window.PopupProperties" ->
        arg(
          if (p.defaultText == "PopupProperties()") "PopupProperties(focusable = true)" else "PopupProperties(focusable = false)",
          "androidx.compose.ui.window.PopupProperties",
        )
      "androidx.compose.ui.unit.IntOffset" -> arg("IntOffset(8, 4)", "androidx.compose.ui.unit.IntOffset")
      "androidx.compose.ui.unit.DpOffset" -> arg("DpOffset(8.dp, 4.dp)", "androidx.compose.ui.unit.DpOffset", "androidx.compose.ui.unit.dp")
      "androidx.compose.material3.ModalBottomSheetProperties" ->
        arg("ModalBottomSheetProperties(shouldDismissOnClickOutside = false)", "androidx.compose.material3.ModalBottomSheetProperties")
      // MS4-17d: IME-action handlers, bound to the widget.
      "androidx.compose.foundation.text.KeyboardActions" -> arg("KeyboardActions(onDone = { })", "androidx.compose.foundation.text.KeyboardActions")
      "androidx.compose.foundation.text.input.KeyboardActionHandler" ->
        arg("KeyboardActionHandler { }", "androidx.compose.foundation.text.input.KeyboardActionHandler")
      else -> null
    }
  }

  /** A `*Defaults` factory call with an explicit argument for every parameter this generator can make. */
  private fun factoryCall(f: FactoryPlan): Arg {
    val imports = mutableSetOf<String>()
    val args = f.params.filter { it.kind == ParamKind.VALUE }.mapNotNull { c ->
      val a = represent(c, f.decl) ?: return@mapNotNull null
      imports += a.imports
      "${c.param.name} = ${a.expr}"
    }
    val owner = f.decl.owner ?: error("a factory without an owner: ${f.decl.spec}")
    imports += "${f.decl.pkg}.$owner"
    return arg("$owner.${f.decl.name}(${args.joinToString(", ")})", *imports.toTypedArray())
  }

  /** `softWrap` of a text widget with a line limit stays true (its explicit value is its default, so the same-as-default check skips it). */
  private fun keepsSoftWrap(decl: DeclInfo, name: String) = name == "softWrap" && decl.params.any { it.name == "maxLines" }

  private fun optInImports(decl: DeclInfo) = decl.optIns.toSet()

  private fun callOf(decl: DeclInfo, args: List<Pair<String, Arg>>): Pair<String, Set<String>> {
    val imports = args.flatMap { it.second.imports }.toMutableSet()
    val list = args.joinToString(", ") { (n, a) -> "$n = ${a.expr}" }
    return when (decl.kind) {
      DeclKind.WIDGET -> {
        if (decl.owner == null && !decl.isScopeMember) imports += "${decl.pkg}.${decl.name}"
        "${decl.name}($list)" to imports
      }
      DeclKind.MODIFIER -> {
        imports += "${decl.pkg}.${decl.name}"
        "Modifier.${decl.name}($list)" to imports + "androidx.compose.ui.Modifier"
      }
      DeclKind.SCOPED_MODIFIER -> "Modifier.${decl.name}($list)" to imports + "androidx.compose.ui.Modifier"
    }
  }

  /** The call placed on screen: a widget in its receiver scope, a modifier on a coloured box in its own. */
  private fun hosted(decl: DeclInfo, call: String): Pair<String, Set<String>> {
    val box = "Box(Modifier.size(160.dp, 120.dp))"
    val frame = setOf(
      "androidx.compose.foundation.layout.padding",
      "androidx.compose.foundation.layout.Box",
      "androidx.compose.foundation.layout.size",
      "androidx.compose.foundation.background",
      "androidx.compose.ui.Modifier",
      "androidx.compose.ui.graphics.Color",
      "androidx.compose.ui.unit.dp",
    )
    // A box painted blue under the modifier, so a size, an alpha or a clip shows; `background` paints itself
    // (a second, square one over it would hide its shape).
    val paint = if (decl.name == "background") "" else ".background(Color(0xFF3366CC))"
    // The padding inside leaves a rim of the painted box around its child, so the paint (a shape, an alpha) is not hidden by it.
    val inner = "Box($call$paint.padding(4.dp)) { Box(Modifier.size(24.dp, 16.dp).background(Color(0xFFCC6633))) }"
    return when (decl.kind) {
      DeclKind.WIDGET -> when (decl.widgetReceiver?.simpleName) {
        "ColumnScope" -> "Column { $call }" to setOf("androidx.compose.foundation.layout.Column")
        "RowScope" -> when (decl.name) {
          // MS4-17b (§31): an item of a navigation bar sits in the bar it is drawn for, beside a second item.
          "NavigationBarItem" ->
            "NavigationBar { $call; NavigationBarItem(selected = false, onClick = { }, icon = { Text(\"B\") }) }" to
              setOf("androidx.compose.material3.NavigationBar", "androidx.compose.material3.NavigationBarItem", "androidx.compose.material3.Text")
          else -> "Row { $call }" to setOf("androidx.compose.foundation.layout.Row")
        }
        // MS4-17b (§31): a segmented button in its own row (the scope it extends), as the first of two, so its shape and the row's spacing show.
        "SingleChoiceSegmentedButtonRowScope" ->
          "SingleChoiceSegmentedButtonRow { $call; SegmentedButton(selected = false, onClick = { }, shape = SegmentedButtonDefaults.itemShape(index = 1, count = 2)) { Text(\"B\") } }" to
            setOf("androidx.compose.material3.SingleChoiceSegmentedButtonRow", "androidx.compose.material3.SegmentedButton", "androidx.compose.material3.SegmentedButtonDefaults", "androidx.compose.material3.Text")
        "MultiChoiceSegmentedButtonRowScope" ->
          "MultiChoiceSegmentedButtonRow { $call; SegmentedButton(checked = false, onCheckedChange = { }, shape = SegmentedButtonDefaults.itemShape(index = 1, count = 2)) { Text(\"B\") } }" to
            setOf("androidx.compose.material3.MultiChoiceSegmentedButtonRow", "androidx.compose.material3.SegmentedButton", "androidx.compose.material3.SegmentedButtonDefaults", "androidx.compose.material3.Text")
        // MS4-17b (§31): a tooltip in the box it is drawn for, shown from the start (and kept: persistent), above its anchor.
        "TooltipScope" ->
          "TooltipBox(positionProvider = TooltipDefaults.rememberPlainTooltipPositionProvider(), tooltip = { $call }, state = rememberTooltipState(initialIsVisible = true, isPersistent = true)) { Text(\"Anchor\") }" to
            setOf("androidx.compose.material3.TooltipBox", "androidx.compose.material3.TooltipDefaults", "androidx.compose.material3.rememberTooltipState", "androidx.compose.material3.Text")
        // MS4-17h (§40): the menu is a member of the box's scope; the box is drawn open over a read-only anchor field.
        "ExposedDropdownMenuBoxScope" ->
          "ExposedDropdownMenuBox(expanded = true, onExpandedChange = { }) { TextField(value = \"Anchor\", onValueChange = { }, readOnly = true, modifier = Modifier.menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable)); $call }" to
            setOf("androidx.compose.material3.ExposedDropdownMenuBox", "androidx.compose.material3.ExposedDropdownMenuAnchorType", "androidx.compose.material3.TextField", "androidx.compose.ui.Modifier")
        null -> call to emptySet()
        else -> error("${decl.spec}: no wrapper for the receiver ${decl.widgetReceiver}")
      }
      DeclKind.MODIFIER -> "$box { $inner }" to frame
      DeclKind.SCOPED_MODIFIER -> when (decl.owner) {
        "BoxScope" -> "$box { $inner }" to frame
        // MS4-17h (§40): the anchor modifier on a box inside the exposed dropdown box it belongs to.
        "ExposedDropdownMenuBoxScope" -> "ExposedDropdownMenuBox(expanded = false, onExpandedChange = { }) { $inner }" to frame + "androidx.compose.material3.ExposedDropdownMenuBox"
        "ColumnScope" -> "Column(Modifier.size(160.dp, 120.dp)) { $inner }" to frame + "androidx.compose.foundation.layout.Column"
        "RowScope" -> "Row(Modifier.size(160.dp, 120.dp)) { $inner }" to frame + "androidx.compose.foundation.layout.Row"
        "LazyItemScope" -> "LazyColumn(Modifier.size(160.dp, 120.dp)) { item { $inner } }" to frame + "androidx.compose.foundation.lazy.LazyColumn"
        "LazyGridItemScope" ->
          "LazyVerticalGrid(GridCells.Fixed(1), Modifier.size(160.dp, 120.dp)) { item { $inner } }" to
            frame + setOf("androidx.compose.foundation.lazy.grid.LazyVerticalGrid", "androidx.compose.foundation.lazy.grid.GridCells")
        "LazyStaggeredGridItemScope" ->
          "LazyVerticalStaggeredGrid(StaggeredGridCells.Fixed(1), Modifier.size(160.dp, 120.dp)) { item { $inner } }" to
            frame + setOf("androidx.compose.foundation.lazy.staggeredgrid.LazyVerticalStaggeredGrid", "androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridCells")
        // MS4-50b (§35): an item of a carousel, in the carousel it is drawn for (its first of five items).
        "CarouselItemScope" ->
          "HorizontalUncontainedCarousel(rememberCarouselState { 5 }, itemWidth = 120.dp, modifier = Modifier.size(160.dp, 120.dp)) { _ -> $inner }" to
            frame + setOf("androidx.compose.material3.carousel.HorizontalUncontainedCarousel", "androidx.compose.material3.carousel.rememberCarouselState")
        else -> error("${decl.spec}: no wrapper for the scope ${decl.owner}")
      }
    }
  }

  private val sameAsDefault = sortedSetOf<String>()
  private val sampleList = mutableListOf<Sample>()
  private val rows = mutableListOf<Row>()
  private var counter = 0

  private fun label(decl: DeclInfo): String = decl.spec.substringAfterLast('.').let { s -> ((decl.owner ?: decl.widgetReceiver?.simpleName)?.let { "$it." } ?: "") + decl.name + s.substringAfter('(', "").let { "($it" } }
    .replace("androidx.compose.", "")

  /** Whether a call without the optional parameters fits [other] as well: the same name and parameters, optional ones of other types. */
  private fun DeclInfo.twinOf(other: DeclInfo): Boolean = pkg == other.pkg && name == other.name && owner == other.owner && receiver == other.receiver &&
    params.any { it.hasDefault } && params.size == other.params.size &&
    params.zip(other.params).all { (a, b) -> a.name == b.name && a.hasDefault == b.hasDefault && (a.hasDefault || a.type == b.type) }

  /** The sample of [decl] with [params] as arguments; null with the reason when it cannot be written. */
  private fun write(decl: DeclInfo, mode: String, wanted: List<Classified>, extraImports: Set<String> = emptySet(), override: Map<String, Arg> = emptyMap()): Pair<Sample?, String> {
    val args = mutableListOf<Pair<String, Arg>>()
    val omitted = mutableListOf<String>()
    for (c in wanted) {
      val a = override[c.param.name] ?: represent(c, decl, explicit = mode != "defaults")
      if (a == null) {
        if (!c.param.hasDefault) return null to "its required parameter `${c.param.name}: ${c.param.type.canonical()}` has no representative argument"
        omitted += "${c.param.name}: ${c.param.type.canonical()}"
      } else {
        // An explicit argument equal to the parameter's default shows nothing: the sample could not fail on it.
        // Compared by VALUE for numeric constants of one unit (`16.sp` against `16.0.sp`), by text otherwise.
        // (A factory sample's own argument is the factory under test, whatever its arguments.)
        if (mode != "defaults" && c.param.name !in override && c.param.hasDefault && sameConstant(a.expr, c.param.defaultText) && c.param.type.fq !in SAME_AS_DEFAULT_OK && c.param.type.fq !in remotes && !keepsSoftWrap(decl, c.param.name)) {
          sameAsDefault += "${decl.spec}: `${c.param.name}` = ${a.expr}"
        }
        args += c.param.name to a
      }
    }
    val (call, imports) = callOf(decl, args)
    val (body, extra) = hosted(decl, call)
    val id = "${label(decl)}#$mode"
    val all = imports + extra + extraImports
    return Sample(id, optInImports(decl), body, all) to omitted.joinToString("; ")
  }

  fun emit(): Result {
    val generated = plans.filterIsInstance<Plan.Generated>().filter { !it.hidden }
    val locked = (lock.widgets.keys + lock.modifiers.keys).toSet()
    val accounted = mutableSetOf<String>()
    for (p in generated.sortedBy { it.decl.key }) {
      val decl = p.decl
      val key = decl.key
      val kind = if (decl.kind == DeclKind.WIDGET) "widget" else "modifier"
      val api = label(decl)
      if (key !in locked) continue
      accounted += key
      val elsewhere = coveredBy[decl.spec]
      if (elsewhere != null) {
        // MS4-05b: hand-written same-source samples in another module's tests (coil's own set).
        val support = if (elsewhere.samples.any { it.endsWith("#explicit") }) Support.FULL else Support.DEFAULTS_ONLY
        rows += Row(api, kind, support, elsewhere.samples, "hand-written samples ${elsewhere.samples.joinToString()} in ${elsewhere.by}")
        continue
      }
      val reason = exempt[decl.spec]
      if (reason != null) {
        rows += Row(api, kind, Support.NONE, emptyList(), reason, exempt = true)
        continue
      }
      // Design §46: a widget's `interactionSource` has no value a sample could write (InteractionSourceTest covers it).
      // §61: a carried parameter is sent only to a host that declares its feature, which the corpus' hosts do not (TextSizeTest covers it).
      val crossing = p.params.filter { it.kind != ParamKind.DROP && it.kind != ParamKind.CARRIED && !(it.kind == ParamKind.CONST && p.decl.kind == DeclKind.WIDGET) }
      val required = crossing.filter { !it.param.hasDefault }
      // Two overloads that differ in the type of their optional parameters only (`paddingFrom` in Dp and in TextUnit, §52): a call with
      // the required ones alone fits both, in Compose too, so the defaults sample gives the first optional one.
      val needed = if (generated.any { it.decl !== decl && it.decl.twinOf(decl) }) required + crossing.first { it.param.hasDefault } else required
      val (defaults, why) = write(decl, "defaults", needed)
      if (defaults == null) {
        rows += Row(api, kind, Support.NONE, emptyList(), why)
        continue
      }
      if (crossing.none { it.param.hasDefault }) {
        // Nothing optional: an all-explicit call would be the defaults call again (a duplicate sample counts once).
        sampleList += defaults
        val dropped = p.dropped.map { "${it.param.name}: ${it.param.type.canonical()}" }
        rows += Row(api, kind, Support.FULL, listOf(defaults.id), listOfNotNull("no optional parameter: one sample", dropped.takeIf { it.isNotEmpty() }?.let { "not crossing (an error stub): ${it.joinToString("; ")}" }).joinToString("; "))
        continue
      }
      val (explicit, omitted) = write(decl, "explicit", crossing)
      sampleList += defaults
      if (explicit == null) {
        rows += Row(api, kind, Support.DEFAULTS_ONLY, listOf(defaults.id), omitted)
      } else {
        sampleList += explicit
        // The explicit sample keeps softWrap on so its line limits show; softWrap = false (line limits at their defaults)
        // is a sample of its own, or the corpus could not see a host that drops `softWrap`.
        val softWrap = crossing.firstOrNull { it.param.name == "softWrap" && it.param.type.fq == "kotlin.Boolean" && keepsSoftWrap(decl, "softWrap") }
        val noWrap = softWrap?.let { sw -> write(decl, "nowrap", listOf(sw) + required, override = mapOf("softWrap" to arg("false"))).first }
        noWrap?.let { sampleList += it }
        val dropped = p.dropped.map { "${it.param.name}: ${it.param.type.canonical()}" }
        val notes = listOfNotNull(
          omitted.takeIf { it.isNotEmpty() }?.let { "no argument for: $it" },
          dropped.takeIf { it.isNotEmpty() }?.let { "not crossing (an error stub): ${it.joinToString("; ")}" },
        ).joinToString("; ")
        rows += Row(api, kind, if (omitted.isEmpty()) Support.FULL else Support.PARTIAL, listOfNotNull(defaults.id, explicit.id, noWrap?.id), notes)
      }
    }
    // A lock entry no generated plan carries (an error stub now, or an overload Compose hides).
    for (key in (lock.widgets.keys + lock.modifiers.keys).sorted()) {
      if (key in accounted) continue
      val hidden = generated.any { it.hidden && it.decl.key == key }
      val kind = if (key in lock.widgets) "widget" else "modifier"
      rows += Row(key.substringAfter('/').substringBefore('('), kind, Support.NONE, emptyList(), if (hidden) "an overload Compose now hides; its renderer calls the visible one (design §3)" else "kept in the lock only: no generated stub (an error stub now)")
    }
    // Factories: each is the argument of the first widget parameter of its return type.
    val unexempted = sortedSetOf<String>()
    for (f in factories.filter { it.entry != null && it.error == null }.sortedBy { it.decl.key }) {
      val api = label(f.decl)
      val consumer = generated.filter { it.decl.kind == DeclKind.WIDGET }.firstNotNullOfOrNull { p ->
        p.params.firstOrNull { it.param.type.fq == f.decl.returns.fq && it.kind != ParamKind.DROP }?.let { p to it }
      }
      if (consumer == null) {
        // A factory whose only consumer moved to another group (SIZE_OPTIONS step 3: TimePickerDefaults.colors) is exempted in the config.
        // Keyed by `<package>.<owner>.<name>`, every overload of it.
        val reason = exempt["${f.decl.pkg}.${f.decl.owner}.${f.decl.name}"]
        // Design §29: a factory written here for another group's widget (`factoriesOf`, `moved`) is sampled in that group's
        // corpus; this group's report says so in an exempt entry, which the config must carry (no silent `none` row).
        if (reason == null && f.decl.returns.fq in config.publicConverterTypes) unexempted += "${f.decl.pkg}.${f.decl.owner}.${f.decl.name}"
        rows += Row(api, "factory", Support.NONE, emptyList(), reason ?: "no generated widget takes a ${f.decl.returns.simpleName}", exempt = reason != null)
        continue
      }
      val (p, param) = consumer
      val required = p.params.filter { it.kind != ParamKind.DROP && !it.param.hasDefault && it !== param }
      val (s, why) = write(p.decl, "factory ${label(f.decl)}", listOf(param) + required, override = mapOf(param.param.name to factoryCall(f)))
      if (s == null) {
        rows += Row(api, "factory", Support.NONE, emptyList(), why)
      } else {
        sampleList += s
        rows += Row(api, "factory", Support.FULL, listOf(s.id), "as `${param.param.name}` of ${label(p.decl)}")
      }
    }
    require(unexempted.isEmpty()) {
      "${config.group}: these factories make a type only another group's widget takes (factoriesOf or moved): add a corpus.exempt " +
        "entry for each with its reason (where it is sampled; design §29): ${unexempted.joinToString()}"
    }
    // Remote objects (host-owned state classes): each is exercised by the sample of a widget that takes it.
    for (fq in lock.remotes.keys.sorted()) {
      val users = rows.filter { r -> r.support != Support.NONE && r.kind == "widget" && sampleList.any { s -> s.id in r.samples && fq.substringAfterLast('.').let { n -> "remember$n" in s.body || "$n()" in s.body } } }
      val name = fq.substringAfterLast('.')
      exempt[fq]?.let { reason ->
        rows += Row(name, "remote object", Support.NONE, emptyList(), reason, exempt = true)
        continue
      }
      if (users.isNotEmpty()) {
        rows += Row(name, "remote object", Support.FULL, users.first().samples, "as the state of ${users.first().api}")
      } else {
        // No generated widget takes it: the sample only creates it (the guest's proxy and the host's real state), and draws a marker.
        val made = rememberRemote(fq)
        if (made == null) {
          rows += Row(name, "remote object", Support.NONE, emptyList(), "no same-source form: Compose builds it with `remember { $name() }`, and the guest's proxy with its own `remember$name()`")
          continue
        }
        // It draws a member read from the state at the FIRST composition: Compose's own class gives its initial
        // value, the guest's proxy the value it holds before the host's first report. So the sample detects a
        // proxy whose INITIAL value differs from Compose's (a wrong seed, a missing factory argument); it cannot
        // detect a state that never updates, or a host report that is wrong or never arrives (nothing is driven:
        // the host tests, *StatesRemoteTest, drive the members).
        val member = STATE_MEMBER[name] ?: error("corpus: no member to read from the created state $name: add one to STATE_MEMBER")
        val s = Sample(
          "$name#created",
          emptySet(),
          "val state = ${made.expr}; Text(\"$name \${state.$member}\")",
          made.imports + textImports,
        )
        sampleList += s
        rows += Row(name, "remote object", Support.PARTIAL, listOf(s.id), "created and read, not driven: it draws `state.$member`; no generated widget takes it, and the host tests (*StatesRemoteTest) drive its members")
      }
    }
    // MS4-20c (design §36.1): hand-written guest API with no lock entry, sampled from the config's own bodies.
    // One row per API (its samples, the notes of each in order).
    for ((api, samples) in config.corpusHandSamples.groupBy { it.api }) {
      for (h in samples) sampleList += Sample(h.id, emptySet(), h.body, h.imports.toSet())
      rows += Row(api, "hand-written", Support.FULL, samples.map { it.id }, samples.first().notes)
    }
    return render()
  }

  private fun render(): Result {
    check(sameAsDefault.isEmpty()) { "explicit corpus arguments equal to the parameter's default (a sample cannot fail on them); give the generator another value:\n" + sameAsDefault.joinToString("\n") }
    val functions = sampleList.mapIndexed { i, s -> "S%03d".format(i + 1) to s }
    val duplicates = sampleList.groupBy { it.id }.filter { it.value.size > 1 }.keys
    check(duplicates.isEmpty()) { "corpus sample ids that are not unique: $duplicates" }
    // Two imports of one simple name from different places could not both compile.
    val byName = sampleList.flatMap { it.imports }.toSortedSet().groupBy { it.substringAfterLast('.') }
    val clashes = byName.filter { (n, fqs) -> fqs.size > 1 && fqs.map { it.substringBeforeLast('.') }.distinct().size > 1 && n[0].isLowerCase().not() }
    check(clashes.isEmpty()) { "corpus imports that clash: $clashes" }
    fun source(guest: Boolean): String {
      fun map(fq: String) = if (guest && !fq.startsWith("androidx.compose.runtime.")) "dev.keliver." + fq.removePrefix("androidx.") else fq
      // Opt-in markers are file-level: Compose's own opt-ins, which the guest's API has no class for
      // (a marker the generator does not mirror), are left out of the guest copy.
      val markers = (sampleList.flatMap { it.optIns }.toSet() + "androidx.compose.material3.ExperimentalMaterial3Api")
        .filter { !guest || it !in GUEST_WITHOUT_MARKER }.toSortedSet()
      val imports = (
        sampleList.flatMap { it.imports }.toSet() + markers +
          setOf("androidx.compose.runtime.Composable")
        ).map(::map).toSortedSet()
      val pkg = if (guest) "dev.keliver.compose.core.composeui.samples.guest" else "dev.keliver.compose.core.composeui.samples.native"
      return buildString {
        append("// Generated by keliver-compose-generator (CorpusEmit.kt, MS4-05a): do not edit.\n")
        append("// One sample per lock entry and mode; the guest copy differs from the native one only in imports.\n")
        append("@file:Suppress(\"DEPRECATION\", \"UNUSED_VARIABLE\", \"UNUSED_PARAMETER\", \"RedundantVisibilityModifier\", \"unused\")\n")
        if (markers.isNotEmpty()) append("@file:OptIn(${markers.joinToString { "${it.substringAfterLast('.')}::class" }})\n")
        append("\npackage $pkg\n\n")
        for (i in imports) append("import $i\n")
        append("import dev.keliver.compose.core.composeui.CorpusEntry\n\n")
        for ((fn, s) in functions) {
          append("@Composable\nprivate fun $fn() {\n  ${s.body}\n}\n\n")
        }
        append("internal val generatedCorpus${config.guestFileSuffix}: List<CorpusEntry> = listOf(\n")
        for ((fn, s) in functions) append("  CorpusEntry(\"${s.id}\") { $fn() },\n")
        append(")\n")
      }
    }
    return Result(source(true), source(false), rows, table(config.group, rows), sampleList.size)
  }

  companion object {
    /** The coverage report of group [group]: a SkipUI-style per-API table, one row per lock entry. */
    fun table(group: String, rows: List<Row>): String = buildString {
      append("# Coverage of group $group: the same-source corpus (MS4-05a)\n\n")
      append("Generated by keliver-compose-generator (CorpusEmit.kt); do not edit. One row per entry of the group's lock (an icon group: of its allowlist), in SkipUI's per-API table format.\n")
      append("Support: **full** = an all-defaults sample and an all-explicit sample with an argument for every parameter that crosses; ")
      append("**partial** = the same, with the listed parameters left out (no representative argument for their type yet), or only created; ")
      append("**defaults only** = the all-explicit sample could not be written; **none** = no sample, with the reason.\n\n")
      append("| API | Kind | Support | Samples | Notes |\n| --- | --- | --- | --- | --- |\n")
      for (r in rows.sortedWith(compareBy({ it.kind }, { it.api }))) {
        append("| `${r.api.replace("|", "\\|")}` | ${r.kind} | ${r.support.label} | ${r.samples.size} | ${r.notes.replace("|", "\\|")} |\n")
      }
      val none = rows.filter { it.support == Support.NONE }
      append("\n${rows.size} entries: ${rows.count { it.support == Support.FULL }} full, ${rows.count { it.support == Support.PARTIAL }} partial, ")
      append("${rows.count { it.support == Support.DEFAULTS_ONLY }} defaults only, ${none.size} none (each with its reason); ")
      append("${uncovered(rows).size} uncovered (no sample and no reason).\n")
    }

    private val NUMBER_CONSTANT = Regex("""(-?\d+(?:\.\d+)?)([fFL]?)(?:\.(dp|sp))?""")

    /**
     * Whether the explicit argument [arg] and the parameter's default text [default] are the same value:
     * identical text, or two numeric constants of the same unit that are equal (`16.sp` and `16.0.sp`,
     * `0.5f` and `0.50f`), so a re-spelt default cannot slip through as "explicit".
     */
    internal fun sameConstant(arg: String, default: String?): Boolean {
      if (default == null) return false
      if (arg == default) return true
      val a = NUMBER_CONSTANT.matchEntire(arg.trim()) ?: return false
      val d = NUMBER_CONSTANT.matchEntire(default.trim()) ?: return false
      if (a.groupValues[3] != d.groupValues[3]) return false
      return a.groupValues[1].toBigDecimal().compareTo(d.groupValues[1].toBigDecimal()) == 0
    }

    /** Parameter types whose only representative argument IS the default (a state made by its remember function). */
    private val SAME_AS_DEFAULT_OK = setOf(
      "androidx.compose.foundation.lazy.LazyListState",
      "androidx.compose.foundation.ScrollState",
      // MS4-17: `SwitchDefaults.colors(...)` with any argument is an error stub (its defaults name token values that
      // cannot be read), so the only factory the guest has is the no-argument `colors()`, which IS the default.
      // The Switch sample still draws every other parameter explicitly.
      "androidx.compose.material3.SwitchColors",
    )

    /** Colours fixed by parameter name (the palettes below never contain one of them). */
    internal val FIXED_COLORS = mapOf(
      "containerColor" to "0xFFFFE0B2",
      "contentColor" to "0xFF7A1F1F",
      "disabledContainerColor" to "0xFFD7ECD9",
      "disabledContentColor" to "0xFF1F4D2B",
      "color" to "0xFFB3261E",
      "scrolledContainerColor" to "0xFFC5CAE9",
    )

    // Each palette must be at least as long as the most Color parameters of one class any declaration has
    // (TextFieldDefaults.colors has some 30); colorFor fails on an overflow. The first ten entries are written out and the
    // rest are generated: the hue steps by the golden ratio, so neighbours differ. Every value is distinct (the generator test asserts it).
    private fun hsv(h: Double, s: Double, v: Double): String {
      val i = (h * 6).toInt()
      val f = h * 6 - i
      val p = v * (1 - s)
      val q = v * (1 - f * s)
      val t = v * (1 - (1 - f) * s)
      val (r, g, b) = when (i % 6) {
        0 -> Triple(v, t, p)
        1 -> Triple(q, v, p)
        2 -> Triple(p, v, t)
        3 -> Triple(p, q, v)
        4 -> Triple(t, p, v)
        else -> Triple(v, p, q)
      }
      fun hex(x: Double) = "%02X".format((x * 255).toInt())
      return "0xFF${hex(r)}${hex(g)}${hex(b)}"
    }

    private fun generated(count: Int, s: Double, v: Double): List<String> = (0 until count).map { i -> hsv((i * 0.61803398875) % 1.0, s, v - 0.05 * (i % 3)) }

    internal val PALETTE_DARK = listOf("0xFF1B5E20", "0xFF0D47A1", "0xFF4A148C", "0xFF880E4F", "0xFF3E2723", "0xFF006064", "0xFFBF360C", "0xFF263238", "0xFF33691E", "0xFF311B92") +
      generated(50, 0.85, 0.42)
    internal val PALETTE_PALE = listOf("0xFFFFF9C4", "0xFFE1F5FE", "0xFFF3E5F5", "0xFFFCE4EC", "0xFFE0F2F1", "0xFFFBE9E7", "0xFFF1F8E9", "0xFFEDE7F6", "0xFFFFF3E0", "0xFFE8EAF6") +
      generated(50, 0.14, 0.98)

    /** The member each created-only state sample draws (a read the guest's proxy and Compose's own class both have). */
    private val STATE_MEMBER = mapOf(
      "WideNavigationRailState" to "currentValue",
      "DatePickerState" to "selectedDateMillis",
      "DateRangePickerState" to "selectedStartDateMillis",
      "DrawerState" to "currentValue",
      "PullToRefreshState" to "distanceFraction",
      "RangeSliderState" to "activeRangeStart",
      "SheetState" to "currentValue",
      "SliderState" to "value",
      "SwipeToDismissBoxState" to "currentValue",
      "TooltipState" to "isVisible",
      "TopAppBarState" to "heightOffset",
    )

    /** Compose opt-in markers the generated guest API does not declare (using one there is an error). */
    private val GUEST_WITHOUT_MARKER = setOf("androidx.compose.foundation.layout.ExperimentalLayoutApi")

    /**
     * The entries with neither a sample nor a reason the group's config wrote (the report's check wants
     * none): a reason the generator wrote itself ("no representative argument", "kept in the lock only")
     * does not count, so an entry that drops from a sample to none turns the check red.
     */
    fun uncovered(rows: List<Row>): List<Row> = rows.filter { it.support == Support.NONE && !(it.exempt && it.notes.isNotBlank()) }
  }
}

/**
 * MS4-05a: an icon group's corpus: one sample per allowlisted icon (`Icon(Icons.Filled.Close)`), in the
 * guest and native copies, and the native copy's own resolver over the same names (the test host resolves
 * the guest's icon names with it; the real `IconsCore` resolver is the icon module's, covered by its own
 * tests). One row per icon.
 */
fun iconsCorpus(config: IconsConfig): CorpusEmitter.Result {
  val icons = config.icons.sorted()
  fun source(guest: Boolean): String {
    fun map(fq: String) = if (guest && !fq.startsWith("androidx.compose.runtime.")) "dev.keliver." + fq.removePrefix("androidx.") else fq
    val shared = buildSet {
      add("androidx.compose.material3.Icon")
      add("androidx.compose.material.icons.Icons")
      add("androidx.compose.runtime.Composable")
      for (icon in icons) add("androidx.compose.material.icons.${icon.substringBeforeLast('.').split('.').joinToString(".") { it.lowercase() }}.${icon.substringAfterLast('.')}")
    }
    val imports = shared.map(::map).toSortedSet()
    val pkg = if (guest) "dev.keliver.compose.core.composeui.samples.guest" else "dev.keliver.compose.core.composeui.samples.native"
    return buildString {
      append("// Generated by keliver-compose-generator (CorpusEmit.kt, MS4-05a): do not edit.\n")
      append("// One sample per icon of ${config.group}; the guest copy differs from the native one only in imports.\n")
      append("@file:Suppress(\"UNUSED_VARIABLE\", \"RedundantVisibilityModifier\", \"unused\")\n\n")
      append("package $pkg\n\n")
      for (i in imports) append("import $i\n")
      append("import dev.keliver.compose.core.composeui.CorpusEntry\n")
      if (!guest) append("import dev.keliver.compose.core.composeui.IconResolver\n")
      append("\n")
      for ((i, icon) in icons.withIndex()) append("@Composable\nprivate fun I%03d() {\n  Icon(Icons.$icon, contentDescription = null)\n}\n\n".format(i + 1))
      append("internal val generatedIconCorpus: List<CorpusEntry> = listOf(\n")
      for ((i, icon) in icons.withIndex()) append("  CorpusEntry(\"Icons.$icon#drawn\") { I%03d() },\n".format(i + 1))
      append(")\n")
      if (!guest) {
        append("\n/** The names the guest's icons send, resolved to Compose's own (the test host's resolver for this corpus). */\n")
        append("internal val generatedIconResolver: IconResolver = IconResolver { name ->\n  when (name) {\n")
        for (icon in icons) append("    \"$icon\" -> Icons.$icon\n")
        append("    else -> null\n  }\n}\n")
      }
    }
  }
  val rows = icons.map { icon ->
    CorpusEmitter.Row("Icons.$icon", "icon", CorpusEmitter.Support.FULL, listOf("Icons.$icon#drawn"), "drawn through the test host's resolver over the same allowlist")
  }
  return CorpusEmitter.Result(source(true), source(false), rows, CorpusEmitter.table(config.group, rows), icons.size)
}
