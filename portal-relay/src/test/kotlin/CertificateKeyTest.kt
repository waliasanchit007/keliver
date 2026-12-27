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
import hostline_0_5.publicKeyInfo
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import okhttp3.CertificatePinner
import okhttp3.tls.HeldCertificate
import okio.ByteString.Companion.toByteString

/** The iOS host reads a certificate's public key itself (line-0.5/ios/CertificateKey.kt): its pins are the ones OkHttp has on Android. */
class CertificateKeyTest {
  private val certificates = listOf(
    HeldCertificate.Builder().ecdsa256().addSubjectAlternativeName("bundles.example.com").build(),
    HeldCertificate.Builder().rsa2048().commonName("a longer name than most, for a longer certificate").certificateAuthority(0).build(),
  ).map { it.certificate }

  @Test
  fun aPinIsTheSameOnBothPlatforms() {
    for (certificate in certificates) {
      val key = publicKeyInfo(certificate.encoded.toByteString())!!
      assertEquals(certificate.publicKey.encoded.toByteString(), key)
      assertEquals(CertificatePinner.pin(certificate), "sha256/${key.sha256().base64()}")
    }
  }

  @Test
  fun bytesThatAreNoCertificateHaveNoKey() {
    val whole = certificates.first().encoded.toByteString()
    for (length in 0 until whole.size) assertNull(publicKeyInfo(whole.substring(0, length)), "cut at $length")
    assertNull(publicKeyInfo(ByteArray(64) { -1 }.toByteString()))
  }
}
