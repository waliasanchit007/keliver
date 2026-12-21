/*
 * Copyright (C) 2026 Keliver contributors.
 * Licensed under the Apache License, Version 2.0.
 */
@file:OptIn(KeliverGeneratedApi::class)

package dev.keliver.sample.threeway

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import dev.keliver.compose.animation.core.animateFloatAsState
import dev.keliver.compose.foundation.layout.Box
import dev.keliver.compose.foundation.layout.Column
import dev.keliver.compose.foundation.layout.size
import dev.keliver.compose.ui.Modifier
import dev.keliver.compose.ui.draw.alpha
import dev.keliver.compose.ui.unit.dp
import dev.keliver.compose.wire.KeliverGeneratedApi

/**
 * MS4-20d's "N animated values on the opening screen" rows for the A12 kit (B1Kit.kt, `anim-<kind>-<n>`
 * cases; docs/nf5-b1/README.md, "The A12 kit's sectioned heavy shell and the animated-values arm"). A copy
 * of the guest profile's `OpenValues` (keliver-compose-gatea-profile, ReadLogRows.kt), which is not
 * compiled into this guest: [n] one-widget rows composed in the same pass as the detail. `animated`
 * rows each read one `animateFloatAsState` value for `Modifier.alpha`, as an opening screen's fade-in
 * does; `plain` rows are the control (the same widgets, a constant alpha). The profile's `bypass`
 * kind is not part of this arm.
 */
@Composable
internal fun OpenValues(n: Int, kind: String) {
  when (kind) {
    "plain" -> Column { repeat(n) { Box(Modifier.size(24.dp).alpha(1f)) } }
    else -> Column { repeat(n) { OpenValueRow() } }
  }
}

@Composable
private fun OpenValueRow() {
  val alpha by animateFloatAsState(1f, label = "open")
  Box(Modifier.size(24.dp).alpha(alpha))
}
