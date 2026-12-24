import java.util.Properties

plugins { id("com.android.application") }

val keys = Properties().apply { rootProject.file("keystore.properties").takeIf { it.exists() }?.inputStream()?.use { load(it) } }

// PUBLISH raises these two; nothing else in the code names a version.
val version = Properties().apply { rootProject.file("version.properties").inputStream().use { load(it) } }

android {
    namespace = "app.porda"
    compileSdk = 36
    defaultConfig {
        applicationId = "app.porda"
        minSdk = 24
        targetSdk = 34   // 35 would stop long downloads after six hours
        versionCode = version.getProperty("code").trim().toInt()
        versionName = version.getProperty("name").trim()
        // The key for ratings, from a file that never goes to GitHub. Without the file the app is built without one.
        resValue("string", "tmdb", rootProject.file("tmdb.txt").takeIf { it.exists() }?.readLines()?.map { it.trim() }?.firstOrNull { it.matches(Regex("[A-Za-z0-9._-]{20,600}")) } ?: "")
        resValue("string", "repo", rootProject.file("repo.txt").readText().trim())
    }
    signingConfigs {
        create("own") {
            storeFile = rootProject.file("porda.jks")
            storePassword = keys.getProperty("password"); keyAlias = "porda"; keyPassword = keys.getProperty("password")
        }
    }
    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.getByName("own")
        }
    }
    buildFeatures { resValues = true }
    // One small APK for each kind of processor instead of a big one for all.
    splits { abi { isEnable = true; reset(); include("arm64-v8a", "armeabi-v7a"); isUniversalApk = false } }
    // The video engine is stored compressed: a smaller download.
    packaging { jniLibs { useLegacyPackaging = true } }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
    testOptions { unitTests { isIncludeAndroidResources = true } }
    lint { checkReleaseBuilds = true; abortOnError = false }
}

// The pages are the website's own: one copy, used by both.
val pages = tasks.register<Sync>("pages") { from(rootProject.file("../public")); into(layout.buildDirectory.dir("pages/www")) }
android.sourceSets["main"].assets.srcDir(layout.buildDirectory.dir("pages").get().asFile)
tasks.named("preBuild") { dependsOn(pages) }
tasks.withType<Test> { maxParallelForks = 4; maxHeapSize = (findProperty("heap") ?: "1g").toString(); testLogging.showStandardStreams = true; outputs.upToDateWhen { false } }

dependencies {
    implementation("androidx.core:core:1.13.1")
    implementation("org.videolan.android:libvlc-all:3.7.8")
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.robolectric:robolectric:4.14.1")   // runs Android's own code on the PC
}
