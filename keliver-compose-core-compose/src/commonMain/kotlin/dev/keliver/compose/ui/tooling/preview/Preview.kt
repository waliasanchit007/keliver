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

import dev.keliver.android.content.res.Configuration
import kotlin.reflect.KClass

/**
 * As `androidx.compose.ui.tooling.preview.Preview`, so a screen file's previews compile in the guest. The annotation only: Android
 * Studio does not preview a guest's composables (the portal's editor does, docs/PORTAL_USAGE.md).
 */
@MustBeDocumented
@Retention(AnnotationRetention.BINARY)
@Target(AnnotationTarget.ANNOTATION_CLASS, AnnotationTarget.FUNCTION)
@Repeatable
public annotation class Preview(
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
  val wallpaper: Int = -1,
)

/** As `androidx.compose.ui.tooling.preview.PreviewLightDark`: a light and a dark preview of one function. */
@MustBeDocumented
@Retention(AnnotationRetention.BINARY)
@Target(AnnotationTarget.ANNOTATION_CLASS, AnnotationTarget.FUNCTION)
@Preview(name = "Light")
@Preview(name = "Dark", uiMode = Configuration.UI_MODE_NIGHT_YES or Configuration.UI_MODE_TYPE_NORMAL)
public annotation class PreviewLightDark

/** As `androidx.compose.ui.tooling.preview.PreviewParameter`: the values a preview's parameter is shown with. Nothing reads them in the guest. */
@MustBeDocumented
@Retention(AnnotationRetention.BINARY)
@Target(AnnotationTarget.VALUE_PARAMETER)
public annotation class PreviewParameter(
  val provider: KClass<out PreviewParameterProvider<*>>,
  val limit: Int = Int.MAX_VALUE,
)

/** As `androidx.compose.ui.tooling.preview.PreviewParameterProvider`. */
public interface PreviewParameterProvider<T> {
  public val values: Sequence<T>

  public val count: Int get() = values.count()

  public fun getDisplayName(index: Int): String? = null
}
