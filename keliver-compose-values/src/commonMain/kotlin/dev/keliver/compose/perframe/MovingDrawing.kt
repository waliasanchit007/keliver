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
@file:OptIn(KeliverGeneratedApi::class)

package dev.keliver.compose.perframe

import dev.keliver.compose.animation.core.AnimationMismatches
import dev.keliver.compose.animation.core.ReadHandle
import dev.keliver.compose.wire.KeliverGeneratedApi

/** Runs the recordings of one drawing at [place] (`Canvas { … }`, as a message names it), and knows which animated values they read. */
@KeliverGeneratedApi
public class MovingDrawing(private val place: String) {
  /**
   * Runs [record] at rest: an animated value gives its target, as ever, and a gesture's field stays an ordinary read. In a debug build
   * ([debug]) each animated value read is reported once: the drawing shows its target at once, where Compose moves.
   */
  public fun <R> still(debug: Boolean, record: () -> R): R {
    val run = ProbeRun().apply { remoteLive = true }
    val result = probing(run, record)
    if (debug) {
      for (read in run.discovered.keys) AnimationMismatches.report("`$place` reads ${named(read)}. $JUMPS $INSTEAD")
    }
    return result
  }
}

private const val JUMPS =
  "On this host a drawing does not follow an animation: it jumps to the target, where Compose moves."

private const val INSTEAD =
  "Move or fade the whole drawing with `Modifier.graphicsLayer { … }`, which does follow it, or draw from an `Animatable` run in a " +
    "LaunchedEffect (one new recording crosses for each frame)."

/** Runs [block] with [run] answering the reads of values the host moves. */
internal inline fun <R> probing(run: ProbeRun, block: () -> R): R {
  val previous = PerFrameProbes.current
  PerFrameProbes.current = run
  try {
    return block()
  } finally {
    PerFrameProbes.current = previous
  }
}

/** A value the host moves, as a message names it: by the call that made it and its label. */
internal fun named(read: Any): String {
  if (read !is ReadHandle<*>) return "the host's per-frame field `${(read as RemoteRead).field.name}`"
  val type = read.kind.removePrefix("animate").removeSuffix("AsState")
  val call = when {
    read.ref.infiniteTo != null -> "rememberInfiniteTransition().animate$type"
    read.ref.transition != 0 -> "updateTransition().animate$type"
    else -> read.kind
  }
  return read.ref.label?.let { "the animated value '$it' ($call)" } ?: "an animated value ($call; give it a `label` to tell it apart)"
}
