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
 * The size in bytes of the calling thread's stack when it is the thread that draws the guest's widgets (the main thread), or null:
 * called on another thread, or where the size cannot be read reliably. iOS reads it (`pthread_get_stacksize_np`); Android answers
 * the main thread's size (the process's 8 MB stack limit) on the main thread only; the JVM answers null.
 */
internal expect fun uiThreadStackBytes(): Long?
