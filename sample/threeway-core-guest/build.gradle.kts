/*
 * NF5 B5: the three-way bench's guest on the PRODUCTION groups (prototype only; included by settings.gradle.kts with
 * -PkeliverComposePrototype, beside :threeway-guest). docs/nf5-b5/README.md, section 1.
 *
 * The screens are the bench's own: `commonMain` is :threeway-guest's (a srcDir) and `ThreewayScreens.kt` is copied from it
 * by a Sync task, so native, the prototype's guest and this one run ONE source. What differs is group-specific: the
 * protocol factory (the generated root's, core's widgets), the app's navigation (keliver-nav's kinds, CoreThreewayApp.kt)
 * and the host's declared features (the host's form). The host depends on this module's BUNDLE only (assets/threewaycore), never
 * on its classes: it takes the service interfaces from :threeway-guest's JVM side, so the same classes are not on its classpath twice.
 */
import app.cash.zipline.loader.SignatureAlgorithmId

plugins {
  alias(libs.plugins.kotlinMultiplatform)
  alias(libs.plugins.composeCompiler)
  alias(libs.plugins.zipline)
  alias(libs.plugins.kotlinSerialization)
  alias(libs.plugins.ksp)
}

zipline {
  signingKeys {
    // The sample's committed DEMO key (see guest/build.gradle.kts); never a real key.
    create("keliver-sample-ed25519") {
      algorithmId.set(SignatureAlgorithmId.Ed25519)
      privateKeyHex.set("2d69a8f0d62f16b05aba4d1ef5bbbb74c6a1e7397825d0a2dd3a610c942357ad")
    }
  }
}

// ThreewayScreens.kt, from the prototype's guest: the same file, so the arms compare.
val coreScreens = tasks.register<Sync>("coreScreens") {
  from(project(":threeway-guest").file("src/jsMain/kotlin/dev/keliver/sample/threeway/ThreewayScreens.kt"))
  into(layout.buildDirectory.dir("generated/coreScreens/kotlin/dev/keliver/sample/threeway"))
}

kotlin {
  // The jvm target is the pattern of every guest here (KSP's metadata step belongs to a multi-target build); nothing depends on it.
  jvm()
  js {
    browser()
    binaries.executable()
    // As :threeway-guest: Long as a BigInt unless -Pkeliver.longAsBigInt=false.
    if (providers.gradleProperty("keliver.longAsBigInt").orNull != "false") {
      compilerOptions.freeCompilerArgs.add("-Xes-long-as-bigint")
    }
  }

  sourceSets {
    val commonMain by getting {
      kotlin.srcDir(project(":threeway-guest").file("src/commonMain/kotlin"))
      dependencies {
        api(libs.zipline)
        api(libs.keliver.treehouse)
        api(libs.keliver.http)
      }
    }
    val jsMain by getting {
      kotlin.srcDir(layout.buildDirectory.dir("generated/coreScreens/kotlin"))
      dependencies {
        implementation(libs.keliver.compose)
        implementation(libs.keliver.treehouse.guest)
        implementation(libs.keliver.protocol.guest)
        // The production groups: core's generated Compose API and the generated root's guest protocol.
        implementation("dev.keliver:keliver-compose-core-compose:${libs.versions.keliver.get()}")
        implementation("dev.keliver:keliver-compose-root-protocol-guest:${libs.versions.keliver.get()}")
        // keliver-nav's kinds, and the core frame that declares entry states and carries `revealsPrepared`.
        implementation("dev.keliver:keliver-nav:${libs.versions.keliver.get()}")
        implementation("dev.keliver:keliver-nav-core-frame:${libs.versions.keliver.get()}")
      }
    }
  }
}

dependencies {
  add("kspCommonMainMetadata", libs.keliver.treehouse.codegen)
}

// The common source set reads the metadata KSP's output, so every other compile and KSP task waits for it.
tasks.configureEach {
  if (name != "kspCommonMainKotlinMetadata" && (name.startsWith("ksp") || name.startsWith("compile"))) {
    dependsOn("kspCommonMainKotlinMetadata")
  }
  if (name.startsWith("compile") || name.startsWith("ksp")) dependsOn(coreScreens)
}

kotlin.sourceSets.commonMain.configure {
  kotlin.srcDir("${layout.buildDirectory.get()}/generated/ksp/metadata/commonMain/kotlin")
}
