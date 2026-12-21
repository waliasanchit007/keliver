/*
 * Copyright (C) 2026 Keliver contributors.
 * Licensed under the Apache License, Version 2.0.
 */
package dev.keliver.sample.threeway

import androidx.compose.runtime.Composable
import dev.keliver.compose.foundation.background
import dev.keliver.compose.foundation.clickable
import dev.keliver.compose.foundation.layout.Box
import dev.keliver.compose.foundation.layout.Column
import dev.keliver.compose.foundation.layout.Row
import dev.keliver.compose.foundation.layout.fillMaxWidth
import dev.keliver.compose.foundation.layout.height
import dev.keliver.compose.foundation.layout.padding
import dev.keliver.compose.foundation.layout.width
import dev.keliver.compose.foundation.shape.RoundedCornerShape
import dev.keliver.compose.material3.Text
import dev.keliver.compose.ui.Alignment
import dev.keliver.compose.ui.Modifier
import dev.keliver.compose.ui.graphics.Color
import dev.keliver.compose.ui.text.font.FontWeight
import dev.keliver.compose.ui.unit.Dp
import dev.keliver.compose.ui.unit.dp
import dev.keliver.compose.ui.unit.sp

// NF5 B1, (d) "measure real shells" (docs/nf5-b1/README.md, "Real shells"). Bench code only: the
// loading shells an app would write for the three-way bench's screens under (B)'s design
// (docs/SHOW_BEFORE_COMPUTE.md 3.2 "What the shell looks like" and 3.4 M7): a revealable kind's
// shell is its loading UI, the destination's own layout for an item whose data has not arrived.
// So each shell below is ThreewayScreens.kt's layout with every data text replaced by a placeholder
// bar (decision 13: one rounded bar per text line, at the text's line height) and every fixed label,
// section title and action kept, so that the data fills the shell in place (I4b).
//
// The loading semantics: the header's title is a real Text, "Loading…", in the slot the bind fills
// with the route's title (3.4: "texts at nodes the arguments feed aside"); TalkBack reads it.
// Placeholder bars that the data replaces (list rows) would carry `Modifier.shellOnly()` in the
// product; that modifier does not exist yet, so it is a comment here.
//
// The helpers repeat ThreewayScreens.kt's private Header, Action and colours on purpose, so that
// file, which the Android host also compiles, is unchanged.

internal val ShellIndigo = Color(0xFF3F51B5)
internal val ShellMuted = Color(0xFF6B6B73)
private val ShellActionBg = Color(0xFFE8EAF6)

/** A placeholder bar's colour: the text colour at low alpha (decision 13). */
private val Bar = Color(0x1F1C1B1F)

/** The shell the B1 measurement composes (`b1shell`): a loading shell, or [Full], the detail with its data. */
enum class B1Shell(
  val code: String,
  val sections: Int = 0,
  /** NF5 B1 list kind: the viewport's skeleton rows per section (the frame is section 0); 0: not the list kind. */
  val rowsPerSection: Int = 0,
  /** NF5 B1 lazy creation: each section's composition is created at its own call (B1Env.lazySections). */
  val lazy: Boolean = false,
) {
  /** The simple detail's shell ([DetailShell]). */
  Simple("simple"),

  /** The heavy detail's shell ([HeavyDetailShell]). */
  Heavy("heavy"),

  /** A large but realistic shell: the list's loading UI with 16 skeleton rows ([ListShell]). */
  List("list"),

  /** Not a shell: the full detail for an item, the worst case (what B1's first numbers composed). */
  Full("full"),

  /** NF5 B1 sections: the heavy shell as a chrome plus two sections of two detail blocks each ([HeavyDetailShellSectioned]). */
  HeavyS2("heavy-s2", sections = 2),

  /** The same with four sections of one detail block each (19 widgets, SPEED.md's "about 20 widgets"). */
  HeavyS4("heavy-s4", sections = 4),

  /**
   * Six sections and a chrome that is only the skeleton (a Column and the placeholders): the header, the
   * amount row and the chips; the four detail blocks; the actions and the footer ([HeavyDetailShellSkeleton]).
   */
  HeavyS6("heavy-s6", sections = 6),

  /** The BIND's cost (B1BoundShells.kt): the heavy shell with the data filled in at the bind, one go (0 sections), 2, 4 or 6 sections. */
  BoundHeavy("bheavy"),
  BoundS2("bheavy-s2", sections = 2),
  BoundS4("bheavy-s4", sections = 4),
  BoundS6("bheavy-s6", sections = 6),

  /** The same shells with every value a Text from the start ([B1BindState.inPlace]): the bind changes properties only. */
  PlaceHeavy("pheavy"),
  PlaceS2("pheavy-s2", sections = 2),
  PlaceS4("pheavy-s4", sections = 4),
  PlaceS6("pheavy-s6", sections = 6),

  /** NF5 B1 list kind (SECTIONS.md, "The list kind"): the viewport's 11-row skeleton ([ListSkeletonRows]) in one go. */
  List11("list11"),

  /** The same as a skeleton chrome, the frame (header, actions, count line) and the rows in sections of 2, 3 and 4 rows. */
  ListR2("list-r2", sections = 7, rowsPerSection = 2),
  ListR3("list-r3", sections = 5, rowsPerSection = 3),
  ListR4("list-r4", sections = 4, rowsPerSection = 4),

  /** NF5 B1 lazy creation: each section's composition created at its own call, the list in 3-row sections and the heavy shell in 4 and 6. */
  ListR3Lazy("list-r3-lazy", sections = 5, rowsPerSection = 3, lazy = true),
  HeavyS4Lazy("heavy-s4-lazy", sections = 4, lazy = true),
  HeavyS6Lazy("heavy-s6-lazy", sections = 6, lazy = true),

  /**
   * The list kind's REAL bind (B1BoundShells.kt): prepared as the 3-row skeleton, the data's arrival removes the row
   * sections and composes a LazyColumn of [B1BindState.rows] rows in the chrome ([ListShellSectionedBound]).
   */
  ListData("blist-r3", sections = 5, rowsPerSection = 3),

  /** The ordinary open of that screen, unprepared: the frame and a LazyColumn of [ListSkeletonRows] data rows in one go ([ListOpenShell]). */
  ListOpen("blist-open"),
  ;

  /** A shell the bind fills with data ([HeavyDetailShellBound]). */
  val bound: Boolean get() = code.startsWith("bheavy") || inPlace

  /** The in-place variant: every value is a Text from the start (empty while loading), so a bind only changes properties. */
  val inPlace: Boolean get() = code.startsWith("pheavy")

  companion object {
    fun of(code: String): B1Shell = entries.first { it.code == code }
  }
}

/** The shell for [shell], or null for [B1Shell.Full] (the caller composes the detail itself). */
fun b1ShellContent(shell: B1Shell): (@Composable () -> Unit)? = when (shell) {
  B1Shell.Simple -> { { DetailShell(onBack = {}) } }
  B1Shell.Heavy -> { { HeavyDetailShell(onBack = {}) } }
  B1Shell.List -> { { ListShell() } }
  B1Shell.BoundHeavy, B1Shell.PlaceHeavy -> { { HeavyDetailShellBound(onBack = {}, count = 0) { _, block -> block() } } }
  B1Shell.Full, B1Shell.HeavyS2, B1Shell.HeavyS4, B1Shell.HeavyS6, B1Shell.BoundS2, B1Shell.BoundS4, B1Shell.BoundS6,
  B1Shell.PlaceS2, B1Shell.PlaceS4, B1Shell.PlaceS6,
  B1Shell.ListR2, B1Shell.ListR3, B1Shell.ListR4, B1Shell.ListR3Lazy, B1Shell.HeavyS4Lazy, B1Shell.HeavyS6Lazy,
  B1Shell.ListData,
  -> null
  B1Shell.ListOpen -> { { ListOpenShell(ListSkeletonRows) } }
  B1Shell.List11 -> { { ListShell(ListSkeletonRows) } }
}

/** The viewport's skeleton rows: SECTIONS.md's 11 rows of 72 dp, with the frame 920 dp, the tallest first viewport the design tests use (891 dp). */
const val ListSkeletonRows = 11

/**
 * NF5 B1 list kind: [ListShell] as a skeleton chrome. Its Column holds only [section] placeholders: section 0 is
 * the list's frame (the header, the two actions and the count line), then the [rows] skeleton rows in
 * sections of [perSection] rows (the last takes what is left). Each section is wrapped in one Column.
 */
@Composable
fun ListShellSectioned(rows: Int, perSection: Int, section: @Composable (Int, @Composable () -> Unit) -> Unit) {
  Column(Modifier.fillMaxWidth()) {
    section(0) { Column(Modifier.fillMaxWidth()) { ListFrame() } }
    var first = 0
    var index = 1
    while (first < rows) {
      val count = minOf(perSection, rows - first)
      section(index) { Column(Modifier.fillMaxWidth()) { repeat(count) { ListRow() } } }
      first += count
      index++
    }
  }
}

/**
 * [HeavyDetailShell] as a skeleton: a Column whose six children are [section]s (0: header, amount row
 * and chips; 1-4: the detail blocks; 5: the actions and the footer), so the entry's own composition
 * holds nothing but the placeholders. Each section is wrapped in one Column.
 */
@Composable
fun HeavyDetailShellSkeleton(onBack: () -> Unit, section: @Composable (Int, @Composable () -> Unit) -> Unit) {
  Column(Modifier.fillMaxWidth()) {
    section(0) {
      Column(Modifier.fillMaxWidth()) {
        ShellHeader(onBack)
        Row(Modifier.height(40.dp).padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
          Box(Modifier.weight(1f)) { PlaceholderBar(120.dp, 28.dp) }
          ChipBar()
        }
        Row(Modifier.height(28.dp).padding(horizontal = 16.dp)) {
          repeat(4) { ChipBar() }
        }
      }
    }
    for (block in 0 until HeavyLabels.size) {
      section(1 + block) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
          val (title, labels) = HeavyLabels[block]
          HeavyBlock(title, labels)
        }
      }
    }
    section(5) {
      Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
        Row(Modifier.fillMaxWidth().height(48.dp).padding(top = 8.dp)) {
          for (label in HeavyActions) ShellAction(label, Modifier.weight(1f))
        }
        Box(Modifier.padding(top = 8.dp)) { PlaceholderBar(160.dp, 14.dp) }
      }
    }
  }
}

/**
 * NF5 B1 sections: [HeavyDetailShell] with its four detail blocks (title + six label rows each) handed
 * to [section] in [count] groups (2 or 4): the caller composes each group as a [section] of its own.
 * What stays in this composition, the chrome, is the header, the amount row, the chips, the actions
 * and the footer. Each group is wrapped in one Column (+[count] widgets against [HeavyDetailShell]).
 */
@Composable
fun HeavyDetailShellSectioned(onBack: () -> Unit, count: Int, section: @Composable (Int, @Composable () -> Unit) -> Unit) {
  if (count == 6) {
    HeavyDetailShellSkeleton(onBack, section)
    return
  }
  ShellHeader(onBack)
  Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
    Row(Modifier.height(40.dp), verticalAlignment = Alignment.CenterVertically) {
      Box(Modifier.weight(1f)) { PlaceholderBar(120.dp, 28.dp) }
      ChipBar()
    }
    Row(Modifier.height(28.dp)) {
      repeat(4) { ChipBar() }
    }
    val per = HeavyLabels.size / count
    for (block in 0 until count) {
      section(block) {
        Column(Modifier.fillMaxWidth()) {
          for ((title, labels) in HeavyLabels.subList(block * per, (block + 1) * per)) HeavyBlock(title, labels)
        }
      }
    }
    Row(Modifier.fillMaxWidth().height(48.dp).padding(top = 8.dp)) {
      for (label in HeavyActions) ShellAction(label, Modifier.weight(1f))
    }
    Box(Modifier.padding(top = 8.dp)) { PlaceholderBar(160.dp, 14.dp) }
  }
}

@Composable
private fun HeavyBlock(title: String, labels: List<String>) {
  Text(title, Modifier.padding(top = 8.dp), color = ShellIndigo, fontSize = 14.sp, fontWeight = FontWeight.Medium)
  for (label in labels) {
    Row(Modifier.fillMaxWidth().height(20.dp), verticalAlignment = Alignment.CenterVertically) {
      Text(label, Modifier.width(112.dp), color = ShellMuted, fontSize = 13.sp)
      PlaceholderBar(140.dp, 14.dp)
    }
  }
}

/**
 * The simple detail's loading UI (DetailScreen with no item): the header with Back and "Loading…",
 * the amount (28 sp) and status chip as bars, the four fields' labels with a bar for each value, and
 * a bar for the footer line. 23 widgets; the full simple detail has 22.
 */
@Composable
fun DetailShell(onBack: () -> Unit) {
  ShellHeader(onBack)
  Column(Modifier.fillMaxWidth().padding(16.dp)) {
    Row(verticalAlignment = Alignment.CenterVertically) {
      Box(Modifier.weight(1f).height(34.dp)) { PlaceholderBar(120.dp, 28.dp) }
      ChipBar()
    }
    for (label in DetailLabels) {
      Column(Modifier.fillMaxWidth().padding(top = 12.dp)) {
        Text(label, color = ShellMuted, fontSize = 12.sp)
        PlaceholderBar(200.dp, 18.dp)
      }
    }
    Box(Modifier.padding(top = 16.dp)) { PlaceholderBar(160.dp, 14.dp) }
  }
}

/**
 * The heavy detail's loading UI (HeavyDetailScreen with no item, the `varied` banner absent): the
 * header, the amount row, the four chips as bars, the four sections with their titles and their six
 * labels each and a bar per value, the three actions (real: an app draws its buttons while it
 * loads) and a bar for the footer. 99 widgets; the full heavy detail has 102.
 */
@Composable
fun HeavyDetailShell(onBack: () -> Unit) {
  ShellHeader(onBack)
  Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
    Row(Modifier.height(40.dp), verticalAlignment = Alignment.CenterVertically) {
      Box(Modifier.weight(1f)) { PlaceholderBar(120.dp, 28.dp) }
      ChipBar()
    }
    Row(Modifier.height(28.dp)) {
      repeat(4) { ChipBar() }
    }
    for ((section, labels) in HeavyLabels) {
      Text(section, Modifier.padding(top = 8.dp), color = ShellIndigo, fontSize = 14.sp, fontWeight = FontWeight.Medium)
      for (label in labels) {
        Row(Modifier.fillMaxWidth().height(20.dp), verticalAlignment = Alignment.CenterVertically) {
          Text(label, Modifier.width(112.dp), color = ShellMuted, fontSize = 13.sp)
          PlaceholderBar(140.dp, 14.dp)
        }
      }
    }
    Row(Modifier.fillMaxWidth().height(48.dp).padding(top = 8.dp)) {
      for (label in HeavyActions) ShellAction(label, Modifier.weight(1f))
    }
    Box(Modifier.padding(top = 8.dp)) { PlaceholderBar(160.dp, 14.dp) }
  }
}

/**
 * A large but realistic shell: the order list's loading UI. The header, the two actions, a bar for
 * the count line and 16 skeleton rows of 72 dp (a title and a subtitle bar, an amount and a chip
 * bar), enough to fill the tallest first viewport the design tests (891 dp). Each row would be
 * `shellOnly()` in the product. 139 widgets.
 */
@Composable
fun ListShell(rows: Int = 16) {
  ListFrame()
  Column(Modifier.fillMaxWidth()) {
    repeat(rows) { ListRow() }
  }
}

/** The list's fixed frame: the header, the two actions and the count line (11 widgets). */
@Composable
internal fun ListFrame() {
  Row(Modifier.fillMaxWidth().height(56.dp).background(ShellIndigo), verticalAlignment = Alignment.CenterVertically) {
    Box(Modifier.width(16.dp).height(56.dp))
    Text("Orders", color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Medium, maxLines = 1)
  }
  Row(Modifier.fillMaxWidth().height(48.dp)) {
    ShellAction("Load 20", Modifier.weight(1f))
    ShellAction("Load 1,000", Modifier.weight(1f))
  }
  Box(Modifier.fillMaxWidth().height(24.dp).padding(horizontal = 16.dp)) { PlaceholderBar(140.dp, 14.dp) }
}

/** One skeleton row of 72 dp (8 widgets); `shellOnly()` in the product: the data's rows replace it. */
@Composable
internal fun ListRow() {
  Row(Modifier.fillMaxWidth().height(72.dp).padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
    Column(Modifier.weight(1f)) {
      PlaceholderBar(180.dp, 18.dp)
      Box(Modifier.padding(top = 4.dp)) { PlaceholderBar(120.dp, 14.dp) }
    }
    Column(horizontalAlignment = Alignment.End) {
      PlaceholderBar(64.dp, 16.dp)
      ChipBar()
    }
  }
}

private val DetailLabels = listOf("Customer", "Ship to", "Reference", "Note")

internal val HeavyLabels = listOf(
  "Order" to listOf("Order id", "Title", "Status", "Amount", "Reference", "Placed"),
  "Customer" to listOf("Name", "Account", "Tier", "Since", "Orders", "Note"),
  "Shipping" to listOf("Address", "Method", "Carrier", "Tracking", "Weight", "Packages"),
  "Payment" to listOf("Method", "Subtotal", "Tax", "Discount", "Total", "Invoice"),
)

internal val HeavyActions = listOf("Call", "Email", "Cancel")

@Composable
internal fun PlaceholderBar(width: Dp, height: Dp) {
  Box(Modifier.width(width).height(height).background(Bar, RoundedCornerShape(4.dp)))
}

/** A status chip's placeholder: the chip's size (ThreewayScreens.kt's StatusChip), as a bar. */
@Composable
internal fun ChipBar() {
  Box(Modifier.padding(top = 4.dp).width(56.dp).height(20.dp).background(Bar, RoundedCornerShape(10.dp)))
}

/** The detail header with Back and the loading title ("Loading…": the bind puts the route's title here). */
@Composable
private fun ShellHeader(onBack: () -> Unit) {
  Row(Modifier.fillMaxWidth().height(56.dp).background(ShellIndigo), verticalAlignment = Alignment.CenterVertically) {
    Box(Modifier.width(72.dp).height(56.dp).clickable(onClick = onBack), contentAlignment = Alignment.Center) {
      Text("Back", color = Color.White, fontSize = 16.sp)
    }
    Text("Loading…", color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Medium, maxLines = 1)
  }
}

@Composable
internal fun ShellAction(label: String, modifier: Modifier) {
  Box(
    modifier.height(48.dp).padding(4.dp).background(ShellActionBg, RoundedCornerShape(8.dp)).clickable(onClick = {}),
    contentAlignment = Alignment.Center,
  ) {
    Text(label, color = ShellIndigo, fontSize = 14.sp, fontWeight = FontWeight.Medium)
  }
}
