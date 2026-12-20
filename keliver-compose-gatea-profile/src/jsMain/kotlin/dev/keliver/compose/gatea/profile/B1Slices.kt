/*
 * Copyright (C) 2026 Keliver contributors.
 * Licensed under the Apache License, Version 2.0.
 */
package dev.keliver.compose.gatea.profile

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.currentComposer
import androidx.compose.runtime.currentCompositionLocalContext
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import dev.keliver.compose.BackHandler
import dev.keliver.compose.foundation.background
import dev.keliver.compose.foundation.layout.Column
import dev.keliver.compose.foundation.layout.fillMaxSize
import dev.keliver.compose.gatea.compose.ExtraRetained
import dev.keliver.compose.gatea.compose.ExtraRetainedEntry
import dev.keliver.compose.ui.Modifier
import dev.keliver.compose.ui.graphics.Color
import dev.keliver.nf5.b1.EntryComposition
import dev.keliver.nf5.b1.SubcomposedEntry
import dev.keliver.sample.threeway.B1Shell
import dev.keliver.sample.threeway.ThreewayStack
import dev.keliver.sample.threeway.b1ShellContent
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope

/**
 * NF5 B1's slice measurement (docs/nf5-b1/README.md): the three-way app on a stack that composes a
 * detail HIDDEN in its own sub-composition (NF5 B1's [EntryComposition], the guest code of the spike,
 * src/b1Guest in keliver-compose-gatea-composeui), either in one go ([sliced] false: what a Prepared
 * entry costs unpaused) or as a pausable composition the driver resumes one slice per step, so the
 * JVM harness times each slice on its own clock (QuickJS's `Date.now` steps in milliseconds).
 * Measurement only: the shown screens are plain entries; nothing here is (B)'s design.
 */
internal class B1SliceStack(
  private val scope: CoroutineScope,
  private val effects: CoroutineDispatcher,
) : ThreewayStack {
  /** The item whose detail is composed hidden; null: none. */
  var target: Any? by mutableStateOf(null)

  /** Whether the hidden detail is composed in slices ([slice]) or at once. */
  var sliced = true

  /** What is composed hidden: the detail for [target] ([B1Shell.Full]) or a loading shell (B1Shells.kt). */
  var shell: B1Shell = B1Shell.Full

  /** The speed spike's variant of [shell] (B1Variants.kt: `v-spacer-size…`), or null for the sample's shell. */
  var variant: String? = null

  var entry: EntryComposition? = null
    private set

  @Composable
  override fun Show(keys: List<Any>, next: Any?, onBack: () -> Unit, content: @Composable (Any) -> Unit) {
    BackHandler(enabled = keys.size > 1) { onBack() }
    ExtraRetained(backHandled = 0, onBack = {}, modifier = Fill) {
      for (k in keys) {
        key(k) {
          ExtraRetainedEntry(key = "shown", hostBack = false, modifier = Fill) { content(k) }
        }
      }
      val t = target
      if (t != null) key(SLOT) { Hidden(t, content) }
    }
  }

  @Composable
  private fun Hidden(item: Any, content: @Composable (Any) -> Unit) {
    val applier = currentComposer.applier
    val locals = currentCompositionLocalContext
    val node = remember { arrayOfNulls<Any>(1) }
    SubcomposedEntry(key = "b1|P|1|detail", hostBack = false, modifier = Fill, onNode = { node[0] = it })
    SideEffect {
      if (entry == null) {
        val e = EntryComposition(applier, node[0]!!, scope, effects)
        entry = e
        // A shell is composed in the screen's own wrapper (ThreewayApp's white full-size column).
        val shellBody = variant?.let { b1VariantContent(shell, it) } ?: b1ShellContent(shell)
        val body: @Composable () -> Unit = if (shellBody == null) {
          { content(item) }
        } else {
          { Column(Fill.background(Color.White)) { shellBody() } }
        }
        if (sliced) e.startPaused({ locals }, body) else e.setContentNow({ locals }, body)
      }
    }
    DisposableEffect(Unit) {
      onDispose {
        entry?.dispose()
        entry = null
      }
    }
  }

  @Composable
  override fun rowPress(key: Any): Modifier = Modifier

  private companion object {
    const val SLOT = "b1-hidden-detail"
    val Fill = Modifier.fillMaxSize()
  }
}
