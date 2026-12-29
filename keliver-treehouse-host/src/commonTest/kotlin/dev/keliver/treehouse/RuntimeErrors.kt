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
 * A stack overflow as the platform reports one, made, not provoked (the stack is never used up): null where the platform has no such
 * error and ends the process instead (Kotlin/Native).
 */
internal expect fun madeStackOverflow(): Throwable?

/** An error of a broken runtime that is not a stack overflow (an internal error of the virtual machine); null where there is none. */
internal expect fun madeBrokenRuntimeError(): Throwable?
