/*
 * The Material 3 overlays group's level, SHIPPED (--overlays): HostFeatures.kt declares it. Pure Kotlin
 * (the generated constants only), so the iOS host's shared source set can read it.
 */
@file:OptIn(ExperimentalKeliverHostFeaturesApi::class)

package @@PACKAGE@@

import dev.keliver.compose.ExperimentalKeliverHostFeaturesApi
import dev.keliver.compose.KeliverHostFeatures
import dev.keliver.compose.material3overlays.composeui.api.ComposeApi

internal fun overlaysLevels(): Set<String> = KeliverHostFeatures.compose(ComposeApi.KEY, ComposeApi.LEVEL)
