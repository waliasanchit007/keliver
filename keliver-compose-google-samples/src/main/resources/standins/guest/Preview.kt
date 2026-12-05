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
package dev.keliver.compose.ui.tooling.preview

/**
 * MS4-05b stand-in for Compose's `@Preview` in the guest copy (the native copy uses the real one from
 * ui-tooling-preview): the guest API has no generated `@Preview` yet (MS4-07). No behaviour; delete
 * this stand-in when the generated one lands (both declare the same name).
 */
@Repeatable
@Retention(AnnotationRetention.SOURCE)
annotation class Preview(
  val name: String = "",
  val group: String = "",
  val apiLevel: Int = -1,
  val widthDp: Int = -1,
  val heightDp: Int = -1,
  val locale: String = "",
  val fontScale: Float = 1f,
  val showSystemUi: Boolean = false,
  val showBackground: Boolean = false,
  val backgroundColor: Long = 0,
  val uiMode: Int = 0,
  val device: String = "",
  val wallpaper: Int = 0,
)
