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
package dev.keliver.compose.core

import dev.keliver.schema.Property
import dev.keliver.schema.Widget

/**
 * Where a slot that places a composable puts it (MS4-09, K8): the guest's `decorationBox` composes
 * this where it calls `innerTextField()`, and the host renders the real composable it was given
 * ([slot] names which). Structure only; screens never name it. Tag 504 (extras: 500 up).
 */
@Widget(504)
public data class ExtraSlotPlaceholder(
  @Property(1) val slot: String,
)
