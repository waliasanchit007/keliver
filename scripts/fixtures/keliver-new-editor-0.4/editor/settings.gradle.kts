/*
 * Acme's portal editor — a STANDALONE build consuming keliver's PUBLISHED
 * portal-editor shell. No keliver checkout, no composite build. Keep
 * Kotlin/Compose/Gradle aligned with the keliver artifacts you consume.
 */
rootProject.name = "acme-editor"

pluginManagement {
  repositories {
    
    google { mavenContent { includeGroupAndSubgroups("androidx"); includeGroupAndSubgroups("com.android"); includeGroupAndSubgroups("com.google") } }
    mavenCentral()
    gradlePluginPortal()
  }
}

dependencyResolutionManagement {
  repositories {
    
    google { mavenContent { includeGroupAndSubgroups("androidx"); includeGroupAndSubgroups("com.android"); includeGroupAndSubgroups("com.google") } }
    mavenCentral()
  }
}

