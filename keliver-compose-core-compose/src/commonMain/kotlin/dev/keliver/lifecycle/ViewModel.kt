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
package dev.keliver.lifecycle

import dev.keliver.compose.KeliverErrorStub

private const val VIEW_MODEL: String =
  "Keliver: an Android ViewModel does not exist in a guest. Keep the screen's state in a class of your own, held by remember { ... } or given to " +
    "the screen as a parameter, with rememberCoroutineScope() for its work."

/** `androidx.lifecycle.ViewModel`: named, so `class CartViewModel : ViewModel()` gets the reason and not "unresolved reference". */
@Deprecated(VIEW_MODEL, level = DeprecationLevel.ERROR)
@KeliverErrorStub
public abstract class ViewModel

/** `androidx.lifecycle.viewModelScope` (an extension of `ViewModel` there, which a declaration here cannot name). */
@Deprecated(VIEW_MODEL, level = DeprecationLevel.ERROR)
@KeliverErrorStub
public val viewModelScope: Nothing
  get() = throw UnsupportedOperationException()
