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
 * Whether [t] says the runtime itself is broken (out of memory, an internal error of the virtual machine): such an error is never
 * taken as a guest's fault and handled, it goes on up. A stack overflow is not one: by the time it is caught the stack has unwound,
 * and what used it up is what a guest sent, so it ends that guest's session as the batches after the first do.
 */
internal expect fun isBrokenRuntime(t: Throwable): Boolean
