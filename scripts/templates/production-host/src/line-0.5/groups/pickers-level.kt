/*
 * The Material 3 pickers group's level, SHIPPED (--pickers): HostFeatures.kt declares it. Pure Kotlin
 * (the generated constants only), so the iOS host's shared source set can read it.
 */
@file:OptIn(ExperimentalKeliverHostFeaturesApi::class)

package @@PACKAGE@@

import dev.keliver.compose.ExperimentalKeliverHostFeaturesApi
import dev.keliver.compose.KeliverHostFeatures
import dev.keliver.compose.material3pickers.composeui.api.ComposeApi

internal fun pickersLevels(): Set<String> = KeliverHostFeatures.compose(ComposeApi.KEY, ComposeApi.LEVEL)
