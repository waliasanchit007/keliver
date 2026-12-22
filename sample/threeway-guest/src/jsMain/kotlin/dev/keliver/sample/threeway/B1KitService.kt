/*
 * Copyright (C) 2026 Keliver contributors.
 * Licensed under the Apache License, Version 2.0.
 */
package dev.keliver.sample.threeway

/**
 * The kit's guest service ([ThreewayB1]): the host's commands to [B1KitStack]. A file of its own so the guest
 * profile can compile B1Kit.kt (for its device-free test of the kit's commands) without the Zipline service.
 */
internal object B1KitService : ThreewayB1 {
  override fun b1(command: String): String = B1KitStack.command(command)
}
