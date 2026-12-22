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
 * Prepared screens: kinds ([KeliverNavKind]), their entries and the frame hooks they need
 * ([KeliverNavKindFrame]), NF5 B2 (docs/nf5-b2/DESIGN.md). They depend on a host feature and a protocol
 * (`keliver.nav.retainedContainer@2`) that are still being built, and on decisions still open (the idle
 * policy, the reveal); members may be added, changed or removed in any release. An app that declares no
 * kind is not affected.
 */
@RequiresOptIn("Keliver's prepared screens are experimental and may change in any release.")
@Retention(AnnotationRetention.BINARY)
@Target(AnnotationTarget.CLASS, AnnotationTarget.FUNCTION, AnnotationTarget.PROPERTY)
public annotation class ExperimentalKeliverNavKindApi
