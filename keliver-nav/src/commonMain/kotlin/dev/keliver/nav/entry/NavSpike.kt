/*
 * Copyright (C) 2026 Keliver contributors.
 * Licensed under the Apache License, Version 2.0.
 */
package dev.keliver.nav.entry

/**
 * THROWAWAY (spike/bind-gap): the patches, each behind a letter, so one bundle measures them interleaved.
 * `o` the prepared entries go AFTER the window (no slot-table move at a bind or a park);
 * `p` the park's content recomposes one frame after the pop (the back's batch does not wait for it);
 * `l` the entry's locals keep their object while what they provide is unchanged.
 */
public object NavSpike {
  public var flags: String = ""
  internal val order: Boolean get() = 'o' in flags
  internal val latePark: Boolean get() = 'p' in flags
}
