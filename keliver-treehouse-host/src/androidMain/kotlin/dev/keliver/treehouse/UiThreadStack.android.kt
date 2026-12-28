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
 * Android has no reliable reading of the main thread's stack from Java. The main thread is the process's first thread, whose
 * stack is the process's stack limit: 8 MB on every Android release (the zygote sets it), documented here rather than read.
 */
internal actual fun uiThreadStackBytes(): Long? = ANDROID_MAIN_THREAD_STACK_BYTES

internal const val ANDROID_MAIN_THREAD_STACK_BYTES: Long = 8L * 1024 * 1024
