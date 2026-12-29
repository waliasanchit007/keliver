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
package dev.keliver.portaldevice.host

import java.net.ConnectException
import java.net.SocketTimeoutException

/** Why the app is not on the screen: [title], what a developer can do about it ([hint]), and the error itself ([detail]). */
internal data class HostProblem(val title: String, val detail: String, val hint: String? = null)

/** A bundle that did not load. */
internal fun loadProblem(failure: Throwable): HostProblem {
  val causes = failure.causes()
  val messages = causes.mapNotNull { it.message }
  // A refusal says more than what wraps it.
  val text = messages.firstOrNull { " refused:" in it } ?: messages.firstOrNull() ?: failure.toString()

  fun refused(check: String) = causes.any { it.message.orEmpty().startsWith("$check refused:") }
  val hint = when {
    refused("compose") && causes.any { "carries no $COMPOSE_METADATA_KEY" in it.message.orEmpty() } ->
      "This host shows Keliver 0.5 apps. If your app is on Keliver 0.4.x, use the device host of tools 0.3.18. " +
        "If it is on 0.5, its build.gradle must apply the plugin dev.keliver.compose-manifest."
    refused("compose") ->
      "Your app uses newer Keliver widgets than this host has. Use the device host of the tools release for your app's Keliver version."
    refused("engine") ->
      "Your app's bundle is compiled for another JavaScript engine. Use the device host of the tools release for your app's Keliver version."
    refused("bridge") ->
      "This ready-made host has none of your app's own native code. Run your own host: docs/DEVICE_HOST.md, section 2."
    causes.any { it is ConnectException || it is SocketTimeoutException } ->
      "Nothing answered. Run ./gradlew serveDevelopmentZipline in your app, then tap Retry. " +
        "The address 10.0.2.2 is your computer as an emulator sees it; a phone does not have it."
    else -> null
  }
  return HostProblem("The app did not load", text, hint)
}

/** Code that threw while it ran, and is no longer running. */
internal fun crashProblem(failure: Throwable): HostProblem =
  HostProblem("The app stopped with an error", failure.toString(), "The whole stack trace is in logcat, under the tag $TAG. Fix it, serve the bundle again, then tap Retry.")

/** The relay at [server] did not say which bundles there are. */
internal fun lookupProblem(failure: Throwable, server: String): HostProblem =
  HostProblem("The bundle lookup failed", failure.message ?: failure.toString(), "Is the relay running? This host asks $server. Tap Retry once it is.")

private fun Throwable.causes(): List<Throwable> = generateSequence(this) { it.cause }.take(8).toList()
