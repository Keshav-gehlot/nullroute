import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

// Compiled lists come from the repo's filter compiler (../../dist/dns, ../../dist/rep).
val listsDir = rootProject.file("../dist/dns")
val generatedAssets = layout.buildDirectory.dir("generated/lists")
val syncLists by tasks.registering(Copy::class) {
    description = "Bundles the compiled DNS blocklist into the APK"
    // Plain local values only: the configuration cache can't serialise script references.
    val blocklist = listsDir.resolve("blocklist.txt")
    val listsPath = listsDir.path
    doFirst {
        if (!blocklist.exists()) {
            throw GradleException(
                "No compiled blocklist at $listsPath. Run the compiler first:\n" +
                    "  cd compiler && python -m nullroute_compiler --out ../dist"
            )
        }
    }
    from(listsDir) { include("blocklist.txt", "allowlist.txt", "cname_targets.txt", "dga_model.txt", "compat.txt") }
    from(listsDir.resolve("../rep")) { include("prefixes.rice") }  // reputation prefix set (~3.7 MB)
    from(listsDir.resolve("../web")) { include("generic.css", "generic-excluded.txt"); into("web") }  // NullRoute Browser
    into(generatedAssets.map { it.dir("lists") })
}

val signing = Properties().apply {
    val f = rootProject.file("keystore.properties")
    if (f.exists()) f.inputStream().use { load(it) }
}

android {
    namespace = "io.github.keshavgehlot.nullroute"
    compileSdk {
        version = release(37) { minorApiLevel = 1 }
    }
    ndkVersion = "28.2.13676358"

    defaultConfig {
        applicationId = "io.github.keshavgehlot.nullroute"
        minSdk = 26
        targetSdk = 36
        versionCode = 2
        versionName = "1.1.0"
        ndk {
            abiFilters += listOf("arm64-v8a", "armeabi-v7a", "x86_64")
        }
        externalNativeBuild {
            cmake {
                cppFlags += "-std=c++20"
            }
        }
        // The `lists` branch CI publishes compiled lists to (see .github/workflows/lists.yml).
        buildConfigField(
            "String", "LISTS_BRANCH_URL",
            "\"https://raw.githubusercontent.com/Keshav-gehlot/nullroute/lists/\"",
        )
        // Optional SPKI ECDSA P-256 PEM public key for detached `report.json.sig` verification.
        val listsPubKey = (project.findProperty("listsSigningPubKeyPem") as? String)?.trim().orEmpty()
        buildConfigField(
            "String", "LISTS_SIGNING_PUBKEY_PEM",
            "\"${listsPubKey.replace("\"", "\\\"").replace("\n", "\\n")}\"",
        )
    }

    signingConfigs {
        if (signing.isNotEmpty()) create("release") {
            storeFile = rootProject.file(signing.getProperty("storeFile"))
            storePassword = signing.getProperty("storePassword")
            keyAlias = signing.getProperty("keyAlias")
            keyPassword = signing.getProperty("keyPassword")
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfigs.findByName("release")?.let { signingConfig = it }
        }
    }

    // AGP 9 rejects Providers here; the directory is fixed and preBuild runs syncLists first.
    sourceSets["main"].assets.srcDir(generatedAssets.get().asFile)

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
    externalNativeBuild {
        cmake {
            path = file("src/main/cpp/CMakeLists.txt")
            version = "3.22.1"
        }
    }
    packaging { resources.excludes += "/META-INF/{AL2.0,LGPL2.1}" }
}

kotlin { compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) } }

tasks.named("preBuild") { dependsOn(syncLists) }

dependencies {
    implementation(project(":core"))
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime)
    implementation(libs.androidx.lifecycle.viewmodel)
    implementation(libs.androidx.work)
    implementation(libs.androidx.webkit)
    implementation(libs.androidx.fragment)
    implementation(libs.coroutines.android)
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.ui.tooling.preview)
    implementation(libs.compose.material3)
    implementation(libs.compose.icons)
    implementation(libs.haze)
    implementation(libs.haze.glass)
    implementation(libs.androidx.credentials)
    implementation(libs.androidx.credentials.play.services)
    implementation(libs.googleid)
    debugImplementation(libs.compose.ui.tooling)
}
