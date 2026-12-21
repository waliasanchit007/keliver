/*
 * Copyright (C) 2026 Keliver contributors.
 * Licensed under the Apache License, Version 2.0.
 */
package dev.keliver.sample.threeway

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.keliver.compose.foundation.background
import dev.keliver.compose.foundation.clickable
import dev.keliver.compose.foundation.layout.Box
import dev.keliver.compose.foundation.layout.Column
import dev.keliver.compose.foundation.layout.Row
import dev.keliver.compose.foundation.layout.fillMaxWidth
import dev.keliver.compose.foundation.layout.height
import dev.keliver.compose.foundation.layout.padding
import dev.keliver.compose.foundation.layout.width
import dev.keliver.compose.material3.Text
import dev.keliver.compose.ui.Alignment
import dev.keliver.compose.ui.Modifier
import dev.keliver.compose.ui.graphics.Color
import dev.keliver.compose.ui.text.font.FontWeight
import dev.keliver.compose.ui.unit.Dp
import dev.keliver.compose.ui.unit.dp
import dev.keliver.compose.ui.unit.sp

// NF5 B1, the BIND's cost across a sectioned shell (docs/nf5-b1/SECTIONS.md, "Bind cost"). Bench code.
// The bound shells are the heavy shells of B1Shells.kt with the data filled in place: every value bar
// becomes a Text and the title says "Order <id>". The data is the entry's snapshot state
// ([B1BindState]: what B1Nav's route and epoch are), read at the root of each composition's content
// and passed down as a parameter, so a bind recomposes every composition that shows data (the chrome,
// each section) and nothing else.

/** The entry's route and epoch as snapshot state (the spike's `B1NavEntry.route` and `epoch`). */
object B1BindState {
  var epoch: Int by mutableIntStateOf(1)
  var data: String? by mutableStateOf(null)

  /** Not state: set before the entry is composed (the in-place variant, `pheavy*`). */
  var inPlace: Boolean = false

  fun reset() {
    epoch = 1
    data = null
  }
}

private val ValueColor = Color(0xFF1C1B1F)

@Composable
private fun Val(d: String?, label: String, width: Dp, height: Dp) {
  if (d == null && !B1BindState.inPlace) {
    PlaceholderBar(width, height)
  } else {
    Text(if (d == null) "" else "$d $label", Modifier.width(width).height(height), color = ValueColor, fontSize = 13.sp, maxLines = 1)
  }
}

@Composable
private fun ChipVal(d: String?) {
  if (d == null && !B1BindState.inPlace) {
    ChipBar()
  } else {
    Text(d ?: "", Modifier.padding(top = 4.dp).width(56.dp), color = ShellMuted, fontSize = 12.sp, maxLines = 1)
  }
}

@Composable
private fun HeaderBound(onBack: () -> Unit, d: String?) {
  Row(Modifier.fillMaxWidth().height(56.dp).background(ShellIndigo), verticalAlignment = Alignment.CenterVertically) {
    Box(Modifier.width(72.dp).height(56.dp).clickable(onClick = onBack), contentAlignment = Alignment.Center) {
      Text("Back", color = Color.White, fontSize = 16.sp)
    }
    Text(if (d == null) "Loading…" else "Order $d", color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Medium, maxLines = 1)
  }
}

@Composable
private fun AmountBound(d: String?) {
  Row(Modifier.height(40.dp), verticalAlignment = Alignment.CenterVertically) {
    Box(Modifier.weight(1f)) { Val(d, "total", 120.dp, 28.dp) }
    ChipVal(d)
  }
  Row(Modifier.height(28.dp)) {
    repeat(4) { ChipVal(d) }
  }
}

@Composable
private fun HeavyBlockBound(title: String, labels: List<String>, d: String?) {
  Text(title, Modifier.padding(top = 8.dp), color = ShellIndigo, fontSize = 14.sp, fontWeight = FontWeight.Medium)
  for (label in labels) {
    Row(Modifier.fillMaxWidth().height(20.dp), verticalAlignment = Alignment.CenterVertically) {
      Text(label, Modifier.width(112.dp), color = ShellMuted, fontSize = 13.sp)
      Val(d, label, 140.dp, 14.dp)
    }
  }
}

@Composable
private fun ActionsFooterBound(d: String?) {
  Row(Modifier.fillMaxWidth().height(48.dp).padding(top = 8.dp)) {
    for (label in HeavyActions) ShellAction(label, Modifier.weight(1f))
  }
  Box(Modifier.padding(top = 8.dp)) { Val(d, "updated", 160.dp, 14.dp) }
}

/**
 * The bound heavy shell. [count] 0: one go, everything in this composition ([HeavyDetailShell]'s shape).
 * 2 or 4: the chrome holds the header, amount, chips, actions and footer and reads the data itself; the
 * detail blocks are [count] sections ([HeavyDetailShellSectioned]'s shape). 6: the skeleton, whose
 * chrome holds only the placeholders ([HeavyDetailShellSkeleton]'s shape); the sections read the data.
 * Each section's content reads [B1BindState.data] in its own composition.
 */
@Composable
fun HeavyDetailShellBound(onBack: () -> Unit, count: Int, section: @Composable (Int, @Composable () -> Unit) -> Unit) {
  if (count == 6) {
    Column(Modifier.fillMaxWidth()) {
      section(0) {
        val d = B1BindState.data
        Column(Modifier.fillMaxWidth()) {
          HeaderBound(onBack, d)
          Row(Modifier.height(40.dp).padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f)) { Val(d, "total", 120.dp, 28.dp) }
            ChipVal(d)
          }
          Row(Modifier.height(28.dp).padding(horizontal = 16.dp)) {
            repeat(4) { ChipVal(d) }
          }
        }
      }
      for (block in 0 until HeavyLabels.size) {
        section(1 + block) {
          val d = B1BindState.data
          Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
            val (title, labels) = HeavyLabels[block]
            HeavyBlockBound(title, labels, d)
          }
        }
      }
      section(5) {
        val d = B1BindState.data
        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) { ActionsFooterBound(d) }
      }
    }
    return
  }
  val d = B1BindState.data
  HeaderBound(onBack, d)
  Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
    AmountBound(d)
    if (count == 0) {
      for ((title, labels) in HeavyLabels) HeavyBlockBound(title, labels, d)
    } else {
      val per = HeavyLabels.size / count
      for (block in 0 until count) {
        section(block) {
          val dd = B1BindState.data
          Column(Modifier.fillMaxWidth()) {
            for ((title, labels) in HeavyLabels.subList(block * per, (block + 1) * per)) HeavyBlockBound(title, labels, dd)
          }
        }
      }
    }
    ActionsFooterBound(d)
  }
}
