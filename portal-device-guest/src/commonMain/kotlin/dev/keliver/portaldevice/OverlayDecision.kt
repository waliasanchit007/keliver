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
package dev.keliver.portaldevice

/**
 * MS4-37: whether the dev overlay shows the live document over the compiled
 * screen. The relay's stamp ([compiled], `COMPILED_VERSION_<screen>`) is a
 * digest of the screen source in `[DIGEST_BASE, 2^31)`; `/devstate` reports the
 * live source's digest. They DIFFER = the bundle was built from other text than
 * the live document's (an old bundle can never hide a newer edit; a bundle
 * built from the same text drops the overlay). A legacy stamp (a small doc
 * version, before the first write-back migrates it) and a relay that reports no
 * digest are compared as before: the overlay shows while the live version is ahead.
 *
 * Known window: a bundle still built with a legacy stamp N, after the stamp was
 * migrated and the relay restarted (a document's version starts at 0 again),
 * shows no overlay until the live version passes N; the continuous dev rebuild
 * closes it. Follow-up (not here): the guest compares ANY active screen with
 * `COMPILED_VERSION_main`.
 */
internal const val DIGEST_BASE: Int = 1 shl 30

internal fun shouldOverlay(liveVersion: Int, liveDigest: Int?, compiled: Int): Boolean =
  if (liveDigest != null && compiled >= DIGEST_BASE) liveDigest != compiled else liveVersion > compiled
