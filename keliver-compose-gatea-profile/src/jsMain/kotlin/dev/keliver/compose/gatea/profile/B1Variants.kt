/*
 * Copyright (C) 2026 Keliver contributors.
 * Licensed under the Apache License, Version 2.0.
 */
@file:OptIn(RedwoodCodegenApi::class)

package dev.keliver.compose.gatea.profile

import androidx.compose.runtime.Composable
import androidx.compose.runtime.NonRestartableComposable
import dev.keliver.RedwoodCodegenApi
import dev.keliver.compose.RedwoodComposeNode
import dev.keliver.compose.WidgetNode
import dev.keliver.compose.foundation.background
import dev.keliver.compose.foundation.clickable
import dev.keliver.compose.foundation.layout.Arrangement
import dev.keliver.compose.foundation.layout.Box
import dev.keliver.compose.foundation.layout.BoxScope
import dev.keliver.compose.foundation.layout.Column
import dev.keliver.compose.foundation.layout.ColumnScope
import dev.keliver.compose.foundation.layout.Row
import dev.keliver.compose.foundation.layout.RowScope
import dev.keliver.compose.foundation.layout.Spacer
import dev.keliver.compose.foundation.layout.fillMaxWidth
import dev.keliver.compose.foundation.layout.height
import dev.keliver.compose.foundation.layout.padding
import dev.keliver.compose.foundation.layout.size
import dev.keliver.compose.foundation.layout.width
import dev.keliver.compose.foundation.shape.RoundedCornerShape
import dev.keliver.compose.gatea.widget.GenBox1 as GenBox1Widget
import dev.keliver.compose.gatea.widget.GenBox2 as GenBox2Widget
import dev.keliver.compose.gatea.widget.GenColumn1 as GenColumn1Widget
import dev.keliver.compose.gatea.widget.GenRow1 as GenRow1Widget
import dev.keliver.compose.gatea.widget.GenSpacer1 as GenSpacer1Widget
import dev.keliver.compose.gatea.widget.GenText1 as GenText1Widget
import dev.keliver.compose.gatea.widget.KeliverComposeGateAWidgetFactoryOwner
import dev.keliver.compose.internal.splitModifierEvents
import dev.keliver.compose.material3.LocalTextStyle
import dev.keliver.compose.material3.Text
import dev.keliver.compose.ui.Alignment
import dev.keliver.compose.ui.Modifier
import dev.keliver.compose.ui.graphics.Color
import dev.keliver.compose.ui.text.font.FontWeight
import dev.keliver.compose.ui.text.style.TextOverflow
import dev.keliver.compose.ui.unit.Dp
import dev.keliver.compose.ui.unit.TextUnit
import dev.keliver.compose.ui.unit.dp
import dev.keliver.compose.ui.unit.sp
import dev.keliver.sample.threeway.B1Shell

// NF5 B1 speed spike (docs/nf5-b1/SPEED.md). Bench code only: the same three loading shells as the
// sample's B1Shells.kt, written once against a primitive set ([Prim]) so that each trim is a switch of
// an OBJECT chosen outside the composition. A composable `if` would add a replace group per call and
// pollute the measurement, so nothing here branches on a trim inside a composable.
//
// A case is named `<shell>@v[-trim]...` (B1Slices.kt, `b1prep`); `v` alone is the baseline, written
// through [Prim] with the library's own widgets (it must emit the same batch as B1Shells.kt).
//   spacer   a placeholder bar is a Spacer, not an empty Box (no content group)
//   size     one `size(w, h)` element instead of `width(w).height(h)`
//   flat     a wrapper whose only job is padding is dropped; the padding moves onto its child
//   fast     what a generator change would emit: the public stubs call the node directly (no wrapper
//            or Gen* restart group, no LocalTextStyle reads). The batch is the library's, byte for byte
//   lts      (with fast) the Text stub still reads LocalTextStyle twice, as the generated Text does
//   skipdef  (with fast) a property still at its default is not sent. THE BATCH CHANGES: it assumes the
//            host's widget already holds the schema default
//   rows<N>  the list shell's skeleton has N rows, not 16 (the viewport's rows)

private val Indigo = Color(0xFF3F51B5)
private val Muted = Color(0xFF6B6B73)
private val ActionBg = Color(0xFFE8EAF6)
private val Bar = Color(0x1F1C1B1F)

private val DetailLabels = listOf("Customer", "Ship to", "Reference", "Note")
private val HeavyLabels = listOf(
  "Order" to listOf("Order id", "Title", "Status", "Amount", "Reference", "Placed"),
  "Customer" to listOf("Name", "Account", "Tier", "Since", "Orders", "Note"),
  "Shipping" to listOf("Address", "Method", "Carrier", "Tracking", "Weight", "Packages"),
  "Payment" to listOf("Method", "Subtotal", "Tax", "Discount", "Total", "Invoice"),
)
private val HeavyActions = listOf("Call", "Email", "Cancel")

/** The widgets a shell is made of. Methods add no group of their own: they are non-restartable. */
internal interface Prim {
  @Composable fun box(m: Modifier, align: Alignment = Alignment.TopStart, content: @Composable BoxScope.() -> Unit)

  /** A box (or Spacer) with no content: a placeholder bar. */
  @Composable fun empty(m: Modifier)

  @Composable fun row(m: Modifier, va: Alignment.Vertical = Alignment.Top, content: @Composable RowScope.() -> Unit)

  @Composable fun column(m: Modifier, ha: Alignment.Horizontal = Alignment.Start, content: @Composable ColumnScope.() -> Unit)

  @Composable fun text(s: String, m: Modifier = Modifier, color: Color = Color.Unspecified, fontSize: TextUnit = TextUnit.Unspecified, fontWeight: FontWeight? = null, maxLines: Int = Int.MAX_VALUE)
}

/** The library's own public widgets: what an app calls today. */
internal open class LibPrimBase : Prim {
  @Composable @NonRestartableComposable
  override fun box(m: Modifier, align: Alignment, content: @Composable BoxScope.() -> Unit) = Box(m, align, content = content)

  @Composable @NonRestartableComposable
  override fun empty(m: Modifier) = Box(m)

  @Composable @NonRestartableComposable
  override fun row(m: Modifier, va: Alignment.Vertical, content: @Composable RowScope.() -> Unit) = Row(m, verticalAlignment = va, content = content)

  @Composable @NonRestartableComposable
  override fun column(m: Modifier, ha: Alignment.Horizontal, content: @Composable ColumnScope.() -> Unit) = Column(m, horizontalAlignment = ha, content = content)

  @Composable @NonRestartableComposable
  override fun text(s: String, m: Modifier, color: Color, fontSize: TextUnit, fontWeight: FontWeight?, maxLines: Int) =
    Text(s, m, color = color, fontSize = fontSize, fontWeight = fontWeight, maxLines = maxLines)
}

internal object LibPrim : LibPrimBase()

/** [LibPrim] with the bar as a Spacer. */
internal object SpacerPrim : LibPrimBase() {
  @Composable @NonRestartableComposable
  override fun empty(m: Modifier) = Spacer(m)
}

private object MyBoxScope : BoxScope
private object MyRowScope : RowScope
private object MyColumnScope : ColumnScope

private typealias Owner = KeliverComposeGateAWidgetFactoryOwner<Any>

/**
 * What the generator could emit instead of the two-level stubs (public function, then `Gen*`):
 * the node directly, in one non-restartable function. The updates are the stubs' own, in the same
 * order, so the batch is the library's. With [skipDefaults] a property at its default is not sent.
 */
internal interface StyleReads {
  @Composable fun read()
}

internal object NoStyleReads : StyleReads {
  @Composable @NonRestartableComposable
  override fun read() {}
}

internal object LtsStyleReads : StyleReads {
  @Composable @NonRestartableComposable
  override fun read() {
    val a = LocalTextStyle.current
    val b = LocalTextStyle.current
    check(a == b)
  }
}

internal open class FastPrim(private val skipDefaults: Boolean, private val styleReads: StyleReads = NoStyleReads) : Prim {
  @Composable @NonRestartableComposable
  override fun box(m: Modifier, align: Alignment, content: @Composable BoxScope.() -> Unit) {
    val split = splitModifierEvents(m)
    val skip = skipDefaults
    RedwoodComposeNode<Owner, GenBox1Widget<Any>, Any>(
      factory = { it.KeliverComposeGateA.GenBox1() },
      update = {
        set(align) { if (!skip || it != Alignment.TopStart) { recordChanged(); widget.contentAlignment(it) } }
        set(false) { if (!skip) { recordChanged(); widget.propagateMinConstraints(it) } }
        set(split.events) { recordChanged(); widget.modifierEvent(it) }
        set(split.modifier, WidgetNode.SetModifiers)
      },
      content = { Children(GenBox1Widget<Any>::content) { MyBoxScope.content() } },
    )
  }

  @Composable @NonRestartableComposable
  override fun empty(m: Modifier) {
    val split = splitModifierEvents(m)
    RedwoodComposeNode<Owner, GenBox2Widget<Any>, Any>(
      factory = { it.KeliverComposeGateA.GenBox2() },
      update = {
        set(split.events) { recordChanged(); widget.modifierEvent(it) }
        set(split.modifier, WidgetNode.SetModifiers)
      },
      content = {},
    )
  }

  @Composable @NonRestartableComposable
  override fun row(m: Modifier, va: Alignment.Vertical, content: @Composable RowScope.() -> Unit) {
    val split = splitModifierEvents(m)
    val skip = skipDefaults
    RedwoodComposeNode<Owner, GenRow1Widget<Any>, Any>(
      factory = { it.KeliverComposeGateA.GenRow1() },
      update = {
        set(Arrangement.Start) { if (!skip) { recordChanged(); widget.horizontalArrangement(it) } }
        set(va) { if (!skip || it != Alignment.Top) { recordChanged(); widget.verticalAlignment(it) } }
        set(split.events) { recordChanged(); widget.modifierEvent(it) }
        set(split.modifier, WidgetNode.SetModifiers)
      },
      content = { Children(GenRow1Widget<Any>::content) { MyRowScope.content() } },
    )
  }

  @Composable @NonRestartableComposable
  override fun column(m: Modifier, ha: Alignment.Horizontal, content: @Composable ColumnScope.() -> Unit) {
    val split = splitModifierEvents(m)
    val skip = skipDefaults
    RedwoodComposeNode<Owner, GenColumn1Widget<Any>, Any>(
      factory = { it.KeliverComposeGateA.GenColumn1() },
      update = {
        set(Arrangement.Top) { if (!skip) { recordChanged(); widget.verticalArrangement(it) } }
        set(ha) { if (!skip || it != Alignment.Start) { recordChanged(); widget.horizontalAlignment(it) } }
        set(split.events) { recordChanged(); widget.modifierEvent(it) }
        set(split.modifier, WidgetNode.SetModifiers)
      },
      content = { Children(GenColumn1Widget<Any>::content) { MyColumnScope.content() } },
    )
  }

  @Composable @NonRestartableComposable
  override fun text(s: String, m: Modifier, color: Color, fontSize: TextUnit, fontWeight: FontWeight?, maxLines: Int) {
    val split = splitModifierEvents(m)
    val skip = skipDefaults
    // `lts`: the generated Text reads LocalTextStyle twice (the parameter default, then `default_style`)
    // and sends null when the style equals it. The object is chosen outside the composition (no group).
    styleReads.read()
    RedwoodComposeNode<Owner, GenText1Widget<Any>, Any>(
      factory = { it.KeliverComposeGateA.GenText1() },
      update = {
        set(s) { recordChanged(); widget.text(it) }
        set(color) { if (!skip || it != Color.Unspecified) { recordChanged(); widget.color(it) } }
        set(fontSize) { if (!skip || it != TextUnit.Unspecified) { recordChanged(); widget.fontSize(it) } }
        set(null as dev.keliver.compose.ui.text.font.FontStyle?) { if (!skip) { recordChanged(); widget.fontStyle(it) } }
        set(fontWeight) { if (!skip || it != null) { recordChanged(); widget.fontWeight(it) } }
        set(null as dev.keliver.compose.ui.text.font.FontFamily?) { if (!skip) { recordChanged(); widget.fontFamily(it) } }
        set(TextUnit.Unspecified) { if (!skip) { recordChanged(); widget.letterSpacing(it) } }
        set(null as dev.keliver.compose.ui.text.style.TextDecoration?) { if (!skip) { recordChanged(); widget.textDecoration(it) } }
        set(null as dev.keliver.compose.ui.text.style.TextAlign?) { if (!skip) { recordChanged(); widget.textAlign(it) } }
        set(TextUnit.Unspecified) { if (!skip) { recordChanged(); widget.lineHeight(it) } }
        set(TextOverflow.Clip) { if (!skip) { recordChanged(); widget.overflow(it) } }
        set(true) { if (!skip) { recordChanged(); widget.softWrap(it) } }
        set(maxLines) { if (!skip || it != Int.MAX_VALUE) { recordChanged(); widget.maxLines(it) } }
        set(1) { if (!skip) { recordChanged(); widget.minLines(it) } }
        set(null as dev.keliver.compose.ui.text.TextStyle?) { if (!skip) { recordChanged(); widget.style(it) } }
        set(split.events) { recordChanged(); widget.modifierEvent(it) }
        set(split.modifier, WidgetNode.SetModifiers)
      },
      content = {},
    )
  }
}

/** [FastPrim] with the bar as a Spacer. */
internal class FastSpacerPrim(skipDefaults: Boolean, styleReads: StyleReads = NoStyleReads) : FastPrim(skipDefaults, styleReads) {
  @Composable @NonRestartableComposable
  override fun empty(m: Modifier) {
    val split = splitModifierEvents(m)
    RedwoodComposeNode<Owner, GenSpacer1Widget<Any>, Any>(
      factory = { it.KeliverComposeGateA.GenSpacer1() },
      update = {
        set(split.events) { recordChanged(); widget.modifierEvent(it) }
        set(split.modifier, WidgetNode.SetModifiers)
      },
      content = {},
    )
  }
}

/** A bar with a wrapper that only pads: written out, or (flat) the padding on the bar itself. */
internal interface Wrap {
  @Composable fun padded(p: Prim, outer: Modifier, bar: Modifier)
}

internal object NestedWrap : Wrap {
  @Composable @NonRestartableComposable
  override fun padded(p: Prim, outer: Modifier, bar: Modifier) = p.box(outer) { p.empty(bar) }
}

internal object FlatWrap : Wrap {
  @Composable @NonRestartableComposable
  override fun padded(p: Prim, outer: Modifier, bar: Modifier) = p.empty(outer.then(bar))
}

/** The structure switches ([Prim] is the widget switch). */
internal class Variant(val prim: Prim, val size: Boolean, val wrap: Wrap, val rows: Int) {
  fun wh(w: Dp, h: Dp): Modifier = if (size) Modifier.size(w, h) else Modifier.width(w).height(h)

  fun barMod(w: Dp, h: Dp, shape: Int = 4): Modifier = wh(w, h).background(Bar, RoundedCornerShape(shape.dp))

  @Composable @NonRestartableComposable
  fun padded(outer: Modifier, w: Dp, h: Dp) = wrap.padded(prim, outer, barMod(w, h))
}

private fun parse(trims: Set<String>): Variant {
  val fast = "fast" in trims
  val skip = "skipdef" in trims
  val prim: Prim = when {
    fast && "spacer" in trims -> FastSpacerPrim(skip, if ("lts" in trims) LtsStyleReads else NoStyleReads)
    fast -> FastPrim(skip, if ("lts" in trims) LtsStyleReads else NoStyleReads)
    "spacer" in trims -> SpacerPrim
    else -> LibPrim
  }
  val rows = trims.firstOrNull { it.startsWith("rows") }?.removePrefix("rows")?.toInt() ?: 16
  return Variant(prim, size = "size" in trims, wrap = if ("flat" in trims) FlatWrap else NestedWrap, rows = rows)
}

/** The shell for `<shell>@v-<trim>-…`, or null for `full`. [spec] is the part after `@`. */
internal fun b1VariantContent(shell: B1Shell, spec: String): (@Composable () -> Unit)? {
  val trims = spec.split('-').toSet()
  val v = parse(trims)
  // `blocks`: each section / row is its own @Composable (a restart scope, so a pause point);
  // `chunk<N>`: with it, N siblings share one more scope (a balanced tree instead of a flat fan-out).
  val blocks = "blocks" in trims
  val chunk = trims.firstOrNull { it.startsWith("chunk") }?.removePrefix("chunk")?.toInt() ?: 0
  val part = trims.firstOrNull { it.startsWith("part") }?.removePrefix("part")?.toInt()
  if (part != null) {
    return when (shell) {
      B1Shell.Heavy -> { { VHeavyPart(v, part) } }
      B1Shell.List -> { { VListPart(v, part) } }
      else -> error("part needs heavy or list")
    }
  }
  return when (shell) {
    B1Shell.Simple -> { { VDetailShell(v) } }
    B1Shell.Heavy -> if (blocks) { { VHeavyBlocks(v, chunk) } } else { { VHeavyShell(v) } }
    B1Shell.List -> if (blocks) { { VListBlocks(v, chunk) } } else { { VListShell(v) } }
    B1Shell.Full, B1Shell.HeavyS2, B1Shell.HeavyS4, B1Shell.HeavyS6,
    B1Shell.BoundHeavy, B1Shell.BoundS2, B1Shell.BoundS4, B1Shell.BoundS6,
    B1Shell.PlaceHeavy, B1Shell.PlaceS2, B1Shell.PlaceS4, B1Shell.PlaceS6,
    B1Shell.List11, B1Shell.ListR2, B1Shell.ListR3, B1Shell.ListR4, B1Shell.ListR3Lazy, B1Shell.HeavyS4Lazy, B1Shell.HeavyS6Lazy,
    B1Shell.ListData, B1Shell.ListOpen,
    -> null
  }
}

@Composable
private fun VHeader(v: Variant) {
  val p = v.prim
  p.row(Modifier.fillMaxWidth().height(56.dp).background(Indigo), Alignment.CenterVertically) {
    p.box(v.wh(72.dp, 56.dp).clickable(onClick = {}), Alignment.Center) {
      p.text("Back", color = Color.White, fontSize = 16.sp)
    }
    p.text("Loading…", color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Medium, maxLines = 1)
  }
}

@Composable
private fun VChip(v: Variant) {
  v.prim.empty(Modifier.padding(top = 4.dp).then(v.wh(56.dp, 20.dp)).background(Bar, RoundedCornerShape(10.dp)))
}

@Composable
private fun VAction(v: Variant, label: String, m: Modifier) {
  val p = v.prim
  p.box(m.height(48.dp).padding(4.dp).background(ActionBg, RoundedCornerShape(8.dp)).clickable(onClick = {}), Alignment.Center) {
    p.text(label, color = Indigo, fontSize = 14.sp, fontWeight = FontWeight.Medium)
  }
}

@Composable
private fun VDetailShell(v: Variant) {
  val p = v.prim
  VHeader(v)
  p.column(Modifier.fillMaxWidth().padding(16.dp)) {
    p.row(Modifier, Alignment.CenterVertically) {
      p.box(Modifier.weight(1f).height(34.dp)) { p.empty(v.barMod(120.dp, 28.dp)) }
      VChip(v)
    }
    for (label in DetailLabels) {
      p.column(Modifier.fillMaxWidth().padding(top = 12.dp)) {
        p.text(label, color = Muted, fontSize = 12.sp)
        p.empty(v.barMod(200.dp, 18.dp))
      }
    }
    v.padded(Modifier.padding(top = 16.dp), 160.dp, 14.dp)
  }
}

@Composable
private fun VHeavyShell(v: Variant) {
  val p = v.prim
  VHeader(v)
  p.column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
    p.row(Modifier.height(40.dp), Alignment.CenterVertically) {
      p.box(Modifier.weight(1f)) { p.empty(v.barMod(120.dp, 28.dp)) }
      VChip(v)
    }
    p.row(Modifier.height(28.dp)) {
      repeat(4) { VChip(v) }
    }
    for ((section, labels) in HeavyLabels) {
      p.text(section, Modifier.padding(top = 8.dp), color = Indigo, fontSize = 14.sp, fontWeight = FontWeight.Medium)
      for (label in labels) {
        p.row(Modifier.fillMaxWidth().height(20.dp), Alignment.CenterVertically) {
          p.text(label, Modifier.width(112.dp), color = Muted, fontSize = 13.sp)
          p.empty(v.barMod(140.dp, 14.dp))
        }
      }
    }
    p.row(Modifier.fillMaxWidth().height(48.dp).padding(top = 8.dp)) {
      for (label in HeavyActions) VAction(v, label, Modifier.weight(1f))
    }
    v.padded(Modifier.padding(top = 8.dp), 160.dp, 14.dp)
  }
}

@Composable
private fun VListShell(v: Variant) {
  val p = v.prim
  p.row(Modifier.fillMaxWidth().height(56.dp).background(Indigo), Alignment.CenterVertically) {
    p.empty(v.wh(16.dp, 56.dp))
    p.text("Orders", color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Medium, maxLines = 1)
  }
  p.row(Modifier.fillMaxWidth().height(48.dp)) {
    VAction(v, "Load 20", Modifier.weight(1f))
    VAction(v, "Load 1,000", Modifier.weight(1f))
  }
  p.box(Modifier.fillMaxWidth().height(24.dp).padding(horizontal = 16.dp)) { p.empty(v.barMod(140.dp, 14.dp)) }
  p.column(Modifier.fillMaxWidth()) {
    repeat(v.rows) {
      p.row(Modifier.fillMaxWidth().height(72.dp).padding(horizontal = 16.dp), Alignment.CenterVertically) {
        p.column(Modifier.weight(1f)) {
          p.empty(v.barMod(180.dp, 18.dp))
          v.padded(Modifier.padding(top = 4.dp), 120.dp, 14.dp)
        }
        p.column(Modifier, Alignment.End) {
          p.empty(v.barMod(64.dp, 16.dp))
          VChip(v)
        }
      }
    }
  }
}

// Slicing structure (the `blocks` / `chunk<N>` trims): the same widgets as VHeavyShell / VListShell,
// with the app's blocks as their own composables. Pause points are restartable calls, and a pause
// defers a whole call, so where the calls are decides how many scopes one pause defers.

@Composable
private fun VHeavyBlocks(v: Variant, chunk: Int) {
  val p = v.prim
  VHeader(v)
  p.column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
    p.row(Modifier.height(40.dp), Alignment.CenterVertically) {
      p.box(Modifier.weight(1f)) { p.empty(v.barMod(120.dp, 28.dp)) }
      VChip(v)
    }
    p.row(Modifier.height(28.dp)) {
      repeat(4) { VChip(v) }
    }
    for ((section, labels) in HeavyLabels) VSection(v, section, labels, chunk)
    p.row(Modifier.fillMaxWidth().height(48.dp).padding(top = 8.dp)) {
      for (label in HeavyActions) VAction(v, label, Modifier.weight(1f))
    }
    v.padded(Modifier.padding(top = 8.dp), 160.dp, 14.dp)
  }
}

@Composable
private fun VSection(v: Variant, section: String, labels: List<String>, chunk: Int) {
  v.prim.text(section, Modifier.padding(top = 8.dp), color = Indigo, fontSize = 14.sp, fontWeight = FontWeight.Medium)
  if (chunk <= 0) {
    for (label in labels) VLabelRow(v, label)
  } else {
    for (group in labels.chunked(chunk)) VLabelGroup(v, group)
  }
}

@Composable
private fun VLabelGroup(v: Variant, group: List<String>) {
  for (label in group) VLabelRow(v, label)
}

@Composable
private fun VLabelRow(v: Variant, label: String) {
  val p = v.prim
  p.row(Modifier.fillMaxWidth().height(20.dp), Alignment.CenterVertically) {
    p.text(label, Modifier.width(112.dp), color = Muted, fontSize = 13.sp)
    p.empty(v.barMod(140.dp, 14.dp))
  }
}

@Composable
private fun VListBlocks(v: Variant, chunk: Int) {
  val p = v.prim
  p.row(Modifier.fillMaxWidth().height(56.dp).background(Indigo), Alignment.CenterVertically) {
    p.empty(v.wh(16.dp, 56.dp))
    p.text("Orders", color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Medium, maxLines = 1)
  }
  p.row(Modifier.fillMaxWidth().height(48.dp)) {
    VAction(v, "Load 20", Modifier.weight(1f))
    VAction(v, "Load 1,000", Modifier.weight(1f))
  }
  p.box(Modifier.fillMaxWidth().height(24.dp).padding(horizontal = 16.dp)) { p.empty(v.barMod(140.dp, 14.dp)) }
  p.column(Modifier.fillMaxWidth()) {
    if (chunk <= 0) {
      repeat(v.rows) { VSkelRow(v) }
    } else {
      repeat((v.rows + chunk - 1) / chunk) { g -> VSkelGroup(v, minOf(chunk, v.rows - g * chunk)) }
    }
  }
}

@Composable
private fun VSkelGroup(v: Variant, n: Int) {
  repeat(n) { VSkelRow(v) }
}

@Composable
private fun VSkelRow(v: Variant) {
  val p = v.prim
  p.row(Modifier.fillMaxWidth().height(72.dp).padding(horizontal = 16.dp), Alignment.CenterVertically) {
    p.column(Modifier.weight(1f)) {
      p.empty(v.barMod(180.dp, 18.dp))
      v.padded(Modifier.padding(top = 4.dp), 120.dp, 14.dp)
    }
    p.column(Modifier, Alignment.End) {
      p.empty(v.barMod(64.dp, 16.dp))
      VChip(v)
    }
  }
}

// Sections as their own compositions (the `part<N>` trim; option (c) and the owner's decision (ii)):
// part N is composed alone, in its own entry, so its time is what one section costs as a
// sub-composition (compose, apply and the batch of that section only). Heavy: 0 = header + amount
// row + chips, 1-4 = the four sections, 5 = actions + footer. List: 0 = header, actions, count bar,
// 1-4 = four skeleton rows each.

@Composable
private fun VHeavyPart(v: Variant, part: Int) {
  val p = v.prim
  when (part) {
    0 -> {
      VHeader(v)
      p.row(Modifier.height(40.dp), Alignment.CenterVertically) {
        p.box(Modifier.weight(1f)) { p.empty(v.barMod(120.dp, 28.dp)) }
        VChip(v)
      }
      p.row(Modifier.height(28.dp)) { repeat(4) { VChip(v) } }
    }
    in 1..4 -> {
      val (section, labels) = HeavyLabels[part - 1]
      VSection(v, section, labels, 0)
    }
    else -> {
      p.row(Modifier.fillMaxWidth().height(48.dp).padding(top = 8.dp)) {
        for (label in HeavyActions) VAction(v, label, Modifier.weight(1f))
      }
      v.padded(Modifier.padding(top = 8.dp), 160.dp, 14.dp)
    }
  }
}

@Composable
private fun VListPart(v: Variant, part: Int) {
  val p = v.prim
  if (part == 0) {
    p.row(Modifier.fillMaxWidth().height(56.dp).background(Indigo), Alignment.CenterVertically) {
      p.empty(v.wh(16.dp, 56.dp))
      p.text("Orders", color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Medium, maxLines = 1)
    }
    p.row(Modifier.fillMaxWidth().height(48.dp)) {
      VAction(v, "Load 20", Modifier.weight(1f))
      VAction(v, "Load 1,000", Modifier.weight(1f))
    }
    p.box(Modifier.fillMaxWidth().height(24.dp).padding(horizontal = 16.dp)) { p.empty(v.barMod(140.dp, 14.dp)) }
  } else {
    p.column(Modifier.fillMaxWidth()) { repeat(4) { VSkelRow(v) } }
  }
}
