package @@PACKAGE@@

/**
 * The last good release: the last one whose code loaded from the network, whose files the cache holds. [manifestSha256]: of the
 * manifest bytes it loaded from. [engine]: of the host that loaded it (null: quickjs-2021, every host before NF2). [sequence] and
 * [moduleDigest]: from its own load (ReleaseIdentity.kt; null: none recorded, or none signed).
 */
internal data class LastGoodRecord(
  val manifestUrl: String,
  val manifestSha256: String?,
  val engine: String?,
  val sequence: Long?,
  val moduleDigest: String?,
) {
  /** One line each, the format first and the URL last (all that is left); an empty line: none. */
  fun encode(): String = listOf(FORMAT, sequence?.toString().orEmpty(), manifestSha256.orEmpty(), engine.orEmpty(), moduleDigest.orEmpty(), manifestUrl).joinToString("\n")

  companion object {
    private const val FORMAT = "1"

    /** Null: none, or not in a format this host knows. */
    fun decode(text: String?): LastGoodRecord? {
      val parts = text?.split("\n", limit = 6) ?: return null
      if (parts.size != 6 || parts[0] != FORMAT || parts[5].isEmpty()) return null
      val sequence = if (parts[1].isEmpty()) null else parts[1].toLongOrNull() ?: return null
      return LastGoodRecord(
        manifestUrl = parts[5],
        manifestSha256 = parts[2].ifEmpty { null },
        engine = parts[3].ifEmpty { null },
        sequence = sequence,
        moduleDigest = parts[4].ifEmpty { null },
      )
    }
  }
}

/**
 * Where the last good release is kept, for the key whose cache is [cacheName]: one value under one name, so a process killed at any
 * moment leaves the release that was recorded or the new one, whole. Never a URL with another release's sequence, and never none
 * where there was one (without its sequence the next start would go by the floor alone). The user defaults have no transaction over
 * several names, as Android's preferences have.
 *
 * The URL is also kept under the name that hosts before this record read and write, the only one that released ones know. An app that goes back
 * to such a host starts from the same release. What that host then records is the newer, and shows by another URL there than the record's.
 */
internal class LastGoodRecords(private val store: CrashStore, cacheName: String) {
  private val recordKey = "lastGoodRecord-$cacheName"

  /** A name for each part, as hosts before this record wrote them (released ones the URL only). */
  private val urlKey = "lastGoodManifestUrl-$cacheName"
  private val sha256Key = "lastGoodManifestSha256-$cacheName"
  private val engineKey = "lastGoodEngine-$cacheName"
  private val sequenceKey = "lastGoodSequence-$cacheName"
  private val moduleDigestKey = "lastGoodModuleDigest-$cacheName"

  fun read(): LastGoodRecord? = olderHosts() ?: LastGoodRecord.decode(store.read(recordKey))

  /** What an older host recorded and this one has not: its URL is not the record's, or there is no record. */
  private fun olderHosts(): LastGoodRecord? {
    val url = store.read(urlKey) ?: return null
    if (url == LastGoodRecord.decode(store.read(recordKey))?.manifestUrl) return null
    return LastGoodRecord(url, store.read(sha256Key), store.read(engineKey), store.read(sequenceKey)?.toLongOrNull(), store.read(moduleDigestKey))
  }

  /**
   * The URL's older name goes first and comes back last, so that it never stands beside the record of another release; what only the older
   * names hold becomes the record before that. False: not written through.
   */
  fun write(record: LastGoodRecord): Boolean {
    olderHosts()?.let { if (!store.write(mapOf(recordKey to it.encode()))) return false }
    val older = listOf(sha256Key, engineKey, sequenceKey, moduleDigestKey).map { it to null }
    return store.write(mapOf(urlKey to null, recordKey to record.encode()) + older) && store.write(mapOf(urlKey to record.manifestUrl))
  }
}
