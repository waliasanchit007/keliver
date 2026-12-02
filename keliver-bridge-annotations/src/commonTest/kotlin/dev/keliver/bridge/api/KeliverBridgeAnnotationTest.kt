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
package dev.keliver.bridge.api

import kotlin.test.Test

/**
 * Compiles an annotated contract on every target, wasmJs included (MS4-24): the annotations are
 * SOURCE retention, so there is nothing to read back: this is a compile-time check on every
 * target. The test passes when the contract below compiles; the test body asserts nothing.
 */
class KeliverBridgeAnnotationTest {
  @KeliverBridge(name = "ShopActions", version = 2, timeoutSeconds = 10)
  interface ShopActions {
    @BridgeTimeout(seconds = 0)
    suspend fun pickAddress(request: String): String

    fun track(event: String)
  }

  @KeliverBridge
  interface Defaults {
    fun ping(): Int
  }

  @Test fun annotatedContractsCompileOnEveryTarget() {
    // Compilation of the interfaces above is the check.
  }
}
