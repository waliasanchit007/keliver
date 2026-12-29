# An existing app on older libraries (K3's consumer smoke)

An Android app that pins what an app a year or two old would: the Compose BOM
2024.06.00 (Compose 1.6.8), activity-compose 1.8.2, core-ktx 1.12.0,
lifecycle 2.6.2, coroutines 1.7.3 and OkHttp 4.12.0. Its toolchain is the one a
0.5 host needs: AGP 9.3.3, Kotlin 2.4.21, compileSdk 37 and dev.keliver.zipline
1.28.0-keliver.3 (`scripts/keliver-runtime-line.sh`; the Kotlin gap is a separate
route).

`scripts/keliver-embed-floor-check.sh` copies it, runs
`keliver-new-production-host.sh --embed` into it (which prints the dependency
floor beside these versions before writing anything), builds it, and checks
that Gradle resolved every library the report lists to at least its floor, and
the ones the report says it raises to exactly the floor. The lines marked
`KELIVER EMBED` are what the scaffolder tells an adopter to add.
