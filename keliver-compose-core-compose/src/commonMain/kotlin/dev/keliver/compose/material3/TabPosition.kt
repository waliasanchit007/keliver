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
package dev.keliver.compose.material3

/**
 * Compose's `TabPosition`: where the host measured a tab, which only a custom `indicator` of `TabRow` and `ScrollableTabRow`
 * reads. A guest never has one (the host measures, and a guest's `indicator` lambda is refused at compile time, with the reason,
 * by the deprecated overload that names this type), so the class has no constructor to call: it exists so that overload's
 * signature is Compose's.
 */
public class TabPosition private constructor()
