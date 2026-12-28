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

import dev.keliver.protocol.host.TreeWeights

/**
 * The size in bytes of the stack of the thread that draws the guest's widgets (the main thread), or null where it cannot be read
 * reliably. iOS reads the main thread's; Android answers the main thread's documented size (the process's 8 MB stack limit);
 * the JVM answers null (a desktop UI thread has the JVM's default thread stack, which an app may change, about 1 MB).
 */
internal expect fun uiThreadStackBytes(): Long?

/** The default `TreehouseApp.Spec.maxTreeWeight`: what the UI thread's stack holds ([TreeWeights.forStackBytes]). */
internal fun defaultMaxTreeWeight(): Int = TreeWeights.forStackBytes(uiThreadStackBytes())
