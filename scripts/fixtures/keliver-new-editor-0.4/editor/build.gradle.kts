/*
 * Build:  ./gradlew wasmJsBrowserDistribution   (add --rerun-tasks if build/dist
 *         stays empty — known webpack task-skip gotcha)
 * Serve:  build/dist/wasmJs/productionExecutable behind any static server;
 *         point it at your relay with ?relay=<port> (default 8077).
 */
plugins {
  kotlin("multiplatform") version "2.2.0"
  kotlin("plugin.compose") version "2.2.0"
  id("org.jetbrains.compose") version "1.8.2"
}

kotlin {
  wasmJs {
    browser { commonWebpackConfig { outputFileName = "acme-editor.js" } }
    binaries.executable()
  }
  sourceSets {
    val wasmJsMain by getting {
      kotlin.srcDir("../src/jsMain/kotlin/logic")
      kotlin.srcDir("../src/jsMain/kotlin/screens")
      dependencies {
        implementation("dev.keliver:keliver-material-compose:0.4.1")
        implementation("dev.keliver:keliver-layout-compose:0.4.1")
        implementation("dev.keliver:portal-editor:0.4.1")
        // Apps compile flow{} declarations into the editor alongside their
        // presenters. portal-flow is deliberately independent of the shell.
        implementation("dev.keliver:portal-flow:0.4.1")
        implementation(compose.runtime)
      }
    }
  }
}
