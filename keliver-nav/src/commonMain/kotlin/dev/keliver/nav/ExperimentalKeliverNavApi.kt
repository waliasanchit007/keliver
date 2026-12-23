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
package dev.keliver.nav

/**
 * The one opt-in of an app that prepares screens or retains its back stack: prepared screens
 * ([KeliverNavKind], [KeliverNavKinds], [KeliverNavPrepare], the reveal and the idle gate) and the
 * retained back stack ([KeliverNavRetention], [KeliverNavFrame], [KeliverNavPreparedStack],
 * [KeliverNavRetainedStack], [LaunchedWhileVisible], [keliverNavEntryLifecycle]). Both depend on a host
 * feature and a protocol (`keliver.nav.retainedContainer@2`) that are still being built, and on decisions
 * still open (the idle policy, the reveal, whether retention becomes the default and its depth); members
 * may be added, changed or removed in any release. An app that declares no kind and no retention is not
 * affected: the plain `KeliverNavHost` and `KeliverNavController` carry no marker.
 *
 * Results passed back ([KeliverNavResultKey], [KeliverNavController.popWithResult], [LaunchedOnResult])
 * carry it too: they are not saved today, and restoring the stack after the guest is recreated would need
 * serializable values, which would change the key's shape.
 *
 * It replaces the two markers of the first 0.5 builds (one for kinds, one for retention), which no
 * release contained. The naming rule for markers is in docs/DECISIONS.md (D16).
 */
@RequiresOptIn("Keliver's prepared screens and retained back stack are experimental and may change in any release.")
@Retention(AnnotationRetention.BINARY)
@Target(AnnotationTarget.CLASS, AnnotationTarget.FUNCTION, AnnotationTarget.PROPERTY)
public annotation class ExperimentalKeliverNavApi
