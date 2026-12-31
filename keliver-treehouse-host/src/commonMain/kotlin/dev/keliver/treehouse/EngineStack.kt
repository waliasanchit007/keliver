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
package dev.keliver.treehouse

/**
 * How much stack the engine may use on the calling thread, or null for Zipline's own limit (6 MiB, for a thread of
 * [ZIPLINE_THREAD_STACK_SIZE]). Only a debug build on iOS needs more: Kotlin/Native does not optimize the engine's C code there,
 * and one JavaScript call takes about 25 KiB of stack, where a release build takes less than 1 KiB. With 6 MiB a guest could go
 * only about 230 calls deep, which an ordinary screen reaches.
 */
internal expect fun engineStackBytes(): Long?
