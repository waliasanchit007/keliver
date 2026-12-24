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
package dev.keliver.compose.wire

import androidx.compose.runtime.Composable

/**
 * MS4-08 (design §5, case 3): the default of a slot whose Compose default the guest cannot write (`DatePicker(title)`,
 * `ModalBottomSheet(dragHandle)`). Compared by identity and never composed: the stub sends "not passed" for it, and the host leaves the
 * argument out of its call, so Compose's own default applies. A screen's `null` and a screen's own slot are the other two cases.
 */
@KeliverGeneratedApi
@Suppress("ktlint")
public val HostDefaultSlot: @Composable () -> Unit = {}
