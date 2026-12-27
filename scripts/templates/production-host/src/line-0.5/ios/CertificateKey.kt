package @@PACKAGE@@

import okio.ByteString

/**
 * The public key of [certificate] (X.509, DER) as the certificate holds it, its algorithm included (SubjectPublicKeyInfo):
 * what a pin is the SHA-256 of, on Android too. iOS hands out a key only without its algorithm, so it is read here. Null
 * when the bytes are not laid out as a certificate; every length is checked against what is there.
 */
internal fun publicKeyInfo(certificate: ByteString): ByteString? {
  val whole = element(certificate, 0, certificate.size)?.takeIf { it.tag == SEQUENCE } ?: return null
  val signed = element(certificate, whole.content, whole.end)?.takeIf { it.tag == SEQUENCE } ?: return null
  var at = signed.content
  // The version, which a version 1 certificate leaves out.
  element(certificate, at, signed.end)?.let { if (it.tag == VERSION) at = it.end }
  // The serial number, the signature's algorithm, the issuer, the dates and the subject.
  repeat(5) { at = element(certificate, at, signed.end)?.end ?: return null }
  val key = element(certificate, at, signed.end)?.takeIf { it.tag == SEQUENCE } ?: return null
  return certificate.substring(at, key.end)
}

private const val SEQUENCE = 0x30
private const val VERSION = 0xA0

/** One DER element: what it is, where what it holds starts, and where it ends. */
private class Element(val tag: Int, val content: Int, val end: Int)

private fun element(bytes: ByteString, at: Int, limit: Int): Element? {
  if (at + 2 > limit) return null
  val first = bytes[at + 1].toInt() and 0xff
  var content = at + 2
  var length = first
  if (first >= 0x80) {
    val octets = first and 0x7f
    if (octets !in 1..3 || content + octets > limit) return null
    length = 0
    repeat(octets) { length = (length shl 8) or (bytes[content++].toInt() and 0xff) }
  }
  if (length > limit - content) return null
  return Element(bytes[at].toInt() and 0xff, content, content + length)
}
