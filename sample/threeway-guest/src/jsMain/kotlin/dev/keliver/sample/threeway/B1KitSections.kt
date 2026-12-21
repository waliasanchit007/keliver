/*
 * Copyright (C) 2026 Keliver contributors.
 * Licensed under the Apache License, Version 2.0.
 */
package dev.keliver.sample.threeway

import androidx.compose.runtime.Applier
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import dev.keliver.compose.foundation.background
import dev.keliver.compose.foundation.layout.Column
import dev.keliver.compose.foundation.layout.fillMaxSize
import dev.keliver.compose.gatea.compose.ExtraRetainedEntry
import dev.keliver.compose.ui.Modifier
import dev.keliver.compose.ui.graphics.Color
import dev.keliver.nf5.b1.B1Env
import dev.keliver.nf5.b1.B1Wire
import dev.keliver.nf5.b1.LocalSectionHost
import dev.keliver.nf5.b1.Section
import dev.keliver.nf5.b1.SectionHost
import dev.keliver.nf5.b1.SectionSet
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope

/*
 * NF5 B1's A12 kit: the SECTIONED shells (docs/nf5-b1/SECTIONS.md, decision (ii) of docs/nf5-b1/README.md:
 * the heavy and list kinds are prepared in sections of at most 100 ms of guest work per call). Bench code
 * only. A sectioned shell is a chrome plus a [Section] (its own composition) per block of the screen; the
 * host starts the entry (`start`), then makes one `call` per composition (B1Kit.kt), timing each on the
 * Zipline thread: the chrome's call, which registers the sections, then one call per section.
 */

/** What [b1SectionedBody] needs from the kit: the hidden entry's scope and effect dispatcher, and where the section set goes. */
internal class SectionEnv(
  val applier: Applier<*>,
  /** The scope of a new composition's recomposer loop (a bound shell: one with a frame clock of its own each). */
  val loopScope: () -> CoroutineScope,
  val effects: CoroutineDispatcher,
  /** True: prepared (the sections wait for `call`); false: composed fresh, the sections in the chrome's own call. */
  val prepared: Boolean,
  val onSectionSet: (SectionSet) -> Unit,
)

/**
 * The body of a sectioned [shell], or null for one that is not sectioned (the caller composes the
 * ordinary shell or the detail).
 *
 * LIST HOOK: the list kind's sectioned shell is built on another branch (`feat/nf5-b1-list-sections`).
 * It adds its [B1Shell] entries (with `sections` > 0) and one branch here, shaped like the heavy one:
 * `B1Shell.ListS… -> sectionedBody(env, shell) { ListShellSectioned(count = shell.sections) { i, block -> Section(i) { block() } } }`.
 * B1Kit.kt, the host's `call` loop and analyse.sh's `calls` table need no change: they work on any
 * shell whose `prep` answer says `sections` > 0.
 */
internal fun b1SectionedBody(shell: B1Shell, env: SectionEnv): (@Composable () -> Unit)? = when (shell) {
  // The six-section skeleton-only heavy shell (SECTIONS.md "What a section costs": largest call 66 ms on the
  // A12 estimate): the skeleton, the header-amount-chips, the four detail blocks, the actions and the footer.
  B1Shell.HeavyS6, B1Shell.HeavyS2, B1Shell.HeavyS4 -> sectionedBody(env, shell) {
    HeavyDetailShellSectioned(onBack = {}, count = shell.sections) { i, block -> Section(i) { block() } }
  }
  // The bind's shells (B1BoundShells.kt): the same sections, the data filled in at the bind. The bind's A12
  // column of SECTIONS.md's "Bind cost" table (the `bind` stage).
  B1Shell.BoundS2, B1Shell.BoundS4, B1Shell.BoundS6, B1Shell.PlaceS2, B1Shell.PlaceS4, B1Shell.PlaceS6 -> sectionedBody(env, shell) {
    HeavyDetailShellBound(onBack = {}, count = shell.sections) { i, block -> Section(i) { block() } }
  }
  else -> null
}

/**
 * The chrome's body for [shell]: [content] (which places the [Section]s) in the screen's white full-size
 * column, in the epoch's content root, with the section host the [Section]s register with. As the guest
 * profile's `b1sec` run composes it (B1Slices.kt), so the numbers compare.
 */
private fun sectionedBody(env: SectionEnv, shell: B1Shell, content: @Composable () -> Unit): @Composable () -> Unit {
  val set = SectionSet(B1Env(loopScope = env.loopScope, effects = env.effects, sliced = env.prepared), env.applier, prepared = env.prepared)
  env.onSectionSet(set)
  val host = object : SectionHost {
    override val epoch: Int get() = B1BindState.epoch
    override val route: Any = shell.code
    override val sections: SectionSet = set
    override val parkPending: Boolean = false
    override fun parkComposed(who: Any) = Unit
  }
  return {
    CompositionLocalProvider(LocalSectionHost provides host) {
      ExtraRetainedEntry(key = B1Wire.contentEpochKey(host.epoch), hostBack = false, modifier = Fill) {
        Column(Fill.background(Color.White)) { content() }
      }
    }
  }
}

private val Fill = Modifier.fillMaxSize()
