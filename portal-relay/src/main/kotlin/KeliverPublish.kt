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
import java.nio.file.Files
import kotlin.system.exitProcess
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * `keliver-publish`: the relay's publish without the relay, for CI and for a
 * static or CDN bundle server (W3, docs/DELIVERY_PLAN.md).
 *
 *   keliver-publish [app-dir] --out <dir> --public-key-file <file> [--channel stable] [--skip-build] [--init]
 *   keliver-publish [app-dir] --inspect
 *   keliver-publish [app-dir] --out <dir> --public-key-file <file> --republish <version> --expect-sequence <n> [--channel <name>]
 *   keliver-publish [app-dir] --out <dir> --public-key-file <file> --promote <sequence> --channel <name>
 *   keliver-publish [app-dir] --out <dir> --set-rollout <sequence> --rollout <percent> [--channel <name>]
 *
 * `<dir>` must hold the LIVE `bundles/index.json` and `bundles/v<N>/` (download
 * them from the bundle server first): the next version and sequence come from
 * them. Without an index it refuses, unless `--init` says this is the first
 * publish ever.
 *
 * Runs the app's `publishTask` (keliver.portal.json), refuses output that is not
 * signed with the app's key or is incomplete, and writes `<out>/bundles/v<N>/`
 * plus `<out>/bundles/index.json`. The tools bundle's `bin/keliver-publish`
 * wrapper starts this; it supplies the public key from the app's store when
 * none is given. Only the PUBLIC key is read here. The compile task signs, with
 * the key its signing block finds (KELIVER_SIGNING_KEY_FILE in CI).
 *
 * `--skip-build --sign` is the one that reads the private key here (KELIVER_SIGNING_KEY_FILE): it
 * signs a copy of the UNSIGNED output a build without the key left, then publishes it. So the job
 * with the key runs neither Gradle nor the app's code (ManifestSigning.kt; docs/KEY_ROTATION.md,
 * "Signing outside the build"). It signs only the output whose manifest has the
 * `--approved-manifest` sha256. `--inspect` prints that sha256 with everything the signature will
 * cover, for the person who approves it; it needs no key and no `--out`, and changes nothing.
 *
 * `--republish <version> --expect-sequence <n>` is a rollback (W4.3): hosts refuse a sequence below
 * the highest they have run, so older code goes out again as a NEW sequence.
 * No signature covers a version, so the person names the sequence that release was published as;
 * without it the command prints what v<version> holds and exits 2.
 * v<version>'s modules are copied unchanged, the app's `keliverResign` task
 * (from the same signing block, holding the same key) signs the copy for the
 * next sequence, and it is published as a new `v<N>/` with the original's
 * capabilities and channel (or `--channel`). Nothing is compiled.
 *
 * Engines (NF2): with `engineTargets` in keliver.portal.json, each release is built once more per
 * engine (each target's task, signed for the same sequence) and published as one `v<N>/` and index
 * entry per engine, at one sequence; each signed manifest names its engine, and so does its entry,
 * so a host only ever takes the bundle its engine loads. `--republish` and `--promote` carry every
 * engine's bundle of the release along.
 *
 * `--promote <sequence> --channel <name>` (W4.4) offers an already published
 * bundle on another channel: a second index entry for the same `v<N>/`. Nothing
 * is built or signed; only the public key is needed. The signed manifest names the
 * channels a bundle is for (`keliver.channel`: its `--channel`), which hosts hold it
 * to, so a promotion to another one needs the bundle signed for it from the start:
 * `--channel beta --signed-channels beta,stable`. Without that,
 * `--republish <version> --expect-sequence <n> --channel stable` signs the same code for stable.
 *
 * Constraints (W4.5) on the entry a publish, republish or promotion writes:
 * `--rollout <percent>` (a staged rollout), `--min-host-version <n>` and
 * `--max-host-version <n>` (the host build's integer version). `--set-rollout
 * <sequence> --rollout <percent>` changes an entry's rollout afterwards: raise
 * it, or 0 to halt (hosts that ran it keep it). It needs no key.
 *
 * `--set-start-policy <network-first|parallel|cache-first|default> [--channel <name>]` sets the
 * release owner's override of how hosts on that channel (default stable) start, from their next
 * start (docs/DEVICE_HOST.md, "Start policy"); `default` removes it. Only the index changes; no key.
 *
 * Exit status:
 * - 0 published;
 * - 2 usage;
 * - 3 the build (or, for --republish, the re-sign) failed (nothing published);
 * - 4 refused: nothing written, except that losing the lock race to another
 *   publish may have created `bundles/.publish.lock`;
 * - 5 an I/O error while writing: the index is unchanged or complete, never
 *   half-written, but a `v<N>/` that no entry names may be left. It is never
 *   served as current, and its number is never reused.
 * An unexpected error exits 1 with a stack trace.
 *
 * Key rotation (W8, docs/KEY_ROTATION.md): the public key file may list two
 * keys, one per line (this app's key, then the next one). A publish is refused
 * when the bundle shares no signing key with the newest published bundle,
 * unless `--accept-key-change`. `--new-signing-key <dir>` makes the next key
 * pair (`<dir>/ed25519.priv`, owner-only, and `ed25519.pub`) and prints only
 * the public half.
 */
object KeliverPublish {
  private const val USAGE =
    "usage: keliver-publish [app-dir] --out <dir> (--public-key-file <file> | KELIVER_PUBLIC_KEY_HEX) " +
      "[--channel stable] [--signed-channels <names>] [--skip-build [--sign --approved-manifest <sha256>]] [--init] " +
      "[--republish <version> --expect-sequence <n> | --promote <sequence> --channel <name>] " +
      "[--rollout <percent>] [--min-host-version <n>] [--max-host-version <n>] [--accept-key-change] | " +
      "--set-rollout <sequence> --rollout <percent> | --set-start-policy <network-first|parallel|cache-first|default> [--channel <name>] | " +
      "[app-dir] --inspect | --new-signing-key <dir>"

  @JvmStatic
  fun main(args: Array<String>) {
    exitProcess(run(args.toList(), System.getenv("KELIVER_PUBLIC_KEY_HEX"), signingKeyFileEnv = System.getenv("KELIVER_SIGNING_KEY_FILE")))
  }

  internal fun run(
    args: List<String>,
    publicKeyHexEnv: String?,
    // What runs in place of the app's Gradle (a test's); null: Gradle.
    resign: ((repoDir: File, dir: File, sequence: Long) -> Int)? = null,
    // Read for --sign only.
    signingKeyFileEnv: String? = null,
    build: ((repoDir: File, task: String, sequence: Long) -> Int)? = null,
  ): Int {
    var app: String? = null
    var out: String? = null
    var keyFile: String? = null
    var channel: String? = null
    var signedChannels: List<String>? = null
    var republish: Int? = null
    var expectSequence: Long? = null
    var approvedManifests: List<String>? = null
    var inspect = false
    var promote: Long? = null
    var setRollout: Long? = null
    var setStartPolicy: String? = null
    var rollout: Int? = null
    var minHostVersion: Long? = null
    var maxHostVersion: Long? = null
    var skipBuild = false
    var sign = false
    var init = false
    var acceptKeyChange = false
    var newSigningKey: String? = null
    val it = args.iterator()
    while (it.hasNext()) {
      when (val a = it.next()) {
        "--out" -> out = it.nextOrNull() ?: return usage("--out needs a directory")
        "--public-key-file" -> keyFile = it.nextOrNull() ?: return usage("--public-key-file needs a file")
        "--channel" -> channel = it.nextOrNull() ?: return usage("--channel needs a name")
        "--signed-channels" -> signedChannels = it.nextOrNull()?.let(::parseSignedChannels)
          ?: return usage("--signed-channels needs channel names, comma-separated (beta,stable)")
        "--republish" -> republish = it.nextOrNull()?.removePrefix("v")?.takeIf { v -> v.matches(Regex("[1-9][0-9]{0,8}")) }?.toInt()
          ?: return usage("--republish needs a published version number (v<N>'s N)")
        "--expect-sequence" -> expectSequence = it.nextOrNull()?.takeIf { v -> v.matches(Regex("[1-9][0-9]{0,17}")) }?.toLong()
          ?: return usage("--expect-sequence needs the sequence that version was published as")
        "--approved-manifest" -> approvedManifests = it.nextOrNull()?.lowercase()?.split(',')?.takeIf { l -> l.all { h -> h.matches(Regex("[0-9a-f]{64}")) } }
          ?: return usage("--approved-manifest needs the sha256 --inspect printed (comma-separated when there is one per engine)")
        "--inspect" -> inspect = true
        "--promote" -> promote = it.nextOrNull()?.takeIf { v -> v.matches(Regex("[1-9][0-9]{0,17}")) }?.toLong()
          ?: return usage("--promote needs a published sequence number")
        "--set-rollout" -> setRollout = it.nextOrNull()?.takeIf { v -> v.matches(Regex("[1-9][0-9]{0,17}")) }?.toLong()
          ?: return usage("--set-rollout needs a published sequence number")
        "--rollout" -> rollout = it.nextOrNull()?.takeIf { v -> v.matches(Regex("[0-9]{1,3}")) }?.toInt()?.takeIf { v -> v in 0..100 }
          ?: return usage("--rollout needs a percentage, 0 to 100")
        "--min-host-version" -> minHostVersion = it.nextOrNull()?.takeIf { v -> v.matches(Regex("[0-9]{1,15}")) }?.toLong()
          ?: return usage("--min-host-version needs a non-negative integer (the host build's version)")
        "--max-host-version" -> maxHostVersion = it.nextOrNull()?.takeIf { v -> v.matches(Regex("[0-9]{1,15}")) }?.toLong()
          ?: return usage("--max-host-version needs a non-negative integer (the host build's version)")
        "--set-start-policy" -> setStartPolicy = it.nextOrNull()?.takeIf { p -> p in START_POLICIES || p == "default" }
          ?: return usage("--set-start-policy needs ${START_POLICIES.joinToString(", ")} or default")
        "--skip-build" -> skipBuild = true
        "--sign" -> sign = true
        "--accept-key-change" -> acceptKeyChange = true
        "--new-signing-key" -> newSigningKey = it.nextOrNull()?.takeIf { d -> d.isNotBlank() } ?: return usage("--new-signing-key needs a directory")
        "--init" -> init = true
        "-h", "--help" -> {
          println(USAGE)
          return 0
        }
        else -> if (a.startsWith("-") || app != null) return usage("unexpected argument: $a") else app = a
      }
    }
    if (newSigningKey != null) {
      if (args.size != 2) return usage("--new-signing-key <dir> takes nothing else")
      val publicHex = runCatching { writeNewSigningKey(File(newSigningKey)) }.getOrElse { return refuse(it.message ?: "could not write the key") }
      println("keliver-publish: a new signing key is in $newSigningKey: ${PRIVATE_KEY_FILE} (owner-only; never print it) and ${PUBLIC_KEY_FILE}")
      println("keliver-publish: its public key, ${keySignatureName(publicHex)}: $publicHex")
      println("keliver-publish: for a host you have not released yet, scaffold it with --production-key $newSigningKey/$PUBLIC_KEY_FILE")
      println("keliver-publish: to rotate a released app's key, add that public key as the SECOND line of your hosts' key (docs/KEY_ROTATION.md)")
      return 0
    }
    val repoDir = File(app ?: ".").absoluteFile.normalize()
    if (inspect) {
      if (args.size != (if (app == null) 1 else 2)) return usage("--inspect [app-dir] takes nothing else: it only reads the finished build's output")
      if (!repoDir.isDirectory) return usage("no such app directory: $repoDir")
      val config = runCatching { loadPortalConfig(repoDir) }.getOrElse { e ->
        return refuse("could not read ${File(repoDir, "keliver.portal.json")}: ${e.message}")
      }
      return runInspect(releaseTargets(config).map { (task, output) -> task to File(repoDir, output) })
    }
    if (out.isNullOrBlank()) return usage("--out is required (a directory; it is never the current one by default)")
    if (keyFile != null && keyFile.isBlank()) return usage("--public-key-file needs a file")
    if (!repoDir.isDirectory) return usage("no such app directory: $repoDir")
    if (sign && (!skipBuild || republish != null || promote != null || setRollout != null || setStartPolicy != null)) {
      return usage("--sign signs the output of a finished build: it needs --skip-build, and goes with a plain publish only")
    }
    if (sign && signingKeyFileEnv.isNullOrBlank()) {
      return usage("--sign needs KELIVER_SIGNING_KEY_FILE, naming a file that holds the private key (never print it)")
    }
    if (sign && approvedManifests == null) {
      return usage("--sign needs --approved-manifest <sha256>, the manifest that was looked at: --inspect prints it with what the build made (docs/KEY_ROTATION.md, \"Signing outside the build\")")
    }
    if (approvedManifests != null && !sign) return usage("--approved-manifest goes with --sign: nothing else signs a finished output")
    if (expectSequence != null && republish == null) return usage("--expect-sequence goes with --republish: it is the sequence that version was published as")
    if (republish != null && (init || skipBuild)) {
      return usage("--republish re-signs a bundle already in the live index: it takes neither --init nor --skip-build")
    }
    if (promote != null && (init || skipBuild || republish != null || channel == null)) {
      return usage("--promote <sequence> needs --channel <name>, and takes no --init, --skip-build or --republish")
    }
    if (signedChannels != null && (promote != null || setRollout != null || setStartPolicy != null)) {
      return usage("--signed-channels goes with a publish or --republish: nothing else signs a bundle")
    }
    if (signedChannels != null && republish == null && (channel ?: DEFAULT_CHANNEL) !in signedChannels) {
      return usage("--signed-channels must name the channel it is published on (${channel ?: DEFAULT_CHANNEL})")
    }
    val constraints = Constraints(rollout, minHostVersion, maxHostVersion)
    constraints.problem?.let { return usage(it) }
    if (setRollout != null) {
      if (rollout == null || init || skipBuild || republish != null || promote != null || minHostVersion != null || maxHostVersion != null) {
        return usage("--set-rollout <sequence> needs --rollout <percent> (and --channel when the sequence is on several), and nothing else")
      }
      return runSetRollout(File(out), setRollout, rollout, channel)
    }
    if (setStartPolicy != null) {
      if (rollout != null || init || skipBuild || republish != null || promote != null || minHostVersion != null || maxHostVersion != null) {
        return usage("--set-start-policy <policy> takes --channel <name> (default stable), and nothing else")
      }
      return runSetStartPolicy(File(out), setStartPolicy.takeUnless { p -> p == "default" }, channel ?: DEFAULT_CHANNEL)
    }
    val publicKeyHex = when {
      keyFile != null -> runCatching { File(keyFile).readText().trim() }.getOrElse {
        return refuse("could not read the public key file $keyFile: ${it.message}")
      }
      !publicKeyHexEnv.isNullOrBlank() -> publicKeyHexEnv.trim()
      else -> return usage("no public key: pass --public-key-file, or set KELIVER_PUBLIC_KEY_HEX")
    }
    val config = runCatching { loadPortalConfig(repoDir) }.getOrElse {
      return refuse("could not read ${File(repoDir, "keliver.portal.json")}: ${it.message}")
    }

    if (promote != null) return runPromote(File(out), promote, channel!!, publicKeyHex, constraints)
    if (republish != null && expectSequence == null) return showBeforeRepublish(File(out), republish, publicKeyHex)
    if (republish != null) return runRepublish(repoDir, File(out), republish, expectSequence!!, publicKeyHex, channel, constraints, resign, acceptKeyChange, signedChannels)

    // Checked again under the lock; this only spares a build that could not be published.
    if (!init && !File(File(out, "bundles"), INDEX_FILE).exists()) {
      return refuse(
        "there is no ${File(File(out, "bundles"), INDEX_FILE)}. Download the served bundles/index.json and " +
          "every bundles/v<N>/ into $out first: the next version and sequence come from them, and publishing " +
          "into an empty directory would start again at v1 and overwrite what hosts already load. Only for the " +
          "very first publish, pass --init.",
      )
    }

    // W4: the build signs the sequence this publish will take into the manifest's
    // metadata; publishStatic checks it again under the lock.
    val sequence = try {
      val bundlesDir = File(out, "bundles")
      nextSequence(readIndex(bundlesDir), bundlesDir, publicKeyHex, acceptKeyChange) // an absent index reads as empty
    } catch (e: PublishRefused) {
      return refuse(e.message.orEmpty(), e.aboutSigning)
    }

    val targets = releaseTargets(config)
    val signFor = signedChannels ?: listOf(channel ?: DEFAULT_CHANNEL)
    for ((task, _) in targets) {
      if (sign) {
        println("keliver-publish: --skip-build --sign: signing the existing output of $task for sequence $sequence, channel ${signFor.joinToString(" and ")}")
      } else if (skipBuild) {
        println("keliver-publish: --skip-build: publishing the existing output of $task (it must be signed for sequence $sequence)")
      } else {
        println("keliver-publish: building $task in $repoDir, signed for sequence $sequence, channel ${signFor.joinToString(" and ")}")
        val code = if (build != null) build(repoDir, task, sequence) else runGradlew(repoDir, task, *signingProperties(sequence, signFor))
        if (code != 0) {
          System.err.println("keliver-publish: the build failed (gradle exit $code). Nothing was published.")
          return 3
        }
      }
    }

    val capsFile = File(File(repoDir, config.screensDir), "capabilities.txt")
    val caps = if (capsFile.isFile) {
      capsFile.readLines().map { l -> l.trim() }.filter { l -> l.isNotEmpty() && !l.startsWith("#") }
    } else {
      emptyList()
    }
    val outputs = targets.map { (_, output) -> File(repoDir, output) }
    val scratch = if (sign) Files.createTempDirectory("keliver-sign").toFile() else null
    val results = try {
      val signed = scratch?.let { signOutputs(outputs, approvedManifests!!, it, File(signingKeyFileEnv!!), publicKeyHex, sequence, signFor) }
      publishStaticVariants(
        (signed ?: outputs).map { output -> PublishVariant(output) },
        File(out),
        publicKeyHex,
        channel ?: DEFAULT_CHANNEL,
        caps,
        init = init,
        constraints = constraints,
        acceptKeyChange = acceptKeyChange,
      )
    } catch (e: PublishRefused) {
      return refuse(e.message.orEmpty(), e.aboutSigning)
    } catch (e: java.io.IOException) {
      System.err.println(
        "keliver-publish FAILED writing $out: $e. index.json is either unchanged or complete, never half-written; " +
          "a v<N>/ that no index entry names may be left, which is never served as current and never reused.",
      )
      return 5
    } finally {
      scratch?.deleteRecursively()
    }
    println("keliver-publish: the manifest is signed with this app's $PORTAL_SIGNING_KEY_NAME key; every module is present")
    if (results.any { result -> signedAudience(File(result.dir, "manifest.zipline.json").readText()).channels == null }) {
      System.err.println(
        "keliver-publish WARNING: the manifest names no signed $CHANNEL_METADATA_KEY, so any host with this key takes the bundle, whatever " +
          "its channel, if the bundle server offers it. The app's signing block predates it: run keliver-new-publish-target.sh to replace it.",
      )
    }
    for (result in results) {
      println(
        "keliver-publish: published v${result.version} (sequence ${result.sequence}, channel ${channel ?: DEFAULT_CHANNEL}, " +
          "capabilities ${caps.ifEmpty { listOf("none") }.joinToString(",")}${engineNote(result.entry)}) -> ${result.dir}",
      )
    }
    println("keliver-publish: index ${File(results.first().dir.parentFile, INDEX_FILE)}")
    return 0
  }

  /** `--sign`: a signed copy in [scratch] of each output, all of them the [approved] ones; prints what was signed, as `--inspect` did. */
  private fun signOutputs(outputs: List<File>, approved: List<String>, scratch: File, keyFile: File, publicKeyHex: String, sequence: Long, channels: List<String>): List<File> {
    if (approved.size != outputs.size) {
      throw PublishRefused("--approved-manifest names ${approved.size} manifest(s), but a release of this app has ${outputs.size}: pass the line --inspect prints")
    }
    val read = outputs.mapIndexed { i, output ->
      readUnsignedOutput(output).also {
        if (it.sha256 != approved[i]) {
          throw PublishRefused(
            "the manifest in $output has sha256 ${it.sha256}, but ${approved[i]} was approved: this is not the build that was looked at. " +
              "Run --inspect on this output and have it approved, or fetch the approved build's output again",
          )
        }
      }
    }
    val keys = readSigningKeys(keyFile, publicKeyHex)
    return read.mapIndexed { i, output ->
      val signed = File(scratch, "$i")
      signOutput(output, signed, keys, sequence, channels)
      println("keliver-publish: signed ${outputs[i]} with ${keys.joinToString(" and ") { k -> keySignatureName(k.publicKeyHex) }}")
      output.lines().forEach { line -> println("  $line") }
      signed
    }
  }

  /** `--inspect`: what each output of a finished build is, for whoever approves it, and the `--approved-manifest` that lets `--sign` sign it. */
  private fun runInspect(targets: List<Pair<String, File>>): Int {
    val read = try {
      targets.map { (_, output) -> readUnsignedOutput(output) }
    } catch (e: PublishRefused) {
      return refuse(e.message.orEmpty())
    } catch (e: java.io.IOException) {
      return refuse("could not read the build's output: $e")
    }
    for ((i, output) in read.withIndex()) {
      println("keliver-publish: the output of ${shown(targets[i].first)}, unsigned:")
      output.lines().forEach { line -> println("  $line") }
    }
    println("keliver-publish: nothing was signed or published. --sign signs exactly this with:")
    println("--approved-manifest ${read.joinToString(",") { output -> output.sha256 }}")
    return 0
  }

  /** `--republish` without the sequence: what v[version] holds, for the person to compare with their publish log, and what to run. */
  private fun showBeforeRepublish(out: File, version: Int, publicKeyHex: String): Int {
    val bundle = try {
      publishedBundle(out, version, publicKeyHex)
    } catch (e: PublishRefused) {
      return refuse(e.message.orEmpty(), e.aboutSigning)
    }
    val root = Json.parseToJsonElement(bundle.manifestJson) as JsonObject
    val sequence = signedSequenceText(bundle.manifestJson)
    fun entryValues(field: String) = bundle.entries.map { e -> e[field]?.let(::shown) ?: "none" }.distinct().joinToString(" and ")
    System.err.println("keliver-publish: --republish needs the sequence v$version was published as. v$version holds:")
    System.err.println("  signed sequence  $sequence")
    System.err.println("  signed channel  ${signedAudience(bundle.manifestJson).channels?.joinToString(" and ") ?: "none"}")
    signedFieldLines(root, except = setOf(SEQUENCE_METADATA_KEY, CHANNEL_METADATA_KEY)).forEach { line -> System.err.println("  $line") }
    System.err.println("  signed by  ${checkSignatures(bundle.manifestJson, publicKeyHex, authenticOnly = true).signers.joinToString(" and ", transform = ::keySignatureName)}")
    System.err.println("  on channel  ${entryValues("channel")} (from index.json, not signed)")
    System.err.println("  created  ${entryValues("createdAt")} (from index.json, not signed)")
    System.err.println(
      "  A version is not signed, so compare the sequence with the log of the publish you want to go back to (\"published v$version (sequence …\"). " +
        "If it is that one, run the same command with:\n" +
        "    --republish $version --expect-sequence $sequence\n" +
        "  Nothing was published.",
    )
    return 2
  }

  /** NF2: ", engine <id>" for an entry for an engine other than DEFAULT_ENGINE; "" otherwise. */
  private fun engineNote(entry: kotlinx.serialization.json.JsonObject): String =
    entryEngine(entry).takeIf { it != DEFAULT_ENGINE }?.let { ", engine $it" }.orEmpty()

  private fun runRepublish(
    repoDir: File,
    out: File,
    version: Int,
    expectSequence: Long,
    publicKeyHex: String,
    channel: String?,
    constraints: Constraints,
    resign: ((File, File, Long) -> Int)?,
    acceptKeyChange: Boolean,
    signedChannels: List<String>?,
  ): Int {
    val result = try {
      republishStatic(
        out,
        version,
        expectSequence,
        publicKeyHex,
        channel,
        constraints = constraints,
        acceptKeyChange = acceptKeyChange,
        signedChannels = signedChannels,
      ) { dir, sequence, signFor ->
        println("keliver-publish: re-signing a copy of v$version for sequence $sequence (keliverResign in $repoDir); nothing is compiled")
        if (resign != null) {
          resign(repoDir, dir, sequence)
        } else {
          runGradlew(repoDir, "keliverResign", "-Pkeliver.resignDir=${dir.absolutePath}", *signingProperties(sequence, signFor))
        }
      }
    } catch (e: BuildFailed) {
      System.err.println(
        "keliver-publish: the re-sign failed (gradle exit ${e.exitCode}). Nothing was published.\n" +
          "  If Gradle says task 'keliverResign' was not found, the app's signing block predates republishing: " +
          "run keliver-new-publish-target.sh to replace it.",
      )
      return 3
    } catch (e: PublishRefused) {
      return refuse(e.message.orEmpty(), e.aboutSigning)
    } catch (e: java.io.IOException) {
      System.err.println(
        "keliver-publish FAILED writing $out: $e. index.json is either unchanged or complete, never half-written; " +
          "a v<N>/ that no index entry names may be left, which is never served as current and never reused.",
      )
      return 5
    }
    val e = result.entry
    println(
      "keliver-publish: republished v$version as v${result.version} (sequence ${result.sequence}, channel " +
        "${(e["channel"] as JsonPrimitive).content}): the same modules, signed again for the new sequence -> ${result.dir}",
    )
    for (other in result.also) {
      println(
        "keliver-publish: and, for the same release on another engine, v${(other.entry["republishOf"] as JsonPrimitive).content} " +
          "as v${other.version}${engineNote(other.entry)} -> ${other.dir}",
      )
    }
    println("keliver-publish: index ${File(result.dir.parentFile, INDEX_FILE)}")
    return 0
  }

  private fun runPromote(out: File, sequence: Long, channel: String, publicKeyHex: String, constraints: Constraints): Int {
    val result = try {
      promoteStatic(out, sequence, channel, publicKeyHex, constraints = constraints)
    } catch (e: PublishRefused) {
      return refuse(e.message.orEmpty(), e.aboutSigning)
    } catch (e: java.io.IOException) {
      System.err.println("keliver-publish FAILED writing $out: $e. index.json is either unchanged or complete, never half-written.")
      return 5
    }
    println(
      "keliver-publish: promoted sequence ${result.sequence} (v${result.version}) from ${result.from} to $channel: " +
        "a second index entry for the same signed bundle; nothing was built or signed",
    )
    for (other in result.also) {
      println("keliver-publish: and its bundle for another engine (v${(other["version"] as JsonPrimitive).content}${engineNote(other)})")
    }
    println("keliver-publish: index ${File(File(out, "bundles"), INDEX_FILE)}")
    return 0
  }

  private fun runSetStartPolicy(out: File, policy: String?, channel: String): Int {
    val result = try {
      setStartPolicyStatic(out, policy, channel)
    } catch (e: PublishRefused) {
      return refuse(e.message.orEmpty())
    } catch (e: java.io.IOException) {
      System.err.println("keliver-publish FAILED writing $out: $e. index.json is either unchanged or complete, never half-written.")
      return 5
    }
    println(
      "keliver-publish: start policy on ${result.channel}: ${result.from ?: "the app's own"} -> ${result.to ?: "the app's own"}" +
        " (hosts apply it from their next start after they read this index)",
    )
    println("keliver-publish: index ${File(File(out, "bundles"), INDEX_FILE)}")
    return 0
  }

  private fun runSetRollout(out: File, sequence: Long, rollout: Int, channel: String?): Int {
    val result = try {
      setRolloutStatic(out, sequence, rollout, channel)
    } catch (e: PublishRefused) {
      return refuse(e.message.orEmpty())
    } catch (e: java.io.IOException) {
      System.err.println("keliver-publish FAILED writing $out: $e. index.json is either unchanged or complete, never half-written.")
      return 5
    }
    println(
      "keliver-publish: sequence $sequence on ${result.channel}: rollout ${result.from ?: "none"} -> $rollout%" +
        (if (rollout == 0) " (halted: hosts that have run it keep it)" else ""),
    )
    result.note?.let { System.err.println("keliver-publish WARNING: $it") }
    println("keliver-publish: index ${File(File(out, "bundles"), INDEX_FILE)}")
    return 0
  }

  /** NF2: a release's compile tasks and their outputs: the bundle, then one more per engine in engineTargets. */
  private fun releaseTargets(config: PortalConfig): List<Pair<String, String>> =
    listOf(config.publishTask to config.publishOutput) + config.engineTargets.map { t -> t.publishTask to t.publishOutput }

  /** What the app's signing block writes into the manifest's signed metadata: the sequence, and the channels it is for. */
  internal fun signingProperties(sequence: Long, channels: List<String>): Array<String> =
    arrayOf("-Pkeliver.sequence=$sequence", "-Pkeliver.signedChannels=${channels.joinToString(",")}")

  /** The app's ./gradlew; one that cannot start is a failed build (exit 3), not an I/O error writing the site. */
  private fun runGradlew(repoDir: File, vararg args: String): Int = try {
    ProcessBuilder(listOf(File(repoDir, "gradlew").absolutePath) + args + "--console=plain")
      .directory(repoDir)
      .inheritIO()
      .start()
      .waitFor()
  } catch (e: java.io.IOException) {
    System.err.println("keliver-publish: could not run $repoDir/gradlew: ${e.message}")
    127
  }

  private fun usage(why: String): Int {
    System.err.println("keliver-publish: $why\n$USAGE")
    return 2
  }

  private fun refuse(why: String, aboutSigning: Boolean = false): Int {
    System.err.println("keliver-publish REFUSED: $why\n  Nothing was published.")
    if (aboutSigning) {
      System.err.println(
        """
        |  Production hosts accept only bundles signed with this app's key: the compile task signs
        |  them, through the block keliver-new-publish-target.sh writes. In CI, point
        |  KELIVER_SIGNING_KEY_FILE at a file holding the private key (never print it).
        """.trimMargin(),
      )
    }
    return 4
  }

  private fun Iterator<String>.nextOrNull(): String? = if (hasNext()) next() else null
}
