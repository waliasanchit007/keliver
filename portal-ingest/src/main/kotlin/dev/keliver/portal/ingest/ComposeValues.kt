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

import dev.keliver.compose.animation.EnterTransitionCodec
import dev.keliver.compose.animation.ExitTransitionCodec
import dev.keliver.compose.animation.core.AnimationConstants
import dev.keliver.compose.animation.core.AnimationSpecWire
import dev.keliver.compose.animation.core.AnimationSpecWireCodec
import dev.keliver.compose.animation.core.FastOutSlowInEasing
import dev.keliver.compose.animation.core.LinearEasing
import dev.keliver.compose.animation.core.TweenSpec
import dev.keliver.compose.animation.core.wire
import dev.keliver.compose.animation.fadeIn
import dev.keliver.compose.animation.fadeOut
import dev.keliver.compose.foundation.BorderStroke
import dev.keliver.compose.foundation.BorderStrokeCodec
import dev.keliver.compose.foundation.layout.Arrangement
import dev.keliver.compose.foundation.layout.HorizontalArrangementCodec
import dev.keliver.compose.foundation.layout.IntrinsicSize
import dev.keliver.compose.foundation.layout.IntrinsicSizeCodec
import dev.keliver.compose.foundation.layout.PaddingValues
import dev.keliver.compose.foundation.layout.PaddingValuesCodec
import dev.keliver.compose.foundation.layout.VerticalArrangementCodec
import dev.keliver.compose.foundation.pager.PageSize
import dev.keliver.compose.foundation.pager.PageSizeCodec
import dev.keliver.compose.foundation.shape.CircleShape
import dev.keliver.compose.foundation.shape.CornerBasedShape
import dev.keliver.compose.foundation.shape.CornerSize
import dev.keliver.compose.foundation.shape.CutCornerShape
import dev.keliver.compose.foundation.shape.RoundedCornerShape
import dev.keliver.compose.foundation.shape.ZeroCornerSize
import dev.keliver.compose.ui.Alignment
import dev.keliver.compose.ui.AlignmentCodec
import dev.keliver.compose.ui.HorizontalAlignmentCodec
import dev.keliver.compose.ui.VerticalAlignmentCodec
import dev.keliver.compose.ui.graphics.BlendMode
import dev.keliver.compose.ui.graphics.Color
import dev.keliver.compose.ui.graphics.ColorCodec
import dev.keliver.compose.ui.graphics.ColorFilter
import dev.keliver.compose.ui.graphics.ColorFilterCodec
import dev.keliver.compose.ui.graphics.ColorRefs
import dev.keliver.compose.ui.graphics.FilterQuality
import dev.keliver.compose.ui.graphics.FilterQualityCodec
import dev.keliver.compose.ui.graphics.RectangleShape
import dev.keliver.compose.ui.graphics.Shape
import dev.keliver.compose.ui.graphics.ShapeCodec
import dev.keliver.compose.ui.graphics.ShapeReference
import dev.keliver.compose.ui.graphics.painter.ColorPainter
import dev.keliver.compose.ui.graphics.painter.Painter
import dev.keliver.compose.ui.graphics.painter.PainterCodec
import dev.keliver.compose.ui.graphics.painter.VectorPainter
import dev.keliver.compose.ui.graphics.vector.ImageVector
import dev.keliver.compose.ui.graphics.vector.ImageVectorCodec
import dev.keliver.compose.ui.layout.ContentScale
import dev.keliver.compose.ui.layout.ContentScaleCodec
import dev.keliver.compose.ui.state.ToggleableState
import dev.keliver.compose.ui.state.ToggleableStateCodec
import dev.keliver.compose.ui.text.TextStyle
import dev.keliver.compose.ui.text.TextStyleCodec
import dev.keliver.compose.ui.text.font.FontFamily
import dev.keliver.compose.ui.text.font.FontFamilyCodec
import dev.keliver.compose.ui.text.font.FontStyle
import dev.keliver.compose.ui.text.font.FontStyleCodec
import dev.keliver.compose.ui.text.font.FontWeight
import dev.keliver.compose.ui.text.font.FontWeightCodec
import dev.keliver.compose.ui.text.style.TextAlign
import dev.keliver.compose.ui.text.style.TextAlignCodec
import dev.keliver.compose.ui.text.style.TextDecoration
import dev.keliver.compose.ui.text.style.TextDecorationCodec
import dev.keliver.compose.ui.text.style.TextOverflow
import dev.keliver.compose.ui.text.style.TextOverflowCodec
import dev.keliver.compose.ui.unit.Dp
import dev.keliver.compose.ui.unit.DpCodec
import dev.keliver.compose.ui.unit.TextUnit
import dev.keliver.compose.ui.unit.TextUnitCodec
import dev.keliver.compose.ui.unit.em
import dev.keliver.compose.ui.unit.sp
import dev.keliver.compose.wire.FloatRangeWire
import dev.keliver.compose.wire.JsonCodec
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.float
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.jetbrains.kotlin.lexer.KtTokens
import org.jetbrains.kotlin.psi.KtBinaryExpression
import org.jetbrains.kotlin.psi.KtCallExpression
import org.jetbrains.kotlin.psi.KtConstantExpression
import org.jetbrains.kotlin.psi.KtDotQualifiedExpression
import org.jetbrains.kotlin.psi.KtExpression
import org.jetbrains.kotlin.psi.KtNameReferenceExpression
import org.jetbrains.kotlin.psi.KtParenthesizedExpression
import org.jetbrains.kotlin.psi.KtPrefixExpression
import org.jetbrains.kotlin.psi.KtValueArgument

/**
 * ED0 spike (docs/ED0_SPIKE.md): Compose values — `16.dp`, `12.sp`, `Color(0xFF…)`,
 * `MaterialTheme.colorScheme.primary`, `RoundedCornerShape(12.dp)`, `TextStyle(…)`,
 * `LocalTextStyle.current.copy(…)`, `Arrangement.spacedBy(8.dp)`, `Icons.Filled.Search` — read
 * into the guest's own mirrors (keliver-compose-values) and kept as their wire JSON, which is what
 * the canvas decodes and what the device's protocol carries. A fixed table, not an interpreter:
 * anything else is not grammar, and its call becomes RawCode with the reason.
 *
 * [spell] is the inverse: a value's canonical Kotlin, with the imports it needs. Ingest of a spelled
 * value gives back the same JSON ([ComposeValuesTest] checks every kind), so write-back of a changed
 * value reads back as the document.
 */
internal object ComposeValues {
  /** What a value reads as: its wire JSON, or why it is not grammar. */
  sealed interface Read {
    data class Ok(val json: String) : Read
    data class No(val why: String) : Read
  }

  /** Reads [e] as a value of the guest type [type]. */
  fun read(e: KtExpression, type: String): Read {
    handValueAlias(type)?.let { return read(e, it) }
    val x = unparen(e)
    if (x.text == "null") return Read.No("`null` is not a ${type.substringAfterLast('.')}")
    if (type == FLOAT_RANGE) return floatRange(x)
    if (type == GRID_CELLS) return gridCells(x, "GridCells")
    if (type == STAGGERED_GRID_CELLS) return gridCells(x, "StaggeredGridCells")
    if (type == LONG) return longLiteral(x)
    rememberedState(x, type)?.let { return it }
    keptBrush(x, type)?.let { return it }
    keptInsets(x, type)?.let { return it }
    val handValue: Any? = try {
      when (type) {
        // MS4-29f: the guest's own small mirrors (an enum's name, a page size, a solid border) the widget API takes by name.
        INTRINSIC_SIZE -> named(x, "IntrinsicSize", INTRINSIC_SIZES)
        TOGGLEABLE_STATE -> named(x, "ToggleableState", TOGGLEABLE_STATES)
        PAGE_SIZE -> pageSize(x)
        BORDER_STROKE -> borderStroke(x)
        PAINTER -> painter(x)
        COLOR_FILTER -> colorFilter(x)
        ENTER_TRANSITION -> call(x)?.takeIf { it.receiver == null && it.name == "fadeIn" && it.args.isEmpty() }?.let { fadeIn() }
        EXIT_TRANSITION -> call(x)?.takeIf { it.receiver == null && it.name == "fadeOut" && it.args.isEmpty() }?.let { fadeOut() }
        FINITE_ANIMATION_SPEC -> tweenSpec(x)
        DP -> dp(x)
        TEXT_UNIT -> textUnit(x)
        COLOR -> color(x)
        SHAPE -> shape(x)
        TEXT_STYLE -> textStyle(x)
        FONT_WEIGHT -> fontWeight(x)
        FONT_STYLE -> named(x, "FontStyle", FONT_STYLES)
        FONT_FAMILY -> named(x, "FontFamily", FONT_FAMILIES)
        TEXT_ALIGN -> named(x, "TextAlign", TEXT_ALIGNS)
        TEXT_OVERFLOW -> named(x, "TextOverflow", TEXT_OVERFLOWS)
        TEXT_DECORATION -> named(x, "TextDecoration", TEXT_DECORATIONS)
        ALIGNMENT -> named(x, "Alignment", ALIGNMENTS)
        ALIGNMENT_H -> named(x, "Alignment", H_ALIGNMENTS)
        ALIGNMENT_V -> named(x, "Alignment", V_ALIGNMENTS)
        ARRANGEMENT_H -> arrangement(x, H_ARRANGEMENTS, H_ALIGNMENTS)
        ARRANGEMENT_V -> arrangement(x, V_ARRANGEMENTS, V_ALIGNMENTS)
        PADDING_VALUES -> paddingValues(x)
        CONTENT_SCALE -> named(x, "ContentScale", CONTENT_SCALES)
        IMAGE_VECTOR -> icon(x)
        FILTER_QUALITY -> named(x, "FilterQuality", FILTER_QUALITIES)
        else -> null
      }
    } catch (e: IllegalArgumentException) {
      return Read.No("`${x.text.oneLine()}`: ${e.message}")
    }
    if (handValue != null) return Read.Ok(encode(type, handValue))
    // A border a `*Defaults` factory makes (`ButtonDefaults.outlinedButtonBorder(enabled = false)`) is a factory call below.
    ownIconReason(x, type)?.let { return Read.No(it) }
    if (type in HAND_VALUE_TYPES && type != BORDER_STROKE) {
      return Read.No("`${x.text.oneLine()}` is not a ${type.substringAfterLast('.')} the ED0 value table reads")
    }
    if (GeneratedComposeValueTable.supports(type)) {
      return try {
        GeneratedComposeValueTable.read(x, type)!!
      } catch (e: IllegalArgumentException) {
        Read.No("`${x.text.oneLine()}`: ${e.message}")
      }
    }
    val factories = ComposeIngest.catalog().factoriesMaking(type)
    if (factories.isNotEmpty()) return readFactory(x, type, factories)
    return Read.No("a ${type.substringAfterLast('.')} value is not in the ED0 value table")
  }

  /**
   * MS4-17i: `ButtonDefaults.buttonColors(containerColor = …)`, a value only a `*Defaults` factory makes, as the guest's
   * recorded call `{"f":<factory tag>,"a":{"<parameter tag>":<value>}}` (DefaultsCall): the arguments the source writes, each in
   * its type's wire form. The generator's editor metadata lists the factories (`factories`), so a new factory needs no change here.
   */
  private fun readFactory(x: KtExpression, type: String, factories: List<ComposeCatalog.Factory>): Read {
    val simple = type.substringAfterLast('.')
    val shown = "`${x.text.oneLine()}`"
    val parsed = parsedCall(x)
    val owner = parsed?.receiver?.let { path(it) }?.lastOrNull()
    if (parsed == null || owner == null) return Read.No("$shown is not a $simple (a call of one of ${factories.map { it.owner.substringAfterLast('.') + "." + it.name }.distinct().joinToString()})")
    val named = factories.filter { it.name == parsed.name && it.owner.substringAfterLast('.') == owner }
    if (named.isEmpty()) return Read.No("$shown is not a $simple a generated `*Defaults` factory makes")
    for (f in named) {
      val params = f.params.map { GeneratedComposeValueTable.Parameter(it.name, it.type, it.optional, false) }
      val values = sourceArgs(parsed, params) ?: continue
      val args = linkedMapOf<String, JsonElement>()
      var fits = true
      for (p in f.params) {
        val expression = values[p.name]?.singleOrNull()?.getArgumentExpression() ?: continue
        val encoded = encodeArgument(expression, p.type + if (p.nullable) "?" else "")
        if (encoded == null) {
          fits = false
          break
        }
        args[p.tag.toString()] = encoded
      }
      if (!fits) continue
      val wire = buildJsonObject {
        put("f", JsonPrimitive(f.tag))
        if (args.isNotEmpty()) put("a", JsonObject(args))
      }
      return Read.Ok(Json.encodeToString(JsonElement.serializer(), wire))
    }
    return Read.No("$shown matches no overload of $owner.${parsed.name} with arguments the ED0 value table reads")
  }

  /** The Kotlin of the recorded factory call [wire] (`{"f":…}`), or null when [type] has no such factory. */
  private fun spellFactory(type: String, wire: JsonObject): Spelled? {
    val f = ComposeIngest.catalog().factoryByTag(wire["f"]?.jsonPrimitive?.int ?: return null)?.takeIf { it.returns == type.removeSuffix("?") } ?: return null
    val args = wire["a"] as? JsonObject ?: JsonObject(emptyMap())
    val imports = linkedSetOf(f.owner)
    val parts = f.params.mapNotNull { p ->
      val v = args[p.tag.toString()] ?: return@mapNotNull null
      "${p.name} = " + if (v is JsonNull) "null" else SemanticsBlocks.value(p.type, v, imports)
    }
    return Spelled("${f.owner.substringAfterLast('.')}.${f.name}(${parts.joinToString(", ")})", imports)
  }

  /** A Float literal (`1f`, `0.5f`, `1.0F`), or null. */
  fun floatLiteral(e: KtExpression): Float? {
    val t = unparen(e).text.trim()
    return Regex("""-?(\d+(\.\d+)?|\.\d+)[fF]""").matchEntire(t)?.let { t.dropLast(1).toFloat() }
  }

  // ── Spelling (write-back) ───────────────────────────────────────────────────────────────────

  /** A value's canonical Kotlin and the imports it needs. */
  data class Spelled(val text: String, val imports: Set<String>)

  /** The canonical spelling of the wire value [json] of the guest type [type]. */
  fun spell(type: String, json: String): Spelled {
    if (type == SemanticsBlocks.BLOCK_TYPE) return SemanticsBlocks.spell(json)
    handValueAlias(type)?.let { return spell(it, json) }
    val j = Json.parseToJsonElement(json)
    if (j is JsonNull) return Spelled("null", emptySet())
    if (type == LONG) return Spelled(j.jsonPrimitive.content, emptySet())
    if (j is JsonObject && CODE_KEY in j && (isStateType(type) || type == BRUSH || type == WINDOW_INSETS)) return Spelled(j.getValue(CODE_KEY).jsonPrimitive.content, emptySet())
    if (type == GRID_CELLS) return spellGridCells("GridCells", j)
    if (type == STAGGERED_GRID_CELLS) return spellGridCells("StaggeredGridCells", j)
    if (type == FLOAT_RANGE) return FloatRangeWire.Codec.fromJson(j).let { Spelled("${floatText(it.start)}..${floatText(it.endInclusive)}", emptySet()) }
    if (j is JsonObject && "f" in j) spellFactory(type, j)?.let { return it }
    if (GeneratedComposeValueTable.supports(type) && type !in HAND_VALUE_TYPES) {
      return GeneratedComposeValueTable.spell(type, json) ?: error("no spelling for $type")
    }
    return when (type) {
      DP -> DpCodec.fromJson(j).value.let { v ->
        if (v.isNaN()) Spelled("Dp.Unspecified", setOf("$UNIT.Dp")) else Spelled("${num(v)}.dp", setOf("$UNIT.dp"))
      }
      TEXT_UNIT -> spellTextUnit(TextUnitCodec.fromJson(j))
      COLOR -> spellColor(ColorCodec.fromJson(j))
      SHAPE -> spellShape(ShapeCodec.fromJson(j))
      TEXT_STYLE -> spellTextStyle(TextStyleCodec.fromJson(j))
      FONT_WEIGHT -> spellFontWeight(FontWeightCodec.fromJson(j))
      FONT_STYLE -> spellNamed("FontStyle", FONT, FONT_STYLES, FontStyleCodec.fromJson(j))
      FONT_FAMILY -> spellNamed("FontFamily", FONT, FONT_FAMILIES, FontFamilyCodec.fromJson(j))
      TEXT_ALIGN -> spellNamed("TextAlign", STYLE, TEXT_ALIGNS, TextAlignCodec.fromJson(j))
      TEXT_OVERFLOW -> spellNamed("TextOverflow", STYLE, TEXT_OVERFLOWS, TextOverflowCodec.fromJson(j))
      TEXT_DECORATION -> spellNamed("TextDecoration", STYLE, TEXT_DECORATIONS, TextDecorationCodec.fromJson(j))
      ALIGNMENT -> spellNamed("Alignment", "dev.keliver.compose.ui", ALIGNMENTS, AlignmentCodec.fromJson(j))
      ALIGNMENT_H -> spellNamed("Alignment", "dev.keliver.compose.ui", H_ALIGNMENTS, HorizontalAlignmentCodec.fromJson(j))
      ALIGNMENT_V -> spellNamed("Alignment", "dev.keliver.compose.ui", V_ALIGNMENTS, VerticalAlignmentCodec.fromJson(j))
      ARRANGEMENT_H -> spellArrangement(j, H_ARRANGEMENTS, H_ALIGNMENTS)
      ARRANGEMENT_V -> spellArrangement(j, V_ARRANGEMENTS, V_ALIGNMENTS)
      PADDING_VALUES -> spellPadding(j)
      CONTENT_SCALE -> spellNamed("ContentScale", "dev.keliver.compose.ui.layout", CONTENT_SCALES, ContentScaleCodec.fromJson(j))
      IMAGE_VECTOR -> spellIcon(j)
      FILTER_QUALITY -> spellNamed("FilterQuality", GRAPHICS, FILTER_QUALITIES, FilterQualityCodec.fromJson(j))
      INTRINSIC_SIZE -> spellNamed("IntrinsicSize", "dev.keliver.compose.foundation.layout", INTRINSIC_SIZES, IntrinsicSizeCodec.fromJson(j))
      TOGGLEABLE_STATE -> spellNamed("ToggleableState", "dev.keliver.compose.ui.state", TOGGLEABLE_STATES, ToggleableStateCodec.fromJson(j))
      PAGE_SIZE -> spellPageSize(PageSizeCodec.fromJson(j))
      BORDER_STROKE -> BorderStrokeCodec.fromJson(j).let { b ->
        val width = DpCodec.toJson(b.width).let { spell(DP, it.toString()) }
        val color = spellColor(b.color)
        Spelled("BorderStroke(${width.text}, ${color.text})", setOf("dev.keliver.compose.foundation.BorderStroke") + width.imports + color.imports)
      }
      PAINTER -> when (val p = PainterCodec.fromJson(j)) {
        is VectorPainter -> spellIcon(j.jsonObject.getValue("vec")).let { Spelled("rememberVectorPainter(${it.text})", it.imports + "$GRAPHICS.vector.rememberVectorPainter") }
        is ColorPainter -> spellColor(p.color).let { Spelled("ColorPainter(${it.text})", it.imports + "$GRAPHICS.painter.ColorPainter") }
        else -> error("no spelling for the painter $p")
      }
      ENTER_TRANSITION -> if (j == EnterTransitionCodec.toJson(fadeIn())) Spelled("fadeIn()", setOf("dev.keliver.compose.animation.fadeIn")) else error("no spelling for the transition $j")
      EXIT_TRANSITION -> if (j == ExitTransitionCodec.toJson(fadeOut())) Spelled("fadeOut()", setOf("dev.keliver.compose.animation.fadeOut")) else error("no spelling for the transition $j")
      FINITE_ANIMATION_SPEC -> spellTween(j)
      COLOR_FILTER -> ColorFilterCodec.fromJson(j).let { f ->
        require(f.blendMode == BlendMode.SrcIn) { "no spelling for a ColorFilter with the blend mode ${f.blendMode}" }
        spellColor(f.color).let { Spelled("ColorFilter.tint(${it.text})", it.imports + "$GRAPHICS.ColorFilter") }
      }
      else -> error("no spelling for $type")
    }
  }

  // ── Reading ─────────────────────────────────────────────────────────────────────────────────

  private fun unparen(e: KtExpression): KtExpression = when (e) {
    is KtParenthesizedExpression -> e.expression?.let(::unparen) ?: e
    else -> e
  }

  /** `a.b.c` as its names, or null when [e] is not a plain name chain. */
  private fun path(e: KtExpression): List<String>? = when (val x = unparen(e)) {
    is KtNameReferenceExpression -> listOf(x.getReferencedName())
    is KtDotQualifiedExpression -> {
      val sel = x.selectorExpression as? KtNameReferenceExpression ?: return null
      path(x.receiverExpression)?.plus(sel.getReferencedName())
    }
    else -> null
  }

  /** A call `name(args)` with an optional receiver: (receiver, name, arguments). */
  private class Call(val receiver: KtExpression?, val name: String, val args: List<KtValueArgument>) {
    fun named(n: String): KtExpression? = args.firstOrNull { it.getArgumentName()?.asName?.asString() == n }?.getArgumentExpression()
    fun positional(i: Int): KtExpression? = args.getOrNull(i)?.takeIf { it.getArgumentName() == null }?.getArgumentExpression()
    fun arg(i: Int, n: String): KtExpression? = named(n) ?: positional(i)
    val names: Set<String> get() = args.mapNotNull { it.getArgumentName()?.asName?.asString() }.toSet()
  }

  private fun call(e: KtExpression): Call? = when (val x = unparen(e)) {
    is KtCallExpression -> (x.calleeExpression as? KtNameReferenceExpression)?.let { Call(null, it.getReferencedName(), x.valueArguments) }
      ?.takeIf { x.lambdaArguments.isEmpty() && x.typeArgumentList == null }
    is KtDotQualifiedExpression -> (x.selectorExpression as? KtCallExpression)?.let { c ->
      (c.calleeExpression as? KtNameReferenceExpression)?.let { Call(x.receiverExpression, it.getReferencedName(), c.valueArguments) }
        ?.takeIf { c.lambdaArguments.isEmpty() && c.typeArgumentList == null }
    }
    else -> null
  }

  private data class ParsedCall(val receiver: KtExpression?, val name: String, val args: List<KtValueArgument>)

  private fun parsedCall(e: KtExpression): ParsedCall? = when (val x = unparen(e)) {
    is KtCallExpression -> (x.calleeExpression as? KtNameReferenceExpression)?.let {
      ParsedCall(null, it.getReferencedName(), x.valueArguments)
    }?.takeIf { x.lambdaArguments.isEmpty() && x.typeArgumentList == null }
    is KtDotQualifiedExpression -> (x.selectorExpression as? KtCallExpression)?.let { c ->
      (c.calleeExpression as? KtNameReferenceExpression)?.let {
        ParsedCall(x.receiverExpression, it.getReferencedName(), c.valueArguments)
      }?.takeIf { c.lambdaArguments.isEmpty() && c.typeArgumentList == null }
    }
    else -> null
  }

  private fun ownerNames(owner: String): List<String> {
    val type = owner.removeSuffix(".Companion")
    val parts = type.split('.')
    val found = parts.indexOfFirst { it.firstOrNull()?.isUpperCase() == true }
    val first = if (found < 0) parts.lastIndex else found
    return parts.drop(first)
  }

  private fun ownerMatches(path: List<String>, owner: String): Boolean {
    val names = ownerNames(owner)
    return path.takeLast(names.size) == names || path.takeLast(1) == names.take(1)
  }

  private fun matchesProducer(e: KtExpression, producer: GeneratedComposeValueTable.Producer): Pair<KtExpression?, ParsedCall?>? {
    val path = path(e)
    if (producer.kind == "static_prop" || producer.kind == "package_prop") {
      if (path == null || path.lastOrNull() != producer.name) return null
      if (producer.kind == "static_prop" && (path.size < 2 || !ownerMatches(path.dropLast(1), producer.owner ?: return null))) return null
      if (producer.kind == "package_prop" && path.size != 1) return null
      return null to null
    }
    val parsed = parsedCall(e) ?: return null
    val matches = when (producer.kind) {
      "ctor", "package_fn" -> parsed.receiver == null && parsed.name == producer.name
      "static" -> parsed.name == producer.name && parsed.receiver?.let { ownerMatches(path(it) ?: return null, producer.owner ?: return null) } == true
      "member" -> parsed.name == producer.name && parsed.receiver != null
      else -> false
    }
    if (!matches) return null
    return (if (producer.kind == "member") parsed.receiver else null) to parsed
  }

  private fun sourceArgs(
    parsed: ParsedCall?,
    params: List<GeneratedComposeValueTable.Parameter>,
  ): Map<String, List<KtValueArgument>>? {
    if (parsed == null) return if (params.isEmpty()) emptyMap() else null
    val varargIndex = params.indexOfFirst { it.vararg }
    if (varargIndex >= 0 && parsed.args.none { it.getArgumentName() != null }) {
      val positional = parsed.args
      if (positional.size < varargIndex) return null
      val remaining = positional.size - varargIndex
      val trailingCount = params.size - varargIndex - 1
      for (tailCount in minOf(remaining, trailingCount) downTo 0) {
        val values = linkedMapOf<String, MutableList<KtValueArgument>>()
        var compatible = true
        for (index in 0 until varargIndex) {
          val argument = positional[index]
          val expression = argument.getArgumentExpression() ?: return null
          if (encodeArgument(expression, params[index].type) == null) {
            compatible = false
            break
          }
          values[params[index].name] = mutableListOf(argument)
        }
        if (!compatible) continue
        val varargItems = remaining - tailCount
        val vararg = params[varargIndex]
        val varargValues = positional.subList(varargIndex, varargIndex + varargItems)
        if (varargValues.any { argument ->
            val expression = argument.getArgumentExpression() ?: return null
            encodeVarargArgument(expression, vararg.type, argument.getSpreadElement() != null) == null
          }
        ) {
          continue
        }
        values[vararg.name] = varargValues.toMutableList()
        for (offset in 0 until tailCount) {
          val parameterIndex = varargIndex + 1 + offset
          val argument = positional[varargIndex + varargItems + offset]
          val expression = argument.getArgumentExpression() ?: return null
          if (encodeArgument(expression, params[parameterIndex].type) == null) {
            compatible = false
            break
          }
          values[params[parameterIndex].name] = mutableListOf(argument)
        }
        if (!compatible) continue
        if (params.any { !it.optional && !it.vararg && it.name !in values }) continue
        return values
      }
      return null
    }
    val byName = params.withIndex().associate { it.value.name to it.index }
    val values = linkedMapOf<String, MutableList<KtValueArgument>>()
    var positional = 0
    var sawNamed = false
    for (argument in parsed.args) {
      argument.getArgumentExpression() ?: return null
      val named = argument.getArgumentName()?.asName?.asString()
      val index = if (named != null) {
        sawNamed = true
        byName[named] ?: return null
      } else {
        if (sawNamed || positional >= params.size) return null
        positional
      }
      val parameter = params[index]
      val group = values.getOrPut(parameter.name) { mutableListOf() }
      if (named != null && group.isNotEmpty() && !parameter.vararg) return null
      if (named == null && parameter.vararg) {
        group += argument
      } else {
        if (group.isNotEmpty() && !parameter.vararg) return null
        group += argument
      }
      if (named == null && !parameter.vararg) positional++
    }
    for (parameter in params) {
      if (parameter.name !in values && !parameter.optional && !parameter.vararg) return null
      if (parameter.vararg) values.putIfAbsent(parameter.name, mutableListOf())
    }
    return values
  }

  internal fun readCallRecord(
    e: KtExpression,
    type: String,
    producers: List<GeneratedComposeValueTable.Producer>,
  ): Read {
    val x = unparen(e)
    for (producer in producers) {
      val matched = matchesProducer(x, producer) ?: continue
      val (receiver, parsed) = matched
      val values = sourceArgs(parsed, producer.params) ?: continue
      val args = linkedMapOf<String, JsonElement>()
      var replayable = true
      for (parameter in producer.params) {
        val sourceArguments = values[parameter.name].orEmpty()
        if (parameter.vararg) {
          val encoded = mutableListOf<JsonElement>()
          for (argument in sourceArguments) {
            val expression = argument.getArgumentExpression()
            if (expression == null) {
              replayable = false
              break
            }
            val spread = argument.getSpreadElement() != null
            val item = encodeVarargArgument(expression, parameter.type, spread)
            if (item == null) {
              replayable = false
              break
            }
            if (spread) {
              val spreadItems = item as? JsonArray
              if (spreadItems == null) {
                replayable = false
                break
              }
              encoded.addAll(spreadItems)
            } else {
              encoded += item
            }
          }
          if (!replayable) break
          args[parameter.name] = JsonArray(encoded)
        } else {
          val expression = sourceArguments.singleOrNull()?.getArgumentExpression() ?: continue
          val encoded = encodeArgument(expression, parameter.type)
          if (encoded == null) {
            replayable = false
            break
          }
          args[parameter.name] = encoded
        }
      }
      if (!replayable) continue
      val on = if (producer.kind == "member") {
        val owner = producer.owner ?: continue
        val read = read(receiver ?: continue, owner) as? Read.Ok ?: continue
        Json.parseToJsonElement(read.json)
      } else {
        null
      }
      val wire = buildJsonObject {
        put("call", JsonPrimitive(producer.tag))
        if (on != null) put("on", on)
        if (args.isNotEmpty()) put("args", JsonObject(args))
      }
      return Read.Ok(Json.encodeToString(JsonElement.serializer(), wire))
    }
    val simple = type.substringAfterLast('.').removeSuffix("?")
    return Read.No("`${x.text.oneLine()}` is not a $simple the ED0 value table reads")
  }

  private fun listArgumentExpressions(e: KtExpression): List<KtExpression>? {
    val parsed = parsedCall(e) ?: return null
    if (parsed.receiver != null || parsed.name !in setOf("arrayOf", "listOf")) return null
    return parsed.args.map { it.getArgumentExpression() ?: return null }
  }

  private fun encodeVarargArgument(e: KtExpression, type: String, spread: Boolean): JsonElement? {
    if (!spread) return encodeArgument(e, type)
    val items = listArgumentExpressions(e) ?: return null
    return JsonArray(items.map { encodeArgument(it, type) ?: return null })
  }

  internal fun encodeArgument(e: KtExpression, declaredType: String): JsonElement? {
    val nullable = declaredType.endsWith("?")
    val type = declaredType.removeSuffix("?")
    if (unparen(e).text == "null") return if (nullable) JsonNull else null
    val generic = type.substringBefore('<')
    val arguments = type.substringAfter('<', "").removeSuffix(">").takeIf { '<' in type }?.splitTypeArguments().orEmpty()
    if (generic == "kotlin.collections.List" && arguments.size == 1) {
      val items = listArgumentExpressions(e) ?: return null
      return JsonArray(items.map { encodeArgument(it, arguments.single()) ?: return null })
    }
    if (generic == "kotlin.Pair" && arguments.size == 2) {
      val c = parsedCall(e)
      val items = when {
        c != null && c.receiver == null && c.name == "Pair" && c.args.size == 2 -> c.args.map { it.getArgumentExpression() ?: return null }
        e is org.jetbrains.kotlin.psi.KtBinaryExpression && e.operationReference.text == "to" ->
          listOf(e.left ?: return null, e.right ?: return null)
        else -> return null
      }
      return JsonArray(items.zip(arguments).map { (item, t) -> encodeArgument(item, t) ?: return null })
    }
    val expression = unparen(e)
    return when (generic) {
      FLOAT_RANGE -> (floatRange(expression) as? Read.Ok)?.let { Json.parseToJsonElement(it.json) }
      "kotlin.Boolean" -> expression.text.toBooleanStrictOrNull()?.let { JsonPrimitive(it) }
      "kotlin.Int" -> intLit(expression)?.let(::JsonPrimitive)
      "kotlin.Long" -> expression.text.trim().removeSuffix("L").toLongOrNull()?.let(::JsonPrimitive)
      "kotlin.Float" -> floatArgument(expression)?.let(::floatWire)
      "kotlin.Double" -> doubleLiteral(expression)?.let(::JsonPrimitive)
      "kotlin.String" -> stringLiteral(expression)
      "kotlin.Char" -> charLiteral(expression)
      "androidx.compose.ui.unit.Dp" -> dp(expression)?.let { DpCodec.toJson(it) }
      "androidx.compose.ui.unit.TextUnit" -> textUnit(expression)?.let { TextUnitCodec.toJson(it) }
      "androidx.compose.ui.graphics.Color" -> color(expression)?.let { ColorCodec.toJson(it) }
      "androidx.compose.ui.geometry.Offset" -> geometryArray(expression, "Offset", 2)
      "androidx.compose.ui.geometry.Size" -> geometryArray(expression, "Size", 2)
      "androidx.compose.ui.geometry.Rect" -> geometryArray(expression, "Rect", 4)
      else -> {
        val result = read(expression, generic) as? Read.Ok ?: return null
        Json.parseToJsonElement(result.json)
      }
    }
  }

  private fun handValueAlias(type: String): String? = when (type) {
    "androidx.compose.ui.Alignment.Horizontal" -> ALIGNMENT_H
    "androidx.compose.ui.Alignment.Vertical" -> ALIGNMENT_V
    "androidx.compose.foundation.layout.Arrangement.Horizontal" -> ARRANGEMENT_H
    "androidx.compose.foundation.layout.Arrangement.Vertical" -> ARRANGEMENT_V
    "androidx.compose.ui.graphics.vector.ImageVector" -> IMAGE_VECTOR
    else -> null
  }

  private fun String.splitTypeArguments(): List<String> {
    val out = mutableListOf<String>()
    var depth = 0
    var start = 0
    for (i in indices) {
      when (this[i]) {
        '<' -> depth++
        '>' -> depth--
        ',' -> if (depth == 0) {
          out += substring(start, i).trim()
          start = i + 1
        }
      }
    }
    if (isNotEmpty()) out += substring(start).trim()
    return out
  }

  private fun stringLiteral(e: KtExpression): JsonElement? {
    val text = e.text
    if (text.startsWith("\"\"\"") && text.endsWith("\"\"\"")) {
      val value = text.substring(3, text.length - 3)
      return value.takeUnless { '$' in it }?.let(::JsonPrimitive)
    }
    if (!text.startsWith('"') || !text.endsWith('"') || '$' in text) return null
    return runCatching { Json.parseToJsonElement(text) as? JsonPrimitive }.getOrNull()?.takeIf { it.isString }
  }

  /** MS4-17e (§30.2): a `Char` literal (`'*'`, `'\u2022'`, `'\n'`) as the one-character string it travels as in a record. */
  private fun charLiteral(e: KtExpression): JsonElement? {
    val text = e.text
    if (text.length < 3 || !text.startsWith('\'') || !text.endsWith('\'')) return null
    val body = text.substring(1, text.length - 1)
    val c = when {
      body.length == 1 && body[0] != '\\' && body[0] != '\'' -> body[0]
      body.length == 6 && body.startsWith("\\u") -> body.substring(2).toIntOrNull(16)?.toChar() ?: return null
      body.length == 2 && body[0] == '\\' -> when (body[1]) {
        'n' -> '\n'
        'r' -> '\r'
        't' -> '\t'
        'b' -> '\b'
        '\'', '"', '\\', '$' -> body[1]
        else -> return null
      }
      else -> return null
    }
    return JsonPrimitive(c.toString())
  }

  private fun charText(c: Char): String = when {
    c == '\'' -> "\\'"
    c == '\\' -> "\\\\"
    c == '\n' -> "\\n"
    c == '\r' -> "\\r"
    c == '\t' -> "\\t"
    c.code < 0x20 || c.code > 0x7E -> "\\u" + c.code.toString(16).padStart(4, '0')
    else -> c.toString()
  }

  private fun floatWire(value: Float): JsonElement = when {
    value.isNaN() -> JsonPrimitive("NaN")
    value == Float.POSITIVE_INFINITY -> JsonPrimitive("inf")
    value == Float.NEGATIVE_INFINITY -> JsonPrimitive("-inf")
    else -> JsonPrimitive(value)
  }

  private fun geometryArray(e: KtExpression, name: String, size: Int): JsonElement? {
    val c = parsedCall(e) ?: return null
    if (c.receiver != null || c.name != name || c.args.size != size) return null
    val values = c.args.map { arg ->
      val expression = arg.getArgumentExpression() ?: return null
      if (expression.text == "Float.NaN") JsonNull else number(expression)?.let(::floatWire) ?: return null
    }
    return JsonArray(values)
  }

  internal fun spellCallRecord(
    type: String,
    json: String,
    byTag: Map<Int, GeneratedComposeValueTable.Producer>,
  ): Spelled? {
    val wire = Json.parseToJsonElement(json) as? JsonObject ?: return null
    val tag = wire["call"]?.jsonPrimitive?.int ?: return null
    val producer = byTag[tag] ?: return null
    if (type !in producer.accepts) return null
    val args = wire["args"] as? JsonObject ?: JsonObject(emptyMap())
    val spelledArguments = mutableListOf<Pair<Int, String>>()
    val imports = linkedSetOf<String>()
    for ((index, parameter) in producer.params.withIndex()) {
      val value = args[parameter.name] ?: continue
      if (parameter.vararg) {
        val elements = value as? JsonArray ?: return null
        val spells = elements.map { spellArgument(parameter.type, it) ?: return null }
        spells.forEach { imports += it.imports }
        if (spells.isNotEmpty()) spelledArguments += index to "@vararg:${spells.joinToString("\u0000") { it.text }}"
      } else {
        val spelled = spellArgument(parameter.type, value) ?: return null
        imports += spelled.imports
        spelledArguments += index to spelled.text
      }
    }
    val onText = wire["on"]?.let { on ->
      val owner = producer.owner ?: return null
      val spelled = spellCallRecord(owner, on.toString(), byTag)
        ?: return null
      imports += spelled.imports
      spelled.text
    }
    val presentIndices = spelledArguments.map { it.first }
    val contiguous = presentIndices == (0..(presentIndices.maxOrNull() ?: -1)).toList()
    fun renderArguments(named: Boolean): String = buildList {
      for ((index, value) in spelledArguments) {
        val parameter = producer.params[index]
        if (value.startsWith("@vararg:")) {
          val parts = value.removePrefix("@vararg:").split('\u0000').filter { it.isNotEmpty() }
          if (named) add("${parameter.name} = *arrayOf(${parts.joinToString(", ")})") else addAll(parts)
        } else {
          add(if (named) "${parameter.name} = $value" else value)
        }
      }
    }.joinToString(", ")
    fun callText(arguments: String): String {
      val call = when (producer.kind) {
        "ctor", "package_fn" -> producer.name
        "static" -> "${producer.namePath()}.${producer.name}"
        "member" -> "${onText ?: return ""}.${producer.name}"
        "static_prop" -> "${producer.namePath()}.${producer.name}"
        "package_prop" -> producer.name
        else -> return ""
      }
      return if (producer.kind == "static_prop" || producer.kind == "package_prop") call else "$call($arguments)"
    }
    val positional = contiguous &&
      spelledArguments.none { (index, _) ->
        producer.params[index].vararg && spelledArguments.any { (otherIndex, _) -> otherIndex > index }
      }
    val positionalText = callText(renderArguments(named = false))
    val positionalRead = if (positional && positionalText.isNotEmpty()) {
      readCallRecord(
        PsiEnv.factory.createExpression(positionalText),
        type,
        GeneratedComposeValueTable.producersFor(type),
      ) as? Read.Ok
    } else {
      null
    }
    val useNamed = positionalRead?.let { Json.parseToJsonElement(it.json) == wire } != true
    val text = if (useNamed) callText(renderArguments(named = true)) else positionalText
    if (text.isEmpty()) return null
    imports += producerImport(producer)
    return Spelled(text, imports)
  }

  private fun GeneratedComposeValueTable.Producer.namePath(): String =
    owner?.removeSuffix(".Companion")?.let(::simpleTypePath) ?: returns.substringAfterLast('.')

  private fun simpleTypePath(fq: String): String {
    val parts = fq.split('.')
    val found = parts.indexOfFirst { it.firstOrNull()?.isUpperCase() == true }
    val first = if (found < 0) parts.lastIndex else found
    return parts.drop(first).joinToString(".")
  }

  private fun producerImport(producer: GeneratedComposeValueTable.Producer): String {
    val source = when (producer.kind) {
      "ctor" -> producer.returns
      "static", "static_prop", "member" -> producer.owner?.removeSuffix(".Companion") ?: producer.returns
      "package_fn", "package_prop" -> producer.key.substringBefore('(')
      else -> producer.returns
    }
    val calls = "dev.keliver.calls." + source.removePrefix("androidx.")
    // A type the values module writes by hand (`PasswordVisualTransformation`, `TextRange`) has no recorded class beside it.
    val byHand = "dev.keliver." + source.removePrefix("androidx.")
    return if (calls !in GeneratedComposeValueTable.types && byHand in GeneratedComposeValueTable.types) byHand else calls
  }

  private fun spellArgument(typeText: String, value: JsonElement): Spelled? {
    val nullable = typeText.endsWith("?")
    val type = typeText.removeSuffix("?")
    if (value is JsonNull) return if (nullable) Spelled("null", emptySet()) else null
    val generic = type.substringBefore('<')
    val args = type.substringAfter('<', "").removeSuffix(">").takeIf { '<' in type }?.splitTypeArguments().orEmpty()
    if (generic == "kotlin.collections.List" && args.size == 1) {
      val array = value as? JsonArray ?: return null
      val spelled = array.map { spellArgument(args.single(), it) ?: return null }
      return Spelled("listOf(${spelled.joinToString(", ") { it.text }})", spelled.flatMap { it.imports }.toSet())
    }
    if (generic == "kotlin.Pair" && args.size == 2) {
      val array = value as? JsonArray ?: return null
      if (array.size != 2) return null
      val first = spellArgument(args[0], array[0]) ?: return null
      val second = spellArgument(args[1], array[1]) ?: return null
      return Spelled("Pair(${first.text}, ${second.text})", first.imports + second.imports)
    }
    if (generic == FLOAT_RANGE) {
      val ends = (value as? JsonArray)?.takeIf { it.size == 2 }?.map { spellArgument("kotlin.Float", it) ?: return null } ?: return null
      return Spelled("${ends[0].text}..${ends[1].text}", emptySet())
    }
    return when (generic) {
      "kotlin.Boolean", "kotlin.Int", "kotlin.Long", "kotlin.Double" -> Spelled(value.jsonPrimitive.content, emptySet())
      "kotlin.Float" -> {
        val float = when (value.jsonPrimitive.content) {
          "NaN" -> "Float.NaN"
          "inf" -> "Float.POSITIVE_INFINITY"
          "-inf" -> "Float.NEGATIVE_INFINITY"
          else -> "${value.jsonPrimitive.content}f"
        }
        Spelled(float, emptySet())
      }
      "kotlin.String" -> value.jsonPrimitive.content.let { Spelled(kotlinString(it), emptySet()) }
      "kotlin.Char" -> value.jsonPrimitive.content.singleOrNull()?.let { Spelled("'${charText(it)}'", emptySet()) }
      "androidx.compose.ui.unit.Dp" -> {
        val v = DpCodec.fromJson(value).value
        if (v.isNaN()) Spelled("Dp.Unspecified", setOf("$UNIT.Dp")) else Spelled("${num(v)}.dp", setOf("$UNIT.dp"))
      }
      "androidx.compose.ui.unit.TextUnit" -> spellTextUnit(TextUnitCodec.fromJson(value))
      "androidx.compose.ui.graphics.Color" -> spellColor(ColorCodec.fromJson(value))
      "androidx.compose.ui.geometry.Offset" -> spellGeometry("Offset", value, 2)
      "androidx.compose.ui.geometry.Size" -> spellGeometry("Size", value, 2)
      "androidx.compose.ui.geometry.Rect" -> spellGeometry("Rect", value, 4)
      else -> if (GeneratedComposeValueTable.supports(generic)) {
        GeneratedComposeValueTable.spell(generic, Json.encodeToString(JsonElement.serializer(), value))
      } else {
        null
      }
    }
  }

  private fun spellGeometry(name: String, value: JsonElement, expected: Int): Spelled? {
    val array = value as? JsonArray ?: return null
    if (array.size != expected) return null
    val args = array.joinToString(", ") { element ->
      if (element is JsonNull) {
        "Float.NaN"
      } else {
        when (element.jsonPrimitive.content) {
          "inf" -> "Float.POSITIVE_INFINITY"
          "-inf" -> "Float.NEGATIVE_INFINITY"
          else -> "${element.jsonPrimitive.content}f"
        }
      }
    }
    return Spelled("$name($args)", setOf("androidx.compose.ui.geometry.$name"))
  }

  private fun kotlinString(value: String): String = buildString {
    append('"')
    for (c in value) {
      when (c) {
        '\\' -> append("\\\\")
        '"' -> append("\\\"")
        '$' -> append("\\$")
        '\n' -> append("\\n")
        '\r' -> append("\\r")
        '\t' -> append("\\t")
        else -> append(c)
      }
    }
    append('"')
  }

  private fun number(e: KtExpression): Float? {
    val x = unparen(e)
    val t = x.text.trim()
    if (x is KtPrefixExpression && t.startsWith("-")) return x.baseExpression?.let(::number)?.let { -it }
    if (x !is KtConstantExpression) return null
    return Regex("""\d+(\.\d+)?[fF]?""").matchEntire(t)?.let { t.trimEnd('f', 'F').toFloat() }
  }

  /**
   * MS4-29c: a `ClosedFloatingPointRange<Float>` written `a..b` with Float literals (`0f..100f`, `-1f..1f`, `0.5f..1.5f`), as the
   * wire [FloatRangeWire] (`[start, endInclusive]`). `rangeTo(…)`, a variable bound and an Int range (`0..10`, a different type) are
   * not read.
   */
  /**
   * MS4-29d: `GridCells.Fixed(2)`, `GridCells.Adaptive(96.dp)`, `GridCells.FixedSize(120.dp)` (and the staggered grid's
   * `StaggeredGridCells`), the guest mirrors' wire `["f",n]`, `["a",dp]`, `["s",dp]`. A count or size that is not a literal is not read.
   */
  private fun gridCells(x: KtExpression, owner: String): Read {
    val shown = "`${x.text.oneLine()}`"
    val c = call(x)
    if (c == null || c.receiver?.let { path(it) } != listOf(owner)) return Read.No("$shown is not a $owner written `$owner.Fixed(n)`, `$owner.Adaptive(n.dp)` or `$owner.FixedSize(n.dp)`")
    val arg = c.args.singleOrNull()?.takeIf { it.getArgumentName() == null || it.getArgumentName()!!.asName.asString() in setOf("count", "minSize", "size") }?.getArgumentExpression()
      ?: return Read.No("$shown takes one argument")
    val wire: JsonElement = when (c.name) {
      "Fixed" -> {
        val n = intLit(arg)?.takeIf { it > 0 } ?: return Read.No("$shown: the count is not a positive Int literal")
        JsonArray(listOf(JsonPrimitive("f"), JsonPrimitive(n)))
      }
      "Adaptive", "FixedSize" -> {
        val d = dp(arg)?.value?.takeIf { it > 0f } ?: return Read.No("$shown: the size is not a positive `n.dp` literal")
        JsonArray(listOf(JsonPrimitive(if (c.name == "Adaptive") "a" else "s"), JsonPrimitive(d)))
      }
      else -> return Read.No("$shown is not a $owner this table reads (`Fixed`, `Adaptive`, `FixedSize`)")
    }
    return Read.Ok(Json.encodeToString(JsonElement.serializer(), wire))
  }

  private fun spellGridCells(owner: String, j: JsonElement): Spelled {
    val a = j.jsonArray
    val pkg = if (owner == "GridCells") "dev.keliver.compose.foundation.lazy.grid" else "dev.keliver.compose.foundation.lazy.staggeredgrid"
    val v = a[1].jsonPrimitive
    return when (a[0].jsonPrimitive.content) {
      "f" -> Spelled("$owner.Fixed(${v.int})", setOf("$pkg.$owner"))
      "a" -> Spelled("$owner.Adaptive(${num(v.float)}.dp)", setOf("$pkg.$owner", "$UNIT.dp"))
      "s" -> Spelled("$owner.FixedSize(${num(v.float)}.dp)", setOf("$pkg.$owner", "$UNIT.dp"))
      else -> error("no spelling for a $owner of kind ${a[0]}")
    }
  }

  private fun floatRange(x: KtExpression): Read {
    val shown = "`${x.text.oneLine()}`"
    if (x !is KtBinaryExpression || x.operationToken != KtTokens.RANGE) return Read.No("$shown is not a Float range written `a..b`")
    fun bound(side: KtExpression?): Float? = side?.let(::signedFloatLiteral)
    val start = bound(x.left) ?: return Read.No("$shown: the start is not a Float literal (`1f`)")
    val end = bound(x.right) ?: return Read.No("$shown: the end is not a Float literal (`1f`)")
    return Read.Ok(Json.encodeToString(JsonElement.serializer(), FloatRangeWire.Codec.toJson(FloatRangeWire(start, end))))
  }

  /**
   * MS4-29c: `rememberScrollState()`, `rememberLazyListState(initialFirstVisibleItemIndex = 3)`, `rememberTimePickerState(12, 30)`: the
   * `remember<X>State` factory of a state handle of type `<X>State` (`ScrollState`, `LazyListState`, …) is a code reference, read
   * ONLY when every argument is a literal (a number, a string without a template, a Boolean, `null`) or there are none. It rides as
   * `{"code":"<source text>"}` and is spelled back as that text, so the editor keeps the call as the author wrote it. It is not
   * evaluated: the handle exists on the guest only, and the host never sees a value for it. An argument naming a binding, a local or an
   * item variable is not read (it would name something out of scope after a move or a copy), nor is a call with a trailing lambda
   * (`rememberPagerState { 3 }`): both stay RawCode, with the reason.
   */
  private fun rememberedState(x: KtExpression, type: String): Read? {
    if (!isStateType(type)) return null
    val simple = type.removeSuffix("?").substringAfterLast('.')
    val c = parsedCall(x) ?: (x as? KtCallExpression)?.let { k -> (k.calleeExpression as? KtNameReferenceExpression)?.let { ParsedCall(null, it.getReferencedName(), k.valueArguments) } } ?: return null
    // MS4-29d: `rememberModalBottomSheetState(..)` makes a `SheetState`, whose factory is not named after its type.
    val factory = if (simple == "SheetState") "rememberModalBottomSheetState" else "remember$simple"
    if (c.receiver != null || c.name != factory) return null
    val shown = "`${x.text.oneLine()}`"
    for (arg in c.args) {
      val e = arg.getArgumentExpression()
      // MS4-29d: a trailing lambda whose body is one literal (`rememberPagerState { 3 }`: the page count) is as literal as an argument.
      val lambda = (arg as? org.jetbrains.kotlin.psi.KtLambdaArgument)?.getLambdaExpression() ?: e as? org.jetbrains.kotlin.psi.KtLambdaExpression
      if (lambda != null) {
        val body = lambda.bodyExpression?.statements?.singleOrNull()
        if (lambda.valueParameters.isEmpty() && body != null && isLiteral(body)) continue
      }
      if (lambda != null || e == null || !isLiteral(e)) {
        return Read.No("$shown: `${arg.text.oneLine()}` is not a literal; a state factory is kept as written only when its arguments are literals (a binding, local or item variable may be out of scope after a move)")
      }
    }
    return Read.Ok(Json.encodeToString(JsonElement.serializer(), buildJsonObject { put(CODE_KEY, JsonPrimitive(x.text.trim())) }))
  }

  /**
   * Review of #576 (optional item): a `Brush` argument (`Brush.horizontalGradient(listOf(Color.Red, Color.Blue))`, `SolidColor(Color.Red)`) is kept
   * as written, like a state factory: `{"code":"<source text>"}`, spelled back as that text, not evaluated here (the canvas reads the text with its
   * BrushSource and draws the brush; what that reader refuses is reported, and the modifier is drawn without it). The modifier binds, so the enclosing widget stays editable
   * instead of becoming RawCode. Read only when the expression is static (constants, names through a type, calls of types and of `listOf`, `to`
   * pairs): a binding, a local or an item variable may be out of scope after a move or a copy, so it stays RawCode, with the reason.
   */
  private fun keptBrush(x: KtExpression, type: String): Read? {
    if (type != BRUSH) return null
    val root = parsedCall(x)
    val rooted = root != null && (root.receiver?.let { path(it) } == listOf("Brush") || (root.receiver == null && root.name == "SolidColor"))
    if (!rooted) return null
    if (!isStatic(x)) {
      return Read.No("`${x.text.oneLine()}`: a Brush is kept as written only when it names no binding, local or item variable (they may be out of scope after a move)")
    }
    return Read.Ok(Json.encodeToString(JsonElement.serializer(), buildJsonObject { put(CODE_KEY, JsonPrimitive(x.text.trim())) }))
  }

  /**
   * Window insets (design §46): a `WindowInsets` argument (`WindowInsets.statusBars`, `WindowInsets.ime.union(WindowInsets.navigationBars)`,
   * `WindowInsets(top = 8.dp)`, `….only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal)`) is kept as written, as a brush is: the modifier or
   * widget binds and stays editable, and the canvas draws without it. Only a static one (a name through a type, constants, calls of types and of
   * `union`, `add`, `only`, `exclude`); a local or a binding stays RawCode with the reason.
   */
  private fun keptInsets(x: KtExpression, type: String): Read? {
    if (type != WINDOW_INSETS) return null
    if (!x.text.trimStart().startsWith("WindowInsets")) return null
    if (!isStatic(x)) {
      return Read.No("`${x.text.oneLine()}`: window insets are kept as written only when they name no binding, local or item variable (they may be out of scope after a move)")
    }
    return Read.Ok(Json.encodeToString(JsonElement.serializer(), buildJsonObject { put(CODE_KEY, JsonPrimitive(x.text.trim())) }))
  }

  /** An expression made of constants, names through a type, `listOf`/type calls and `to` pairs: nothing that names a local or a binding. */
  private fun isStatic(e: KtExpression): Boolean = when (val x = unparen(e)) {
    is KtConstantExpression -> true
    is KtPrefixExpression -> x.operationToken == KtTokens.MINUS && x.baseExpression?.let(::isStatic) == true
    is org.jetbrains.kotlin.psi.KtStringTemplateExpression -> x.entries.all { it is org.jetbrains.kotlin.psi.KtLiteralStringTemplateEntry }
    is KtNameReferenceExpression -> x.getReferencedName().firstOrNull()?.isUpperCase() == true
    is KtDotQualifiedExpression -> isStatic(x.receiverExpression) && when (val s = x.selectorExpression) {
      is KtNameReferenceExpression -> true
      is KtCallExpression -> isStaticCall(s)
      else -> false
    }
    is KtCallExpression -> isStaticCall(x)
    // `to` makes a stop's pair; `+` joins `WindowInsetsSides` (a number literal's own `+` is a constant, handled above).
    is org.jetbrains.kotlin.psi.KtBinaryExpression ->
      (x.operationReference.getReferencedName() == "to" || x.operationReference.operationSignTokenType == KtTokens.PLUS) &&
        x.left?.let(::isStatic) == true && x.right?.let(::isStatic) == true
    else -> false
  }

  private fun isStaticCall(c: KtCallExpression): Boolean {
    val name = (c.calleeExpression as? KtNameReferenceExpression)?.getReferencedName() ?: return false
    val known = name.first().isUpperCase() || name in setOf("listOf", "copy", "floatArrayOf", "union", "add", "only", "exclude") || name.endsWith("Gradient")
    return known && c.lambdaArguments.isEmpty() && c.typeArgumentList == null &&
      c.valueArguments.all { a -> a.getArgumentExpression()?.let(::isStatic) == true }
  }

  /** A guest type `<X>State` (the types a `remember<X>State` factory makes). */
  private fun isStateType(type: String): Boolean =
    type.removeSuffix("?").substringAfterLast('.').let { it.endsWith("State") && it.length > "State".length }

  /** A number, a string without a template, a Boolean, `null` (with a leading minus on a number) or a constant named through its type. */
  private fun isLiteral(e: KtExpression): Boolean {
    val x = unparen(e)
    return when {
      x is KtPrefixExpression -> x.operationToken == KtTokens.MINUS && x.baseExpression?.let { it is KtConstantExpression } == true
      x is KtConstantExpression -> true
      // A constant named through its type (`DrawerValue.Closed`, `SheetValue.Hidden`): no binding, local or item variable.
      x is KtDotQualifiedExpression -> path(x)?.let { p -> p.size >= 2 && p.first().first().isUpperCase() } == true
      x is org.jetbrains.kotlin.psi.KtStringTemplateExpression -> x.entries.all { it is org.jetbrains.kotlin.psi.KtLiteralStringTemplateEntry || it is org.jetbrains.kotlin.psi.KtEscapeStringTemplateEntry }
      else -> false
    }
  }

  private const val CODE_KEY = "code"

  private fun signedFloatLiteral(e: KtExpression): Float? {
    val x = unparen(e)
    if (x is KtPrefixExpression && x.operationToken == KtTokens.MINUS) return x.baseExpression?.let(::floatLiteral)?.let { -it }
    return floatLiteral(x)
  }

  /** A Float literal's Kotlin text: `0` → `0f`, `0.5` → `0.5f`. */
  private fun floatText(f: Float): String = num(f) + "f"

  private fun floatArgument(e: KtExpression): Float? {
    floatLiteral(e)?.let { return it }
    return when (path(e)) {
      listOf("Float", "NaN") -> Float.NaN
      listOf("Float", "POSITIVE_INFINITY") -> Float.POSITIVE_INFINITY
      listOf("Float", "NEGATIVE_INFINITY") -> Float.NEGATIVE_INFINITY
      else -> null
    }
  }

  private fun doubleLiteral(e: KtExpression): Double? {
    val text = unparen(e).text.trim()
    if (!Regex("""-?(?:(?:\d+\.\d*|\.\d+)(?:[eE][+-]?\d+)?|\d+[eE][+-]?\d+)[dD]?""").matches(text)) return null
    return text.removeSuffix("d").removeSuffix("D").toDoubleOrNull()
  }

  private fun intLit(e: KtExpression): Int? = unparen(e).text.trim().takeIf { Regex("""-?\d+""").matches(it) }?.toIntOrNull()

  /** `16.dp`, `16.5.dp`, `Dp(16f)`. */
  private fun dp(e: KtExpression): Dp? {
    path(e)?.let { p -> if (p == listOf("Dp", "Unspecified")) return Dp(Float.NaN) }
    val x = unparen(e)
    if (x is KtDotQualifiedExpression && (x.selectorExpression as? KtNameReferenceExpression)?.getReferencedName() == "dp") {
      return number(x.receiverExpression)?.let(::Dp)
    }
    val c = call(x) ?: return null
    if (c.receiver == null && c.name == "Dp" && c.args.size == 1) return c.arg(0, "value")?.let(::number)?.let(::Dp)
    return null
  }

  /** `12.sp`, `1.2.em`, `TextUnit.Unspecified`. */
  private fun textUnit(e: KtExpression): TextUnit? {
    if (path(e) == listOf("TextUnit", "Unspecified")) return TextUnit.Unspecified
    val x = unparen(e) as? KtDotQualifiedExpression ?: return null
    val n = number(x.receiverExpression) ?: return null
    return when ((x.selectorExpression as? KtNameReferenceExpression)?.getReferencedName()) {
      "sp" -> n.sp
      "em" -> n.em
      else -> null
    }
  }

  private fun color(e: KtExpression): Color? {
    path(e)?.let { p ->
      if (p.size == 2 && p[0] == "Color") return COLORS[p[1]]
      if (p == listOf("LocalContentColor", "current")) return Color.reference("LocalContentColor")
      if (p.size == 3 && p[0] == "MaterialTheme" && p[1] == "colorScheme") {
        return "colorScheme.${p[2]}".takeIf { it in ColorRefs.names }?.let { Color.reference(it) }
      }
      return null
    }
    val c = call(e) ?: return null
    if (c.receiver == null && c.name == "Color" && c.args.size == 1 && c.args[0].getArgumentName() == null) {
      val t = c.args[0].getArgumentExpression()!!.text.trim()
      // MS4-29c: an Int colour (`Color(-1)`, `Color(-16777216)`) is the ARGB bits of the Int, as `Color(color: Int)` reads it.
      Regex("""-?\d+""").matchEntire(t)?.let { decimal -> return decimal.value.toIntOrNull()?.let { Color((it.toLong() and 0xFFFFFFFFL)) } }
      val hex = Regex("""0[xX]([0-9a-fA-F]{1,8})L?""").matchEntire(t)?.groupValues?.get(1) ?: return null
      return Color(hex.toLong(16))
    }
    if (c.receiver != null && c.name == "copy" && c.names == setOf("alpha")) {
      val base = color(c.receiver) ?: return null
      return base.copy(alpha = c.named("alpha")?.let(::number) ?: return null)
    }
    return null
  }

  private fun shape(e: KtExpression): Shape? {
    path(e)?.let { p ->
      return when {
        p == listOf("CircleShape") -> CircleShape
        p == listOf("RectangleShape") -> RectangleShape
        p.size == 3 && p[0] == "MaterialTheme" && p[1] == "shapes" && p[2] in THEME_SHAPES -> ShapeReference.of("shapes.${p[2]}")
        else -> null
      }
    }
    val c = call(e) ?: return null
    if (c.receiver != null) {
      // MS4-17i: `SegmentedButtonDefaults.itemShape(index = 0, count = 3)`, which the guest computes (design §31).
      return if (c.name == "itemShape" && path(c.receiver)?.lastOrNull() == "SegmentedButtonDefaults") itemShape(c) else null
    }
    val rounded = when (c.name) {
      "RoundedCornerShape" -> true
      "CutCornerShape" -> false
      else -> return null
    }
    // MS4-17i: four named `CornerSize(…)` corners (what `itemShape`'s start and end shapes spell as).
    if (c.args.isNotEmpty() &&
      c.args.all { it.getArgumentName() != null } &&
      c.names.all { it in CORNERS } &&
      c.args.any { cornerSize(it.getArgumentExpression()!!) != null }
    ) {
      val v = CORNERS.map { n -> c.named(n)?.let { cornerSize(it) ?: return null } ?: ZeroCornerSize }
      return if (rounded) RoundedCornerShape(v[0], v[1], v[2], v[3]) else CutCornerShape(v[0], v[1], v[2], v[3])
    }
    if (c.args.size == 1 && c.args[0].getArgumentName() == null) {
      val a = c.args[0].getArgumentExpression()!!
      dp(a)?.let { return if (rounded) RoundedCornerShape(it) else CutCornerShape(it) }
      intLit(a)?.let { return if (rounded) RoundedCornerShape(it) else CutCornerShape(it) }
      return null
    }
    if (c.names == setOf("size")) return dp(c.named("size")!!)?.let { if (rounded) RoundedCornerShape(it) else CutCornerShape(it) }
    if (c.names == setOf("percent")) return intLit(c.named("percent")!!)?.let { if (rounded) RoundedCornerShape(it) else CutCornerShape(it) }
    if (rounded && c.args.isNotEmpty() && c.args.all { it.getArgumentName() != null } && c.names.all { it in CORNERS }) {
      val v = CORNERS.map { n -> c.named(n)?.let { dp(it) ?: return null } ?: Dp(0f) }
      return RoundedCornerShape(topStart = v[0], topEnd = v[1], bottomEnd = v[2], bottomStart = v[3])
    }
    return null
  }

  /** `CornerSize(50)` (a percent) or `CornerSize(8.dp)`. */
  private fun cornerSize(e: KtExpression): CornerSize? {
    val c = call(e)?.takeIf { it.receiver == null && it.name == "CornerSize" && it.args.size == 1 } ?: return null
    val a = c.arg(0, "size") ?: c.arg(0, "percent") ?: return null
    return dp(a)?.let { CornerSize(it) } ?: intLit(a)?.let { CornerSize(it) }
  }

  /**
   * `SegmentedButtonDefaults.itemShape(index, count[, baseShape])` for Int literals: the guest's own arithmetic
   * (`GuestComputedDefaults`): `baseShape` for one button, its start for the first, its end for the last, a rectangle
   * between; the default `baseShape` is `CircleShape` (the full-corner token Compose draws as a circle).
   */
  private fun itemShape(c: Call): Shape? {
    if (!c.names.all { it in setOf("index", "count", "baseShape") }) return null
    val index = c.arg(0, "index")?.let(::intLit) ?: return null
    val count = c.arg(1, "count")?.let(::intLit) ?: return null
    val base = c.arg(2, "baseShape")?.let { shape(it) ?: return null } ?: CircleShape
    // A theme shape is a ShapeReference (a CornerBasedShape with no corners until the host answers): refuse it.
    if (base !is CornerBasedShape || base is ShapeReference) return null
    if (count == 1) return base
    fun corners(ts: CornerSize, te: CornerSize, be: CornerSize, bs: CornerSize): Shape =
      if (base is CutCornerShape) CutCornerShape(ts, te, be, bs) else RoundedCornerShape(ts, te, be, bs)
    return when (index) {
      0 -> corners(base.topStart, ZeroCornerSize, ZeroCornerSize, base.bottomStart)
      count - 1 -> corners(ZeroCornerSize, base.topEnd, base.bottomEnd, ZeroCornerSize)
      else -> RectangleShape
    }
  }

  private fun textStyle(e: KtExpression): TextStyle? {
    path(e)?.let { p ->
      if (p == listOf("LocalTextStyle", "current")) return TextStyle.reference("LocalTextStyle")
      if (p.size == 3 && p[0] == "MaterialTheme" && p[1] == "typography" && p[2] in TYPE_SCALE) return TextStyle.reference("typography.${p[2]}")
      return null
    }
    val c = call(e) ?: return null
    val base = when {
      c.receiver == null && c.name == "TextStyle" -> TextStyle()
      c.receiver != null && c.name == "copy" -> textStyle(c.receiver) ?: return null
      else -> return null
    }
    if (c.args.any { it.getArgumentName() == null }) return null
    var s = base
    // MS4-49b's remaining fields (design §38): each is read to its wire value and decoded with the codec, so the style is what
    // the guest's own decode of the same wire gives.
    val rest = LinkedHashMap<String, JsonElement>()
    for (a in c.args) {
      val v = a.getArgumentExpression() ?: return null
      val key = a.getArgumentName()!!.asName.asString()
      if (key in TEXT_STYLE_REST_KEYS) {
        if (key in rest) return null
        rest[key] = textStyleField(key, v) ?: return null
        continue
      }
      s = when (key) {
        "color" -> s.copy(color = color(v) ?: return null)
        "fontSize" -> s.copy(fontSize = textUnit(v) ?: return null)
        "fontWeight" -> s.copy(fontWeight = fontWeight(v) ?: return null)
        "fontStyle" -> s.copy(fontStyle = named(v, "FontStyle", FONT_STYLES) ?: return null)
        "fontFamily" -> s.copy(fontFamily = named(v, "FontFamily", FONT_FAMILIES) ?: return null)
        "letterSpacing" -> s.copy(letterSpacing = textUnit(v) ?: return null)
        "textDecoration" -> s.copy(textDecoration = named(v, "TextDecoration", TEXT_DECORATIONS) ?: return null)
        "textAlign" -> s.copy(textAlign = named(v, "TextAlign", TEXT_ALIGNS) ?: return null)
        "lineHeight" -> s.copy(lineHeight = textUnit(v) ?: return null)
        else -> return null
      }
    }
    // `alpha` means something only with a `brush` (Compose's `TextStyle(brush, alpha, …)` overload).
    if ("alpha" in rest && "brush" !in rest) return null
    if (rest.isNotEmpty()) {
      val extra = TextStyleCodec.fromJson(JsonObject(mapOf("set" to JsonObject(rest))))
      s = s.merge(extra)
    }
    return s
  }

  /** The keys of a `TextStyle(…)` call that [textStyleField] reads (the ones past the first nine). */
  private val TEXT_STYLE_REST_KEYS: Set<String> = TextStyleCodec.KEYS - setOf(
    "color", "fontSize", "fontWeight", "fontStyle", "fontFamily", "letterSpacing", "textDecoration", "textAlign", "lineHeight",
  )

  private fun finiteFloat(e: KtExpression): Float? = floatArgument(e)?.takeIf { it.isFinite() }

  private fun wireInt(v: Int?): JsonElement? = v?.let { JsonPrimitive(it) }

  private fun wireFloat(v: Float?): JsonElement? = v?.let { JsonPrimitive(it) }

  /** A `TextStyle` field past the first nine, read to the wire value the style's codec carries under [key]. */
  private fun textStyleField(key: String, v: KtExpression): JsonElement? = when (key) {
    "fontFeatureSettings" -> stringLiteral(v)
    "background" -> color(v)?.let(ColorCodec::toJson)
    "fontSynthesis" -> wireInt(named(v, "FontSynthesis", FONT_SYNTHESES))
    "textDirection" -> wireInt(named(v, "TextDirection", TEXT_DIRECTIONS))
    "hyphens" -> wireInt(named(v, "Hyphens", HYPHENS))
    "textMotion" -> wireInt(named(v, "TextMotion", TEXT_MOTIONS))
    "lineBreak" -> wireInt(named(v, "LineBreak", LINE_BREAKS))
    "baselineShift" -> wireFloat(
      named(v, "BaselineShift", BASELINE_SHIFTS)
        ?: call(v)?.takeIf { it.receiver == null && it.name == "BaselineShift" && it.args.size == 1 }?.arg(0, "multiplier")?.let(::finiteFloat),
    )
    "textGeometricTransform" -> call(v)?.takeIf { it.receiver == null && it.name == "TextGeometricTransform" && it.args.size <= 2 }?.let { c ->
      val scaleX = c.arg(0, "scaleX")?.let(::finiteFloat) ?: if (c.arg(0, "scaleX") == null) 1f else return null
      val skewX = c.arg(1, "skewX")?.let(::finiteFloat) ?: if (c.arg(1, "skewX") == null) 0f else return null
      buildJsonObject {
        put("scaleX", JsonPrimitive(scaleX))
        put("skewX", JsonPrimitive(skewX))
      }
    }
    "localeList" -> call(v)?.takeIf { it.receiver == null && it.name == "LocaleList" && it.args.size == 1 }
      ?.arg(0, "languageTags")?.let(::stringLiteral)?.jsonPrimitive?.content
      ?.let { tags -> JsonArray(tags.split(",").map { it.trim() }.filter { it.isNotEmpty() }.map { JsonPrimitive(it) }) }
    "shadow" -> shadowWire(v)
    "brush" -> call(v)?.takeIf { it.receiver == null && it.name == "SolidColor" && it.args.size == 1 }
      ?.arg(0, "value")?.let(::color)?.let { JsonArray(listOf(JsonPrimitive("s"), ColorCodec.toJson(it))) }
    "alpha" -> wireFloat(finiteFloat(v))
    "drawStyle" -> drawStyleWire(v)
    "textIndent" -> textIndentWire(v)
    "platformStyle" -> platformStyleWire(v)
    "lineHeightStyle" -> lineHeightStyleWire(v)
    else -> null
  }

  private fun shadowWire(v: KtExpression): JsonElement? {
    val c = call(v)?.takeIf { it.receiver == null && it.name == "Shadow" && it.args.size <= 3 } ?: return null
    val color = c.arg(0, "color")?.let(::color) ?: if (c.arg(0, "color") == null) Color(0xFF000000) else return null
    var x = 0f
    var y = 0f
    c.arg(1, "offset")?.let { o ->
      if (path(o) == listOf("Offset", "Zero")) return@let
      val oc = call(o)?.takeIf { it.receiver == null && it.name == "Offset" && it.args.size == 2 } ?: return null
      x = oc.arg(0, "x")?.let(::finiteFloat) ?: return null
      y = oc.arg(1, "y")?.let(::finiteFloat) ?: return null
    }
    val blur = c.arg(2, "blurRadius")?.let(::finiteFloat) ?: if (c.arg(2, "blurRadius") == null) 0f else return null
    return buildJsonObject {
      put("color", ColorCodec.toJson(color))
      put("x", JsonPrimitive(x))
      put("y", JsonPrimitive(y))
      put("blur", JsonPrimitive(blur))
    }
  }

  private fun drawStyleWire(v: KtExpression): JsonElement? {
    if (path(v) == listOf("Fill")) return JsonArray(listOf(JsonPrimitive("f")))
    val c = call(v)?.takeIf { it.receiver == null && it.name == "Stroke" && it.args.size <= 4 } ?: return null
    val width = c.arg(0, "width")?.let(::finiteFloat) ?: if (c.arg(0, "width") == null) 0f else return null
    val miter = c.arg(1, "miter")?.let(::finiteFloat) ?: if (c.arg(1, "miter") == null) 4f else return null
    val cap = c.arg(2, "cap")?.let { named(it, "StrokeCap", STROKE_CAPS) ?: return null } ?: 0
    val join = c.arg(3, "join")?.let { named(it, "StrokeJoin", STROKE_JOINS) ?: return null } ?: 0
    return JsonArray(listOf(JsonPrimitive("s"), JsonPrimitive(width), JsonPrimitive(miter), JsonPrimitive(cap), JsonPrimitive(join)))
  }

  private fun textIndentWire(v: KtExpression): JsonElement? {
    val zero = buildJsonObject {
      put("firstLine", TextUnitCodec.toJson(0.sp))
      put("restLine", TextUnitCodec.toJson(0.sp))
    }
    if (path(v) == listOf("TextIndent", "None")) return zero
    val c = call(v)?.takeIf { it.receiver == null && it.name == "TextIndent" && it.args.size <= 2 } ?: return null
    val first = c.arg(0, "firstLine")?.let(::textUnit) ?: if (c.arg(0, "firstLine") == null) 0.sp else return null
    val rest = c.arg(1, "restLine")?.let(::textUnit) ?: if (c.arg(1, "restLine") == null) 0.sp else return null
    return buildJsonObject {
      put("firstLine", TextUnitCodec.toJson(first))
      put("restLine", TextUnitCodec.toJson(rest))
    }
  }

  /** `PlatformTextStyle(spanStyle = PlatformSpanStyle.Default, paragraphStyle = PlatformParagraphStyle.Default)`: a guest can build no other. */
  private fun platformStyleWire(v: KtExpression): JsonElement? {
    val c = call(v)?.takeIf { it.receiver == null && it.name == "PlatformTextStyle" && it.args.size <= 2 } ?: return null
    val span = c.arg(0, "spanStyle")
    val paragraph = c.arg(1, "paragraphStyle")
    if (span != null && path(span) != listOf("PlatformSpanStyle", "Default")) return null
    if (paragraph != null && path(paragraph) != listOf("PlatformParagraphStyle", "Default")) return null
    return buildJsonObject {
      if (span != null) put("spanStyle", buildJsonObject { })
      if (paragraph != null) put("paragraphStyle", buildJsonObject { })
    }
  }

  private fun lineHeightStyleWire(v: KtExpression): JsonElement? {
    fun wire(alignment: Float, trim: Int, mode: Int): JsonElement = buildJsonObject {
      put("alignment", JsonPrimitive(alignment))
      put("trim", JsonPrimitive(trim))
      put("mode", JsonPrimitive(mode))
    }
    if (path(v) == listOf("LineHeightStyle", "Default")) return wire(-1f, 17, 0)
    val c = call(v)?.takeIf { it.receiver == null && it.name == "LineHeightStyle" && it.args.size in 2..3 } ?: return null
    val alignmentExpr = c.arg(0, "alignment") ?: return null
    val alignment = lineHeightAlignment(alignmentExpr) ?: return null
    val trim = c.arg(1, "trim")?.let { lineHeightPart(it, "Trim", LINE_HEIGHT_TRIMS) } ?: return null
    val mode = c.arg(2, "mode")?.let { lineHeightPart(it, "Mode", LINE_HEIGHT_MODES) ?: return null } ?: 0
    return wire(alignment, trim, mode)
  }

  /** `LineHeightStyle.<part>.<name>`: the nested class is named through its outer one. */
  private fun <T> lineHeightPart(e: KtExpression, part: String, values: Map<String, T>): T? {
    val p = path(e) ?: return null
    return if (p.size == 3 && p[0] == "LineHeightStyle" && p[1] == part) values[p[2]] else null
  }

  private fun lineHeightAlignment(e: KtExpression): Float? {
    lineHeightPart(e, "Alignment", LINE_HEIGHT_ALIGNMENTS)?.let { return it }
    val c = call(e)?.takeIf {
      it.name == "Alignment" && it.args.size == 1 && it.receiver?.let(::path) == listOf("LineHeightStyle")
    } ?: return null
    // The constructor's own check: [0..1] or -1.
    return c.arg(0, "topRatio")?.let(::finiteFloat)?.takeIf { it in 0f..1f || it == -1f }
  }

  private fun fontWeight(e: KtExpression): FontWeight? {
    named(e, "FontWeight", FONT_WEIGHTS)?.let { return it }
    val c = call(e) ?: return null
    if (c.receiver == null && c.name == "FontWeight" && c.args.size == 1) return c.arg(0, "weight")?.let(::intLit)?.let(::FontWeight)
    return null
  }

  /** MS4-29f: `PageSize.Fill` and `PageSize.Fixed(200.dp)` (wire `["fill"]`, `["fixed", dp]`). */
  private fun pageSize(e: KtExpression): PageSize? {
    named(e, "PageSize", mapOf("Fill" to PageSize.Fill))?.let { return it }
    val c = call(e)?.takeIf { it.receiver?.let(::path) == listOf("PageSize") && it.name == "Fixed" && it.args.size == 1 } ?: return null
    return c.arg(0, "pageSize")?.let(::dp)?.let { PageSize.Fixed(it) }
  }

  /** MS4-29f: `BorderStroke(1.dp, Color(0xFF…))` (a solid colour; a brush overload is not mirrored in the guest). */
  private fun borderStroke(e: KtExpression): BorderStroke? {
    val c = call(e)?.takeIf { it.receiver == null && it.name == "BorderStroke" && it.args.size == 2 } ?: return null
    val width = c.arg(0, "width")?.let(::dp) ?: return null
    val color = c.arg(1, "color")?.let(::color) ?: return null
    return BorderStroke(width, color)
  }

  /** MS4-29f: the painters a host can rebuild: `rememberVectorPainter(Icons.Filled.Info)` and `ColorPainter(color)` (docs: Painter.kt). */
  private fun painter(e: KtExpression): Painter? {
    val c = call(e)?.takeIf { it.receiver == null && it.args.size == 1 } ?: return null
    val arg = c.arg(0, if (c.name == "ColorPainter") "color" else "image") ?: return null
    return when (c.name) {
      "rememberVectorPainter" -> icon(arg)?.let { VectorPainter.of(it) }
      "ColorPainter" -> color(arg)?.let { ColorPainter(it) }
      else -> null
    }
  }

  /** MS4-29f: `ColorFilter.tint(color)` with the default blend mode (`SrcIn`); another blend mode is not read. */
  private fun colorFilter(e: KtExpression): ColorFilter? {
    val c = call(e)?.takeIf { it.receiver?.let(::path) == listOf("ColorFilter") && it.name == "tint" && it.args.size == 1 } ?: return null
    return c.arg(0, "color")?.let(::color)?.let { ColorFilter.tint(it) }
  }

  /**
   * MS4-29f: `tween(300)`, `tween(durationMillis = 300, delayMillis = 50, easing = LinearEasing)`: a tween whose arguments are Int literals and
   * one of the two named easings (`FastOutSlowInEasing`, the default, and `LinearEasing`). Its wire is the guest's own (`{"tween":[…]}`).
   */
  private fun tweenSpec(e: KtExpression): AnimationSpecWire? {
    val c = call(e)?.takeIf { it.receiver == null && it.name == "tween" && it.args.size <= 3 } ?: return null
    fun int(arg: KtExpression?, default: Int): Int? = if (arg == null) default else (unparen(arg) as? KtConstantExpression)?.text?.toIntOrNull()
    val duration = int(c.arg(0, "durationMillis"), AnimationConstants.DefaultDurationMillis) ?: return null
    val delay = int(c.arg(1, "delayMillis"), 0) ?: return null
    val easing = when (c.arg(2, "easing")?.let(::path)) {
      null, listOf("FastOutSlowInEasing") -> FastOutSlowInEasing
      listOf("LinearEasing") -> LinearEasing
      else -> return null
    }
    if (c.args.any { it.getArgumentName()?.asName?.asString() !in setOf(null, "durationMillis", "delayMillis", "easing") }) return null
    return TweenSpec<Float>(duration, delay, easing).wire
  }

  /** The Kotlin of a tween wire `{"tween":[duration, delay, easing]}`; the fewest arguments that read back the same. */
  private fun spellTween(j: JsonElement): Spelled {
    val a = (j as? JsonObject)?.get("tween")?.jsonArray ?: error("no spelling for the animation spec $j")
    val duration = a[0].jsonPrimitive.int
    val delay = a[1].jsonPrimitive.int
    val linear = a[2] == JsonPrimitive("linear")
    val args = buildList {
      add(duration.toString())
      if (delay != 0) add("delayMillis = $delay")
      if (linear) add("easing = LinearEasing")
    }
    val pkg = "dev.keliver.compose.animation.core"
    return Spelled("tween(${args.joinToString(", ")})", setOf("$pkg.tween") + if (linear) setOf("$pkg.LinearEasing") else emptySet())
  }

  /** MS4-29f: a `Long` parameter's literal (`100`, `100L`), kept as its JSON number. */
  private fun longLiteral(x: KtExpression): Read {
    val value = x.text.trim().removeSuffix("L").toLongOrNull()
      ?: return Read.No("`${x.text.oneLine()}` is not a Long literal (`100` or `100L`)")
    return Read.Ok(value.toString())
  }

  private fun <T> named(e: KtExpression, owner: String, values: Map<String, T>): T? {
    val p = path(e) ?: return null
    return if (p.size == 2 && p[0] == owner) values[p[1]] else null
  }

  private fun <T : Any> arrangement(e: KtExpression, names: Map<String, T>, aligns: Map<String, Any>): Any? {
    named(e, "Arrangement", names)?.let { return it }
    val c = call(e) ?: return null
    if (c.receiver == null || path(c.receiver) != listOf("Arrangement") || c.name != "spacedBy") return null
    val space = c.arg(0, "space")?.let(::dp) ?: return null
    val align = c.arg(1, "alignment")
    if (c.args.size == 1) return Arrangement.spacedBy(space)
    val a = align?.let { named(it, "Alignment", aligns) } ?: return null
    return when (a) {
      is Alignment.Horizontal -> Arrangement.spacedBy(space, a)
      is Alignment.Vertical -> Arrangement.spacedBy(space, a)
      else -> null
    }
  }

  private fun paddingValues(e: KtExpression): PaddingValues? {
    val c = call(e)?.takeIf { it.receiver == null && it.name == "PaddingValues" } ?: return null
    if (c.args.size == 1 && c.args[0].getArgumentName() == null) return dp(c.args[0].getArgumentExpression()!!)?.let { PaddingValues(it) }
    if (c.args.any { it.getArgumentName() == null }) return null
    fun d(n: String) = c.named(n)?.let { dp(it) ?: throw IllegalArgumentException("`$n` is not a Dp") } ?: Dp(0f)
    return when {
      c.names == setOf("all") -> PaddingValues(d("all"))
      c.names.all { it in setOf("horizontal", "vertical") } -> PaddingValues(horizontal = d("horizontal"), vertical = d("vertical"))
      c.names.all { it in setOf("start", "top", "end", "bottom") } -> PaddingValues(start = d("start"), top = d("top"), end = d("end"), bottom = d("bottom"))
      else -> null
    }
  }

  /** `Icons.Filled.Search`, `Icons.AutoMirrored.Filled.ArrowBack`, `Icons.Default.Search` (Filled). */
  private fun icon(e: KtExpression): ImageVector? {
    val p = path(e) ?: return null
    if (p.firstOrNull() != "Icons" || p.size !in 3..4) return null
    val theme = p.drop(1).dropLast(1).map { if (it == "Default") "Filled" else it }
    if (theme.last() !in setOf("Filled", "Outlined", "Rounded", "Sharp", "TwoTone")) return null
    if (theme.size == 2 && theme[0] != "AutoMirrored") return null
    return ImageVector((theme + p.last()).joinToString("."))
  }

  /** Why an icon that is not one of `Icons` is not read: Kotlin code of the app's makes it, and the editor runs none. */
  private fun ownIconReason(x: KtExpression, type: String): String? {
    val icon = when (type) {
      IMAGE_VECTOR -> x
      PAINTER -> call(x)?.takeIf { it.receiver == null && it.name == "rememberVectorPainter" && it.args.size == 1 }?.arg(0, "image")
      else -> null
    } ?: return null
    return "`${icon.text.oneLine().take(60)}` is not one of `Icons`: an icon the app's own code builds (`ImageVector.Builder`) is drawn on the device and in the compiled preview, not on this canvas"
  }

  private fun encode(type: String, value: Any): String {
    @Suppress("UNCHECKED_CAST")
    val codec: JsonCodec<Any> = when (type) {
      DP -> DpCodec
      TEXT_UNIT -> TextUnitCodec
      COLOR -> ColorCodec
      SHAPE -> ShapeCodec
      TEXT_STYLE -> TextStyleCodec
      FONT_WEIGHT -> FontWeightCodec
      FONT_STYLE -> FontStyleCodec
      FONT_FAMILY -> FontFamilyCodec
      TEXT_ALIGN -> TextAlignCodec
      TEXT_OVERFLOW -> TextOverflowCodec
      TEXT_DECORATION -> TextDecorationCodec
      ALIGNMENT -> AlignmentCodec
      ALIGNMENT_H -> HorizontalAlignmentCodec
      ALIGNMENT_V -> VerticalAlignmentCodec
      ARRANGEMENT_H -> HorizontalArrangementCodec
      ARRANGEMENT_V -> VerticalArrangementCodec
      PADDING_VALUES -> PaddingValuesCodec
      CONTENT_SCALE -> ContentScaleCodec
      IMAGE_VECTOR -> ImageVectorCodec
      FILTER_QUALITY -> FilterQualityCodec
      INTRINSIC_SIZE -> IntrinsicSizeCodec
      TOGGLEABLE_STATE -> ToggleableStateCodec
      PAGE_SIZE -> PageSizeCodec
      BORDER_STROKE -> BorderStrokeCodec
      PAINTER -> PainterCodec
      COLOR_FILTER -> ColorFilterCodec
      ENTER_TRANSITION -> EnterTransitionCodec
      EXIT_TRANSITION -> ExitTransitionCodec
      FINITE_ANIMATION_SPEC -> AnimationSpecWireCodec
      else -> error(type)
    } as JsonCodec<Any>
    return Json.encodeToString(JsonElement.serializer(), codec.toJson(value))
  }

  // ── Spelling helpers ────────────────────────────────────────────────────────────────────────

  /** 16f → "16", 16.5f → "16.5". */
  private fun num(f: Float): String = if (f == f.toInt().toFloat()) f.toInt().toString() else f.toString()

  private fun spellTextUnit(u: TextUnit): Spelled = when {
    u.isSp -> Spelled("${num(u.value)}.sp", setOf("$UNIT.sp"))
    u.isEm -> Spelled("${num(u.value)}.em", setOf("$UNIT.em"))
    else -> Spelled("TextUnit.Unspecified", setOf("$UNIT.TextUnit"))
  }

  private fun spellColor(c: Color): Spelled {
    val ref = c.referenceName
    val base = when {
      ref == "LocalContentColor" -> Spelled("LocalContentColor.current", setOf("$M3.LocalContentColor"))
      ref != null -> Spelled("MaterialTheme.$ref", setOf("$M3.MaterialTheme"))
      c == Color.Unspecified -> Spelled("Color.Unspecified", setOf("$GRAPHICS.Color"))
      else -> Spelled("Color(0x${c.argb.toUInt().toString(16).padStart(8, '0').uppercase()})", setOf("$GRAPHICS.Color"))
    }
    return if (ref != null && c.alpha != 1f) Spelled("${base.text}.copy(alpha = ${num(c.alpha)}f)", base.imports) else base
  }

  private fun spellShape(s: Shape): Spelled {
    val json = ShapeCodec.toJson(s)
    if (json is JsonPrimitive) return Spelled("RectangleShape", setOf("$GRAPHICS.RectangleShape"))
    json.jsonObject["ref"]?.let { return Spelled("MaterialTheme.${it.jsonPrimitive.content}", setOf("$M3.MaterialTheme")) }
    val rounded = "rr" in json.jsonObject
    val name = if (rounded) "RoundedCornerShape" else "CutCornerShape"
    val corners = (json.jsonObject["rr"] ?: json.jsonObject["cut"])!!.jsonArray.map { it.jsonPrimitive }
    val imports = setOf("$SHAPE_PKG.$name")
    if (corners.distinct().size == 1) {
      val c = corners[0]
      if (c.isString) {
        val pct = c.content.removeSuffix("%").toInt()
        return if (rounded && pct == 50) Spelled("CircleShape", setOf("$SHAPE_PKG.CircleShape")) else Spelled("$name(percent = $pct)", imports)
      }
      return Spelled("$name(${num(c.float)}.dp)", imports + "$UNIT.dp")
    }
    if (rounded && corners.none { it.isString }) {
      val parts = CORNERS.zip(corners).filter { it.second.float != 0f }.joinToString(", ") { (n, v) -> "$n = ${num(v.float)}.dp" }
      return Spelled("$name($parts)", imports + "$UNIT.dp")
    }
    // MS4-17i: corners that mix a percent and a dp (what `itemShape` gives the first and last button).
    val parts = CORNERS.zip(corners).joinToString(", ") { (n, v) ->
      "$n = " + if (v.isString) "CornerSize(${v.content.removeSuffix("%").toInt()})" else "CornerSize(${num(v.float)}.dp)"
    }
    return Spelled("$name($parts)", imports + "$SHAPE_PKG.CornerSize" + "$UNIT.dp")
  }

  private fun spellTextStyle(s: TextStyle): Spelled {
    val imports = mutableSetOf<String>()
    val base = when (val ref = s.reference) {
      null -> "TextStyle".also { imports += "dev.keliver.compose.ui.text.TextStyle" }
      "LocalTextStyle" -> "LocalTextStyle.current".also { imports += "$M3.LocalTextStyle" }
      else -> "MaterialTheme.$ref".also { imports += "$M3.MaterialTheme" }
    }
    val set = (TextStyleCodec.toJson(s) as JsonObject)["set"] as? JsonObject
    val args = set?.entries?.joinToString(", ") { (k, v) ->
      val type = when (k) {
        "color" -> COLOR
        "fontSize", "letterSpacing", "lineHeight" -> TEXT_UNIT
        "fontWeight" -> FONT_WEIGHT
        "fontStyle" -> FONT_STYLE
        "fontFamily" -> FONT_FAMILY
        "textDecoration" -> TEXT_DECORATION
        "textAlign" -> TEXT_ALIGN
        else -> null
      }
      // Every key the style's codec writes is spelled; one it does not know (a newer wire) is a refusal with its name, never a crash
      // whose message is the bare key.
      val sp = if (type != null) {
        spell(type, Json.encodeToString(JsonElement.serializer(), v))
      } else {
        spellTextStyleField(k, v) ?: throw IllegalArgumentException("a TextStyle field '${k.take(24)}' the editor cannot write")
      }
      imports += sp.imports
      "$k = ${sp.text}"
    }
    val text = when {
      s.reference == null -> "TextStyle(${args.orEmpty()})"
      args == null -> base
      else -> "$base.copy($args)"
    }
    return Spelled(text, imports)
  }

  /** The wire value [v] of a `TextStyle` field past the first nine, as the argument [textStyleField] reads back; null for a key not here. */
  private fun spellTextStyleField(k: String, v: JsonElement): Spelled? {
    fun plain(text: String, vararg imports: String) = Spelled(text, imports.toSet())
    fun named(owner: String, pkg: String, names: Map<String, Int>, wire: JsonElement): Spelled {
      val name = names.entries.firstOrNull { it.value == wire.jsonPrimitive.int }?.key ?: error("no name for $owner ${wire.jsonPrimitive.content}")
      return plain("$owner.$name", "$pkg.$owner")
    }
    fun float(e: JsonElement) = e.jsonPrimitive.float
    return when (k) {
      "background" -> spell(COLOR, v.toString())
      "fontFeatureSettings" -> plain("\"" + v.jsonPrimitive.content.replace("\\", "\\\\").replace("\"", "\\\"").replace("$", "\\$") + "\"")
      "fontSynthesis" -> named("FontSynthesis", FONT, FONT_SYNTHESES, v)
      "textDirection" -> named("TextDirection", STYLE, TEXT_DIRECTIONS, v)
      "hyphens" -> named("Hyphens", STYLE, HYPHENS, v)
      "textMotion" -> named("TextMotion", STYLE, TEXT_MOTIONS, v)
      "lineBreak" -> named("LineBreak", STYLE, LINE_BREAKS, v)
      "baselineShift" -> {
        val f = float(v)
        BASELINE_SHIFTS.entries.firstOrNull { it.value == f }?.let { plain("BaselineShift.${it.key}", "$STYLE.BaselineShift") }
          ?: plain("BaselineShift(${floatText(f)})", "$STYLE.BaselineShift")
      }
      "textGeometricTransform" -> {
        val o = v.jsonObject
        plain("TextGeometricTransform(scaleX = ${floatText(float(o.getValue("scaleX")))}, skewX = ${floatText(float(o.getValue("skewX")))})", "$STYLE.TextGeometricTransform")
      }
      "localeList" -> plain("LocaleList(\"${v.jsonArray.joinToString(", ") { it.jsonPrimitive.content }}\")", "dev.keliver.compose.ui.text.intl.LocaleList")
      "shadow" -> {
        val o = v.jsonObject
        val color = spell(COLOR, o.getValue("color").toString())
        val x = float(o.getValue("x"))
        val y = float(o.getValue("y"))
        val offset = if (x == 0f && y == 0f) "Offset.Zero" else "Offset(${floatText(x)}, ${floatText(y)})"
        Spelled(
          "Shadow(color = ${color.text}, offset = $offset, blurRadius = ${floatText(float(o.getValue("blur")))})",
          color.imports + "$GRAPHICS.Shadow" + "androidx.compose.ui.geometry.Offset",
        )
      }
      "brush" -> {
        val a = v.jsonArray
        if (a[0].jsonPrimitive.content != "s") return null
        val color = spell(COLOR, a[1].toString())
        Spelled("SolidColor(${color.text})", color.imports + "$GRAPHICS.SolidColor")
      }
      "alpha" -> plain(floatText(float(v)))
      "drawStyle" -> {
        val a = v.jsonArray
        when (a[0].jsonPrimitive.content) {
          "f" -> plain("Fill", "$GRAPHICS.drawscope.Fill")
          "s" -> {
            val cap = STROKE_CAPS.entries.first { it.value == a[3].jsonPrimitive.int }.key
            val join = STROKE_JOINS.entries.first { it.value == a[4].jsonPrimitive.int }.key
            plain(
              "Stroke(width = ${floatText(float(a[1]))}, miter = ${floatText(float(a[2]))}, cap = StrokeCap.$cap, join = StrokeJoin.$join)",
              "$GRAPHICS.drawscope.Stroke",
              "$GRAPHICS.StrokeCap",
              "$GRAPHICS.StrokeJoin",
            )
          }
          else -> null
        }
      }
      "textIndent" -> {
        val o = v.jsonObject
        val first = spellTextUnit(TextUnitCodec.fromJson(o.getValue("firstLine")))
        val rest = spellTextUnit(TextUnitCodec.fromJson(o.getValue("restLine")))
        Spelled("TextIndent(firstLine = ${first.text}, restLine = ${rest.text})", first.imports + rest.imports + "$STYLE.TextIndent")
      }
      "platformStyle" -> {
        val o = v.jsonObject
        val parts = listOfNotNull(
          "spanStyle = PlatformSpanStyle.Default".takeIf { "spanStyle" in o },
          "paragraphStyle = PlatformParagraphStyle.Default".takeIf { "paragraphStyle" in o },
        )
        val text = "dev.keliver.compose.ui.text"
        Spelled(
          "PlatformTextStyle(${parts.joinToString(", ")})",
          setOf("$text.PlatformTextStyle") + (if ("spanStyle" in o) setOf("$text.PlatformSpanStyle") else emptySet()) +
            (if ("paragraphStyle" in o) setOf("$text.PlatformParagraphStyle") else emptySet()),
        )
      }
      "lineHeightStyle" -> {
        val o = v.jsonObject
        val alignment = float(o.getValue("alignment"))
        val trim = o.getValue("trim").jsonPrimitive.int
        val mode = o.getValue("mode").jsonPrimitive.int
        val imports = setOf("$STYLE.LineHeightStyle")
        if (alignment == -1f && trim == 17 && mode == 0) {
          plain("LineHeightStyle.Default", *imports.toTypedArray())
        } else {
          val a = LINE_HEIGHT_ALIGNMENTS.entries.firstOrNull { it.value == alignment }?.let { "LineHeightStyle.Alignment.${it.key}" }
            ?: "LineHeightStyle.Alignment(${floatText(alignment)})"
          val t = LINE_HEIGHT_TRIMS.entries.first { it.value == trim }.key
          val m = LINE_HEIGHT_MODES.entries.first { it.value == mode }.key
          plain("LineHeightStyle(alignment = $a, trim = LineHeightStyle.Trim.$t, mode = LineHeightStyle.Mode.$m)", *imports.toTypedArray())
        }
      }
      else -> null
    }
  }

  private fun spellFontWeight(w: FontWeight): Spelled {
    val name = FONT_WEIGHT_NAMES.firstOrNull { FONT_WEIGHTS[it] == w }
    return Spelled(if (name != null) "FontWeight.$name" else "FontWeight(${w.weight})", setOf("$FONT.FontWeight"))
  }

  private fun spellPageSize(v: PageSize): Spelled = when (v) {
    PageSize.Fill -> Spelled("PageSize.Fill", setOf("dev.keliver.compose.foundation.pager.PageSize"))
    is PageSize.Fixed -> Spelled("PageSize.Fixed(${num(v.pageSize.value)}.dp)", setOf("dev.keliver.compose.foundation.pager.PageSize", "$UNIT.dp"))
  }

  private fun <T> spellNamed(owner: String, pkg: String, values: Map<String, T>, v: T): Spelled {
    val name = values.entries.firstOrNull { it.value == v }?.key ?: error("no name for $owner $v")
    return Spelled("$owner.$name", setOf("$pkg.$owner"))
  }

  private fun spellArrangement(j: JsonElement, names: Map<String, Any>, aligns: Map<String, Any>): Spelled {
    val imports = setOf("dev.keliver.compose.foundation.layout.Arrangement")
    if (j is JsonPrimitive) {
      val v = HorizontalArrangementCodec.fromJson(j)
      val name = names.entries.firstOrNull { (it.value as? Arrangement.Horizontal)?.code == v.code || (it.value as? Arrangement.Vertical)?.code == v.code }?.key
        ?: error("no name for the arrangement $j")
      return Spelled("Arrangement.$name", imports)
    }
    val o = j.jsonObject
    val space = "${num(o["sp"]!!.jsonPrimitive.float)}.dp"
    val bias = o["a"]?.jsonPrimitive?.float ?: return Spelled("Arrangement.spacedBy($space)", imports + "$UNIT.dp")
    val align = aligns.entries.firstOrNull { (it.value as? Alignment.Horizontal)?.bias == bias || (it.value as? Alignment.Vertical)?.bias == bias }?.key
      ?: error("no alignment for bias $bias")
    return Spelled("Arrangement.spacedBy($space, Alignment.$align)", imports + "$UNIT.dp" + "dev.keliver.compose.ui.Alignment")
  }

  private fun spellPadding(j: JsonElement): Spelled {
    val imports = setOf("dev.keliver.compose.foundation.layout.PaddingValues", "$UNIT.dp")
    val sides = (PaddingValuesCodec.toJson(PaddingValuesCodec.fromJson(j)) as JsonArray).map { num(it.jsonPrimitive.float) }
    return when {
      sides.distinct().size == 1 -> Spelled("PaddingValues(${sides[0]}.dp)", imports)
      sides[0] == sides[2] && sides[1] == sides[3] -> Spelled("PaddingValues(horizontal = ${sides[0]}.dp, vertical = ${sides[1]}.dp)", imports)
      else -> Spelled("PaddingValues(start = ${sides[0]}.dp, top = ${sides[1]}.dp, end = ${sides[2]}.dp, bottom = ${sides[3]}.dp)", imports)
    }
  }

  private fun spellIcon(j: JsonElement): Spelled {
    require(j !is JsonObject) { "no spelling for an icon the app's own code builds" }
    val name = ImageVectorCodec.fromJson(j).name
    val theme = name.substringBeforeLast('.')
    val icon = name.substringAfterLast('.')
    val pkg = "dev.keliver.compose.material.icons." + theme.split('.').joinToString(".") { it.lowercase() }
    return Spelled("Icons.$name", setOf("dev.keliver.compose.material.icons.Icons", "$pkg.$icon"))
  }

  // ── Tables ──────────────────────────────────────────────────────────────────────────────────

  const val DP = "dev.keliver.compose.ui.unit.Dp"
  const val TEXT_UNIT = "dev.keliver.compose.ui.unit.TextUnit"
  const val COLOR = "dev.keliver.compose.ui.graphics.Color"
  const val SHAPE = "dev.keliver.compose.ui.graphics.Shape"
  const val TEXT_STYLE = "dev.keliver.compose.ui.text.TextStyle"
  const val FONT_WEIGHT = "dev.keliver.compose.ui.text.font.FontWeight"
  const val FONT_STYLE = "dev.keliver.compose.ui.text.font.FontStyle"
  const val FONT_FAMILY = "dev.keliver.compose.ui.text.font.FontFamily"
  const val TEXT_ALIGN = "dev.keliver.compose.ui.text.style.TextAlign"
  const val TEXT_OVERFLOW = "dev.keliver.compose.ui.text.style.TextOverflow"
  const val TEXT_DECORATION = "dev.keliver.compose.ui.text.style.TextDecoration"
  const val ALIGNMENT = "dev.keliver.compose.ui.Alignment"
  const val ALIGNMENT_H = "dev.keliver.compose.ui.Alignment.Horizontal"
  const val ALIGNMENT_V = "dev.keliver.compose.ui.Alignment.Vertical"
  const val ARRANGEMENT_H = "dev.keliver.compose.foundation.layout.Arrangement.Horizontal"
  const val ARRANGEMENT_V = "dev.keliver.compose.foundation.layout.Arrangement.Vertical"
  const val PADDING_VALUES = "dev.keliver.compose.foundation.layout.PaddingValues"
  const val CONTENT_SCALE = "dev.keliver.compose.ui.layout.ContentScale"
  const val IMAGE_VECTOR = "dev.keliver.compose.ui.graphics.vector.ImageVector"
  const val FILTER_QUALITY = "dev.keliver.compose.ui.graphics.FilterQuality"

  /** MS4-29c: Kotlin's own `ClosedFloatingPointRange<Float>` (no guest mirror: design section 30.1); its wire is [FloatRangeWire]. */
  const val FLOAT_RANGE = "kotlin.ranges.ClosedFloatingPointRange"

  /** MS4-29d: the lazy grids' cell rules (hand codecs in keliver-compose-values). */
  const val GRID_CELLS = "dev.keliver.compose.foundation.lazy.grid.GridCells"
  const val STAGGERED_GRID_CELLS = "dev.keliver.compose.foundation.lazy.staggeredgrid.StaggeredGridCells"

  /** MS4-29f: small hand mirrors in keliver-compose-values (an enum's name, a page size, a solid border) and Kotlin's `Long`. */
  const val INTRINSIC_SIZE = "dev.keliver.compose.foundation.layout.IntrinsicSize"
  const val TOGGLEABLE_STATE = "dev.keliver.compose.ui.state.ToggleableState"
  const val PAGE_SIZE = "dev.keliver.compose.foundation.pager.PageSize"
  const val BORDER_STROKE = "dev.keliver.compose.foundation.BorderStroke"
  const val LONG = "kotlin.Long"
  const val PAINTER = "dev.keliver.compose.ui.graphics.painter.Painter"
  const val COLOR_FILTER = "dev.keliver.compose.ui.graphics.ColorFilter"
  const val BRUSH = "dev.keliver.compose.ui.graphics.Brush"
  const val WINDOW_INSETS = "dev.keliver.compose.foundation.layout.WindowInsets"
  const val ENTER_TRANSITION = "dev.keliver.compose.animation.EnterTransition"
  const val EXIT_TRANSITION = "dev.keliver.compose.animation.ExitTransition"
  const val FINITE_ANIMATION_SPEC = "dev.keliver.compose.animation.core.FiniteAnimationSpec"

  private val HAND_VALUE_TYPES = setOf(
    DP, TEXT_UNIT, COLOR, SHAPE, TEXT_STYLE, FONT_WEIGHT, FONT_STYLE, FONT_FAMILY, TEXT_ALIGN, TEXT_OVERFLOW,
    TEXT_DECORATION, ALIGNMENT, ALIGNMENT_H, ALIGNMENT_V, ARRANGEMENT_H, ARRANGEMENT_V, PADDING_VALUES,
    CONTENT_SCALE, IMAGE_VECTOR, FILTER_QUALITY, INTRINSIC_SIZE, TOGGLEABLE_STATE, PAGE_SIZE, BORDER_STROKE, PAINTER, COLOR_FILTER,
    ENTER_TRANSITION, EXIT_TRANSITION, FINITE_ANIMATION_SPEC,
  )

  private val INTRINSIC_SIZES = linkedMapOf("Min" to IntrinsicSize.Min, "Max" to IntrinsicSize.Max)
  private val TOGGLEABLE_STATES = linkedMapOf(
    "On" to ToggleableState.On,
    "Off" to ToggleableState.Off,
    "Indeterminate" to ToggleableState.Indeterminate,
  )

  private const val UNIT = "dev.keliver.compose.ui.unit"
  private const val GRAPHICS = "dev.keliver.compose.ui.graphics"
  private const val FONT = "dev.keliver.compose.ui.text.font"
  private const val STYLE = "dev.keliver.compose.ui.text.style"
  private const val M3 = "dev.keliver.compose.material3"
  private const val SHAPE_PKG = "dev.keliver.compose.foundation.shape"

  private val CORNERS = listOf("topStart", "topEnd", "bottomEnd", "bottomStart")
  private val THEME_SHAPES = setOf("extraSmall", "small", "medium", "large", "extraLarge")
  private val TYPE_SCALE = setOf(
    "displayLarge", "displayMedium", "displaySmall", "headlineLarge", "headlineMedium", "headlineSmall",
    "titleLarge", "titleMedium", "titleSmall", "bodyLarge", "bodyMedium", "bodySmall", "labelLarge", "labelMedium", "labelSmall",
  )

  private val COLORS: Map<String, Color> = linkedMapOf(
    "Black" to Color.Black, "DarkGray" to Color.DarkGray, "Gray" to Color.Gray, "LightGray" to Color.LightGray,
    "White" to Color.White, "Red" to Color.Red, "Green" to Color.Green, "Blue" to Color.Blue, "Yellow" to Color.Yellow,
    "Cyan" to Color.Cyan, "Magenta" to Color.Magenta, "Transparent" to Color.Transparent, "Unspecified" to Color.Unspecified,
  )

  /** Compose's preferred names first: a spelled weight is `FontWeight.Bold`, not `FontWeight.W700`. */
  private val FONT_WEIGHT_NAMES = listOf(
    "Thin", "ExtraLight", "Light", "Normal", "Medium", "SemiBold", "Bold", "ExtraBold", "Black",
    "W100", "W200", "W300", "W400", "W500", "W600", "W700", "W800", "W900",
  )
  private val FONT_WEIGHTS: Map<String, FontWeight> = linkedMapOf(
    "Thin" to FontWeight.Thin, "ExtraLight" to FontWeight.ExtraLight, "Light" to FontWeight.Light, "Normal" to FontWeight.Normal,
    "Medium" to FontWeight.Medium, "SemiBold" to FontWeight.SemiBold, "Bold" to FontWeight.Bold, "ExtraBold" to FontWeight.ExtraBold,
    "Black" to FontWeight.Black, "W100" to FontWeight.W100, "W200" to FontWeight.W200, "W300" to FontWeight.W300,
    "W400" to FontWeight.W400, "W500" to FontWeight.W500, "W600" to FontWeight.W600, "W700" to FontWeight.W700,
    "W800" to FontWeight.W800, "W900" to FontWeight.W900,
  )

  // MS4-49b (design §38): the wire numbers of the style fields past the first nine, by Compose's names (the guest's own tables).
  private val FONT_SYNTHESES = linkedMapOf("None" to 0, "All" to 1, "Weight" to 2, "Style" to 3)
  private val TEXT_DIRECTIONS = linkedMapOf("Ltr" to 1, "Rtl" to 2, "Content" to 3, "ContentOrLtr" to 4, "ContentOrRtl" to 5)
  private val HYPHENS = linkedMapOf("None" to 1, "Auto" to 2)
  private val TEXT_MOTIONS = linkedMapOf("Static" to 1, "Animated" to 2)
  private val LINE_BREAKS = linkedMapOf("Simple" to 1, "Heading" to 2, "Paragraph" to 3)
  private val BASELINE_SHIFTS = linkedMapOf("Superscript" to 0.5f, "Subscript" to -0.5f, "None" to 0f)
  private val STROKE_CAPS = linkedMapOf("Butt" to 0, "Round" to 1, "Square" to 2)
  private val STROKE_JOINS = linkedMapOf("Miter" to 0, "Round" to 1, "Bevel" to 2)
  private val LINE_HEIGHT_ALIGNMENTS = linkedMapOf("Top" to 0f, "Center" to 0.5f, "Proportional" to -1f, "Bottom" to 1f)
  private val LINE_HEIGHT_TRIMS = linkedMapOf("FirstLineTop" to 1, "LastLineBottom" to 16, "Both" to 17, "None" to 0)
  private val LINE_HEIGHT_MODES = linkedMapOf("Fixed" to 0, "Minimum" to 1, "Tight" to 2)
  private val FONT_STYLES = linkedMapOf("Normal" to FontStyle.Normal, "Italic" to FontStyle.Italic)
  private val FONT_FAMILIES = linkedMapOf(
    "Default" to FontFamily.Default,
    "SansSerif" to FontFamily.SansSerif,
    "Serif" to FontFamily.Serif,
    "Monospace" to FontFamily.Monospace,
    "Cursive" to FontFamily.Cursive,
  )
  private val TEXT_ALIGNS = linkedMapOf(
    "Left" to TextAlign.Left,
    "Right" to TextAlign.Right,
    "Center" to TextAlign.Center,
    "Justify" to TextAlign.Justify,
    "Start" to TextAlign.Start,
    "End" to TextAlign.End,
    "Unspecified" to TextAlign.Unspecified,
  )
  private val TEXT_OVERFLOWS = linkedMapOf(
    "Clip" to TextOverflow.Clip,
    "Ellipsis" to TextOverflow.Ellipsis,
    "Visible" to TextOverflow.Visible,
    "StartEllipsis" to TextOverflow.StartEllipsis,
    "MiddleEllipsis" to TextOverflow.MiddleEllipsis,
  )
  private val TEXT_DECORATIONS = linkedMapOf(
    "None" to TextDecoration.None,
    "Underline" to TextDecoration.Underline,
    "LineThrough" to TextDecoration.LineThrough,
  )
  private val ALIGNMENTS: Map<String, Alignment> = linkedMapOf(
    "TopStart" to Alignment.TopStart, "TopCenter" to Alignment.TopCenter, "TopEnd" to Alignment.TopEnd,
    "CenterStart" to Alignment.CenterStart, "Center" to Alignment.Center, "CenterEnd" to Alignment.CenterEnd,
    "BottomStart" to Alignment.BottomStart, "BottomCenter" to Alignment.BottomCenter, "BottomEnd" to Alignment.BottomEnd,
  )
  private val H_ALIGNMENTS: Map<String, Any> = linkedMapOf(
    "Start" to Alignment.Start,
    "CenterHorizontally" to Alignment.CenterHorizontally,
    "End" to Alignment.End,
  )
  private val V_ALIGNMENTS: Map<String, Any> = linkedMapOf(
    "Top" to Alignment.Top,
    "CenterVertically" to Alignment.CenterVertically,
    "Bottom" to Alignment.Bottom,
  )
  private val H_ARRANGEMENTS: Map<String, Any> = linkedMapOf(
    "Start" to Arrangement.Start,
    "End" to Arrangement.End,
    "Center" to Arrangement.Center,
    "SpaceBetween" to Arrangement.SpaceBetween,
    "SpaceAround" to Arrangement.SpaceAround,
    "SpaceEvenly" to Arrangement.SpaceEvenly,
  )
  private val V_ARRANGEMENTS: Map<String, Any> = linkedMapOf(
    "Top" to Arrangement.Top,
    "Bottom" to Arrangement.Bottom,
    "Center" to Arrangement.Center,
    "SpaceBetween" to Arrangement.SpaceBetween,
    "SpaceAround" to Arrangement.SpaceAround,
    "SpaceEvenly" to Arrangement.SpaceEvenly,
  )
  private val CONTENT_SCALES = linkedMapOf(
    "Crop" to ContentScale.Crop,
    "Fit" to ContentScale.Fit,
    "FillHeight" to ContentScale.FillHeight,
    "FillWidth" to ContentScale.FillWidth,
    "Inside" to ContentScale.Inside,
    "None" to ContentScale.None,
    "FillBounds" to ContentScale.FillBounds,
  )
  private val FILTER_QUALITIES = linkedMapOf(
    "None" to FilterQuality.None,
    "Low" to FilterQuality.Low,
    "Medium" to FilterQuality.Medium,
    "High" to FilterQuality.High,
  )
}
