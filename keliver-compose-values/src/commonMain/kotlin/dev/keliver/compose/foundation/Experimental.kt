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
package dev.keliver.compose.foundation

/**
 * As `androidx.compose.foundation.ExperimentalFoundationApi`, so a screen's `@OptIn(ExperimentalFoundationApi::class)` compiles in
 * both copies (Compose's own samples write it). Like [dev.keliver.compose.material3.ExperimentalMaterial3Api] it is the marker only:
 * the guest's declarations do not carry it, so a missing `@OptIn` is never enforced in the guest (decided: the native build of the
 * same source catches it).
 */
@RequiresOptIn("This foundation API is experimental and is likely to change or be removed in the future.")
@Retention(AnnotationRetention.BINARY)
public annotation class ExperimentalFoundationApi
