/*
 * This app's own components' level (key 100), written only for an app that has app components (MS4-32 slice 3):
 * HostFeatures.kt declares it with the generated groups'. Pure Kotlin (the generated constants only), so the iOS host's
 * shared source set can read it. The level is the app's group's own (keliver-app.lock.json), by the constant, never by number.
 */
@file:OptIn(ExperimentalKeliverHostFeaturesApi::class)

package @@PACKAGE@@

import dev.keliver.compose.ExperimentalKeliverHostFeaturesApi
import dev.keliver.compose.KeliverHostFeatures
import @@APP_COMPOSEUI_PACKAGE@@.api.ComposeApi as AppComponentsApi

internal fun appComponentsLevels(): Set<String> = KeliverHostFeatures.compose(AppComponentsApi.KEY, AppComponentsApi.LEVEL)
