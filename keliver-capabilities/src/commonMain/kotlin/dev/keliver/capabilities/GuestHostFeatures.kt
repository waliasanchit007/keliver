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
package dev.keliver.capabilities

/** Keliver's own wiring between its guest libraries; an app has no use for it. */
@RequiresOptIn("Keliver's own wiring between its guest libraries.")
@Retention(AnnotationRetention.BINARY)
public annotation class InternalKeliverGuestApi

/**
 * How a guest library outside the composition (keliver-http) reads the host's optional features, which screens read
 * from `LocalHostFeatures`. A guest is one JS engine with one host, so there is one source.
 */
@InternalKeliverGuestApi
public object GuestHostFeatures {
  /**
   * Set by the guest's `StandardAppLifecycle`. Null where there is none (a unit test with a fake service); it returns
   * null while the host has not started the app yet.
   */
  public var source: (() -> Set<String>?)? = null
}
