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
import java.io.File

/**
 * W8: makes the NEXT signing key of a rotation (`keliver-publish
 * --new-signing-key <dir>`, docs/KEY_ROTATION.md): `<dir>/ed25519.priv`
 * (owner-only, created with O_EXCL) and `<dir>/ed25519.pub`, in the store's
 * format (raw 32-byte keys as hex, no newline), with the directory checks of
 * the store's own keys ([generateKeyPairIn]). Returns the public key's hex; the
 * private key is never returned, printed or logged.
 */
internal fun writeNewSigningKey(dir: File): String {
  generateKeyPairIn(dir)
  return File(dir, PUBLIC_KEY_FILE).readText().trim()
}
