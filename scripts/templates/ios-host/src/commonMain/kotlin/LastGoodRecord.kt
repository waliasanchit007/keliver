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
 */
internal class LastGoodRecords(private val store: CrashStore, cacheName: String) {
  private val recordKey = "lastGoodRecord-$cacheName"

  /** A name for each part, as hosts before this record wrote them: read until this host records a release of its own. */
  private val urlKey = "lastGoodManifestUrl-$cacheName"
  private val sha256Key = "lastGoodManifestSha256-$cacheName"
  private val engineKey = "lastGoodEngine-$cacheName"
  private val sequenceKey = "lastGoodSequence-$cacheName"
  private val moduleDigestKey = "lastGoodModuleDigest-$cacheName"

  fun read(): LastGoodRecord? = LastGoodRecord.decode(store.read(recordKey)) ?: store.read(urlKey)?.let { url ->
    LastGoodRecord(url, store.read(sha256Key), store.read(engineKey), store.read(sequenceKey)?.toLongOrNull(), store.read(moduleDigestKey))
  }

  /** The record first; only then the older names go. False: not written through. */
  fun write(record: LastGoodRecord): Boolean {
    val older = listOf(urlKey, sha256Key, engineKey, sequenceKey, moduleDigestKey).map { it to null }
    return store.write(mapOf(recordKey to record.encode()) + older)
  }
}
