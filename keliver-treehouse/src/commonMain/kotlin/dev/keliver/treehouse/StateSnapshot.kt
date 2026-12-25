/*
 * Copyright (C) 2023 Square, Inc.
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
package dev.keliver.treehouse

import kotlin.jvm.JvmInline
import kotlinx.serialization.Serializable

/**
 * What a guest's UI saves (`rememberSaveable`, keliver-nav's back stack), as the guest wrote it.
 *
 * [content] is **opaque to the host**: the host keeps the text and gives it back to the same bundle, and reads nothing in it. So
 * the guest may save new kinds of values, or write them in another way, without a new host: a bundle's text is only ever read by
 * that bundle.
 *
 * [notSaved] names, in words, the types of the values the guest could not save (a class of the app's own without a `Saver`, or an
 * enum that its build did not register), for the host to report to a developer. Never a value.
 */
@Serializable
public class StateSnapshot(
  public val content: String,
  public val notSaved: List<String> = emptyList(),
) {

  @JvmInline
  @Serializable
  public value class Id(public val value: String?)
}
