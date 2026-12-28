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
@file:OptIn(ExperimentalCoilApi::class)

package dev.keliver.image

import coil3.annotation.ExperimentalCoilApi
import coil3.network.NetworkClient
import coil3.network.ktor3.asNetworkClient
import io.ktor.client.HttpClient
import io.ktor.client.engine.darwin.Darwin

/** A session that neither sends nor keeps the app's cookies, stored credentials or URL cache (Coil has its own disk cache). */
internal actual fun guestNetworkClient(followRedirects: Boolean): NetworkClient = HttpClient(Darwin) {
  // Ktor's HttpRedirect plugin follows redirects, not the session: the Darwin engine declines each one the session offers
  // (ImageOriginsIosTest checks that a redirect then reaches no second server).
  this.followRedirects = followRedirects
  engine {
    configureSession {
      setHTTPCookieStorage(null)
      setURLCredentialStorage(null)
      setURLCache(null)
    }
  }
}.asNetworkClient()
