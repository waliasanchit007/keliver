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
package dev.keliver.coil3

/** Coil's `Image`, as far as a guest sees it (docs/COMPOSE_GENERATOR_DESIGN.md §50): its own size, in pixels. The picture stays on the host. */
public class Image internal constructor(
  public val width: Int,
  public val height: Int,
) {
  override fun toString(): String = "Image(${width}x$height)"
}
