/*
 * Copyright (C) 2026 Keliver contributors.
 * Licensed under the Apache License, Version 2.0.
 */
package dev.keliver.nav.entry

/**
 * THROWAWAY (spike/bind-gap): the patches, each behind a letter, so one bundle measures them interleaved.
 * `o` the prepared entries go AFTER the window (no slot-table move at a bind or a park);
 * `p` the park's content recomposes one frame after the pop (the back's batch does not wait for it);
 * `r` the reveal's answer adds no group to the main composition (an unconditional SideEffect) and the wire is a derived state;
 * `s` a revealed bind composes and sends the content first; the main composition (the declared state, the answer) follows a frame later;
 * `k`, `m` are the bench app's (build.gradle): the detail reads its own open's number; the kinds object is remembered.
 */
public object NavSpike {
  public var flags: String = ""
  internal val quietAnswers: Boolean get() = 'r' in flags
  internal val contentFirst: Boolean get() = 's' in flags
  internal val order: Boolean get() = 'o' in flags
  internal val latePark: Boolean get() = 'p' in flags
}
