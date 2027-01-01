/*
 * Copyright (C) 2027 Keliver contributors.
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
@file:OptIn(ExperimentalKeliverHostFeaturesApi::class)

package dev.keliver.org.jetbrains.compose.resources

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import dev.keliver.compose.ExperimentalKeliverHostFeaturesApi
import dev.keliver.compose.KeliverHostFeatures
import dev.keliver.compose.LocalHostFeatures
import dev.keliver.compose.ui.graphics.painter.BundledPicturePainter
import dev.keliver.compose.ui.graphics.painter.Painter
import dev.keliver.compose.ui.graphics.painter.VectorPainter
import dev.keliver.compose.ui.graphics.vector.ImageVector
import dev.keliver.compose.ui.unit.dp
import dev.keliver.compose.wire.KeliverGeneratedApi

/**
 * A picture in the app's `composeResources/drawable`, as `org.jetbrains.compose.resources.DrawableResource`. A screen gets it from the
 * `Res` that the build writes (`Res.drawable.logo`) and never makes one.
 */
@Immutable
public class DrawableResource internal constructor(
  internal val name: String,
  internal val sha256: String,
  internal val widthDp: Float,
  internal val heightDp: Float,
) {
  override fun equals(other: Any?): Boolean = other is DrawableResource &&
    other.name == name && other.sha256 == sha256 && other.widthDp == widthDp && other.heightDp == heightDp

  override fun hashCode(): Int = name.hashCode() * 31 + sha256.hashCode()
  override fun toString(): String = "DrawableResource($name)"

  public companion object {
    /** What the `Res` that `dev.keliver.compose-manifest` writes calls. */
    @KeliverGeneratedApi
    public fun of(name: String, sha256: String, widthDp: Float, heightDp: Float): DrawableResource = DrawableResource(name, sha256, widthDp, heightDp)
  }
}

/**
 * As Compose's: `Image(painterResource(Res.drawable.logo), null)`. The picture comes with the bundle (docs/COMPOSE_GENERATOR_DESIGN.md
 * §61). A host built before 0.5.1 cannot draw it: there its space stays empty, at the same size.
 */
@Composable
public fun painterResource(resource: DrawableResource): Painter {
  val drawn = KeliverHostFeatures.OWN_PICTURES_1 in LocalHostFeatures.current
  return remember(resource, drawn) { if (drawn) resource.picture() else resource.space() }
}

@OptIn(KeliverGeneratedApi::class)
private fun DrawableResource.picture(): Painter = BundledPicturePainter.of(sha256, widthDp, heightDp)

/** An icon with no paths, which every 0.5 host draws as nothing at its size. */
private fun DrawableResource.space(): Painter {
  if (!saidWhy) {
    saidWhy = true
    println("keliver: `painterResource` needs the host feature ${KeliverHostFeatures.OWN_PICTURES_1}, which this host has not declared (a host built with 0.5.1 has it); the bundle's pictures are not drawn, and their space stays empty.")
  }
  return VectorPainter.of(ImageVector.Builder("Picture", widthDp.dp, heightDp.dp, widthDp, heightDp).build())
}

private var saidWhy = false
