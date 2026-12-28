import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

val keystoreFile = rootProject.file("keystore.properties")
val keystore = Properties().apply { if (keystoreFile.exists()) keystoreFile.inputStream().use { load(it) } }

android {
    namespace = "vn.foursync"
    compileSdk = 36
    defaultConfig {
        applicationId = "vn.foursync"
        minSdk = 30 // MediaStore.createDeleteRequest needs Android 11
        targetSdk = 36
        versionCode = 5
        versionName = "0.5"
    }
    signingConfigs {
        if (keystoreFile.exists()) create("release") {
            storeFile = rootProject.file(keystore.getProperty("storeFile"))
            storePassword = keystore.getProperty("storePassword")
            keyAlias = keystore.getProperty("keyAlias")
            keyPassword = keystore.getProperty("storePassword")
        }
    }
    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"))
            signingConfig = signingConfigs.findByName("release")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    packaging.resources.excludes += setOf("META-INF/**", "kotlin/**", "DebugProbesKt.bin")
    dependenciesInfo.includeInApk = false
    testOptions.unitTests.isIncludeAndroidResources = true
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
        // Runtime null checks for Java callers; this app has none, and they only add size.
        freeCompilerArgs.addAll("-Xno-param-assertions", "-Xno-call-assertions", "-Xno-receiver-assertions")
    }
}

// The app itself has no runtime libraries besides the Kotlin standard library.
dependencies {
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.robolectric:robolectric:4.18.1")
}

tasks.withType<Test>().configureEach {
    // Optional: "url|key,url|key" of throwaway Immich servers for ImmichServerTest.
    environment("IMMICH_TEST_SERVERS", System.getenv("IMMICH_TEST_SERVERS") ?: "")
    systemProperty("robolectric.graphicsMode", "NATIVE")
    maxHeapSize = "1g"
}
