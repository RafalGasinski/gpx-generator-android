import java.util.Properties
import org.gradle.api.tasks.testing.Test

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}
val localSettings = Properties().apply {
    rootProject.file("local.properties").takeIf { it.exists() }?.inputStream()?.use { load(it) }
}
val overpassChKey = providers.environmentVariable("OVERPASS_CH_API_KEY")
    .orElse(provider { localSettings.getProperty("overpass.ch.apiKey", "") }).get().trim()
require(overpassChKey.all { it.isLetterOrDigit() || it in "-_." }) {
    "overpass.ch.apiKey contains unsupported characters"
}
android {
    namespace = "pl.example.gpxgenerator"
    compileSdk = 35
    defaultConfig {
        applicationId = "pl.example.gpxgenerator"
        minSdk = 26
        targetSdk = 35
        versionCode = 1
        versionName = "0.1.0"
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }
    buildFeatures {
        buildConfig = true
        compose = true
        aidl = true
    }
    buildTypes {
        getByName("debug") {
            buildConfigField("String", "OVERPASS_CH_API_KEY", "\"$overpassChKey\"")
        }
        getByName("release") {
            buildConfigField("String", "OVERPASS_CH_API_KEY", "\"\"")
        }
    }
}
dependencies {
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.activity:activity-compose:1.10.0")
    implementation("androidx.lifecycle:lifecycle-viewmodel-ktx:2.8.3")
    implementation(platform("androidx.compose:compose-bom:2025.02.00"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.material3:material3")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("com.google.code.gson:gson:2.11.0")
    implementation("org.osmdroid:osmdroid-android:6.1.20")
    debugImplementation("androidx.compose.ui:ui-tooling")
    testImplementation("junit:junit:4.13.2")
}

// Keep real-data profiling opt-in; the normal unit suite stays small and network-independent.
tasks.withType<Test>().configureEach {
    if (name == "testDebugUnitTest") exclude("**/BorderPackEdgeCheck.class", "**/RoadMemoryProfile.class", "**/LocalRoadRoutingCheck.class", "**/ProductionRoadPackCheck.class", "**/CountryBoundaryCheck.class", "**/RoadPackReadProfile.class")
}
tasks.register<Test>("profileRoadMemory") {
    group = "verification"
    description = "Profile a local road pack on HotSpot JVM; does not download data or run on Android."
    val unit = tasks.named<Test>("testDebugUnitTest")
    testClassesDirs = unit.get().testClassesDirs
    classpath = unit.get().classpath
    dependsOn("compileDebugUnitTestKotlin", "processDebugUnitTestJavaRes")
    include("**/RoadMemoryProfile.class")
    systemProperty("road.profile.pack", providers.gradleProperty("roadProfilePack")
        .orElse(rootProject.file("paczki-testowe/beskidy-test.gpxroads").absolutePath).get())
    systemProperty("road.profile.output", rootProject.file(".artifacts/memory-profile").absolutePath)
    maxHeapSize = "512m"
    outputs.upToDateWhen { false }
    testLogging.showStandardStreams = true
}

// Optional local-data regression check; no network, emulator or heap dumps.
tasks.register<Test>("checkLocalRoadRouting") {
    group = "verification"
    val unit = tasks.named<Test>("testDebugUnitTest")
    testClassesDirs = unit.get().testClassesDirs
    classpath = unit.get().classpath
    dependsOn("compileDebugUnitTestKotlin", "processDebugUnitTestJavaRes")
    include("**/LocalRoadRoutingCheck.class")
    systemProperty("road.check.pack", rootProject.file("paczki-testowe/beskidy-test.gpxroads").absolutePath)
    maxHeapSize = providers.gradleProperty("roadCheckHeap").orElse("256m").get()
    outputs.upToDateWhen { false }
    testLogging.showStandardStreams = true
}


val roadPackCheckRoot = providers.gradleProperty("roadPackCheckRoot")
    .orElse("paczki-testowe/r2-production-upload")

// Runs only after production files exist; no downloads and no emulator.
tasks.register<Test>("checkProductionRoadRouting") {
    group = "verification"
    val unit = tasks.named<Test>("testDebugUnitTest")
    testClassesDirs = unit.get().testClassesDirs
    classpath = unit.get().classpath
    dependsOn("compileDebugUnitTestKotlin", "processDebugUnitTestJavaRes")
    include("**/ProductionRoadPackCheck.class")
    systemProperty("road.production.poland", rootProject.file("app/src/main/assets/borders/pl.boundaries.json").absolutePath)
    providers.gradleProperty("roadEdgeReferenceRoot").orNull?.let { reference ->
        include("**/BorderPackEdgeCheck.class")
        systemProperty("road.edge.reference", rootProject.file(reference).absolutePath)
        systemProperty("road.edge.poland", rootProject.file("app/src/main/assets/borders/pl.boundaries.json").absolutePath)
    }
    systemProperty("road.production.root", rootProject.file(roadPackCheckRoot.get()).absolutePath)
    maxHeapSize = "256m"
    outputs.upToDateWhen { false }
    testLogging.showStandardStreams = true
}

// Optional classification of actual OSM country geometry; no routing restrictions enabled.
tasks.register<Test>("checkCountryBoundaries") {
    group = "verification"
    val unit = tasks.named<Test>("testDebugUnitTest")
    testClassesDirs = unit.get().testClassesDirs
    classpath = unit.get().classpath
    dependsOn("compileDebugUnitTestKotlin", "processDebugUnitTestJavaRes")
    include("**/CountryBoundaryCheck.class")
    systemProperty("border.check.file", rootProject.file("paczki-testowe/granice-polska/pl-2026-11-30.boundaries.json").absolutePath)
    systemProperty("border.check.assets", rootProject.file("app/src/main/assets/borders").absolutePath)
    systemProperty("border.check.packs", rootProject.file(roadPackCheckRoot.get()).absolutePath)
    maxHeapSize = "256m"
    outputs.upToDateWhen { false }
    testLogging.showStandardStreams = true
}

// Optional comparison using already downloaded production and legacy packs.
tasks.register<Test>("profileRoadPackRead") {
    group = "verification"
    val unit = tasks.named<Test>("testDebugUnitTest")
    testClassesDirs = unit.get().testClassesDirs
    classpath = unit.get().classpath
    dependsOn("compileDebugUnitTestKotlin", "processDebugUnitTestJavaRes")
    include("**/RoadPackReadProfile.class")
    systemProperty("road.read.root", rootProject.file("paczki-testowe").absolutePath)
    systemProperty("road.production.root", rootProject.file(roadPackCheckRoot.get()).absolutePath)
    maxHeapSize = "256m"
    outputs.upToDateWhen { false }
    testLogging.showStandardStreams = true
}
