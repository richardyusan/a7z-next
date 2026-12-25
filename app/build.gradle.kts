import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

// Release key: file "keystore.properties" in the root folder, or environment variables (GitHub Actions).
val keys = Properties().apply {
    val file = rootProject.file("keystore.properties")
    if (file.isFile) file.inputStream().use { load(it) }
}

fun key(name: String, env: String): String? = keys.getProperty(name) ?: System.getenv(env)?.takeIf { it.isNotEmpty() }

android {
    namespace = "io.github.richardyusan.a7znext"
    compileSdk {
        version = release(37) { minorApiLevel = 2 }
    }
    buildToolsVersion = "37.0.0"
    ndkVersion = "29.0.14206865"

    defaultConfig {
        applicationId = "io.github.richardyusan.a7znext"
        minSdk = 24
        targetSdk = 36
        versionCode = 26060
        versionName = "26.06.0"
        externalNativeBuild {
            cmake {
                arguments += listOf("-DANDROID_STL=c++_static", "-DCMAKE_BUILD_TYPE=Release")
                targets += listOf("a7z", "7zsfx")
            }
        }
        ndk {
            abiFilters += (project.findProperty("abi") as String?)?.split(",")
                ?: listOf("arm64-v8a", "armeabi-v7a", "x86_64", "x86")
        }
    }

    externalNativeBuild {
        cmake {
            path = file("src/main/cpp/CMakeLists.txt")
            version = "3.31.6"
        }
    }

    signingConfigs {
        create("release") {
            val store = key("storeFile", "A7Z_KEYSTORE")
            if (store != null) {
                storeFile = rootProject.file(store)
                storePassword = key("storePassword", "A7Z_KEYSTORE_PASSWORD")
                keyAlias = key("keyAlias", "A7Z_KEY_ALIAS")
                keyPassword = key("keyPassword", "A7Z_KEY_PASSWORD")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            val release = signingConfigs.getByName("release")
            signingConfig = if (release.storeFile != null) release else signingConfigs.getByName("debug")
        }
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    packaging {
        // The libraries must be real files: the process with root access loads the engine from the disk,
        // and the SFX module is read from the same folder.
        jniLibs.useLegacyPackaging = true
        resources.excludes += listOf("META-INF/*.version", "META-INF/{AL2.0,LGPL2.1}", "DebugProbesKt.bin")
    }

    androidResources {
        // Names of these files start with characters that aapt skips by default
        ignoreAssetsPattern = "!.svn:!.git:!.ds_store:!*.scc:!CVS:!thumbs.db:!picasa.ini:!*~"
    }

    lint {
        warningsAsErrors = false
        abortOnError = true
    }

    testOptions {
        unitTests {
            isIncludeAndroidResources = true
            all {
                it.maxHeapSize = "2g"
                it.environment("LC_ALL", "C.UTF-8")
                it.systemProperty("robolectric.graphicsMode", "NATIVE")
                it.systemProperty("robolectric.pixelCopyRenderMode", "hardware")
                (project.findProperty("hostEngine") as String?)?.let { path -> it.systemProperty("a7z.engine", path) }
                (project.findProperty("screenshots") as String?)?.let { path -> it.systemProperty("a7z.screenshots", path) }
            }
        }
    }
}

dependencies {
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.foundation)
    implementation(libs.compose.material3)
    implementation(libs.activity.compose)
    implementation(libs.lifecycle.viewmodel)
    implementation(libs.core)
    implementation(libs.exifinterface)
    implementation(libs.sora.editor)

    testImplementation(platform(libs.compose.bom))
    testImplementation(libs.junit)
    testImplementation(libs.robolectric)
    testImplementation(libs.compose.ui.test)
    debugImplementation(libs.compose.ui.test.manifest)
}
