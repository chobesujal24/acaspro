plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

val releaseKeystore: String? = System.getenv("ACAS_RELEASE_KEYSTORE")?.takeIf { it.isNotBlank() }

android {
    namespace = "com.acaspro.pure"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.acaspro.pure"
        minSdk = 26
        targetSdk = 35
        versionCode = 1
        versionName = "1.0.0"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    signingConfigs {
        if(releaseKeystore != null) {
            create("ciRelease") {
                storeFile = file(releaseKeystore)
                storePassword = System.getenv("ACAS_RELEASE_STORE_PASSWORD")
                keyAlias = System.getenv("ACAS_RELEASE_KEY_ALIAS")
                keyPassword = System.getenv("ACAS_RELEASE_KEY_PASSWORD")
            }
        }
    }

    buildTypes {
        debug {
            isMinifyEnabled = false
        }
        release {
            isMinifyEnabled = false
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            // CI artifacts are installable out of the box; set ACAS_RELEASE_KEYSTORE
            // (plus password/alias env vars) to sign with an upload key instead.
            signingConfig = if(releaseKeystore != null) {
                signingConfigs.getByName("ciRelease")
            } else {
                signingConfigs.getByName("debug")
            }
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }

    buildFeatures {
        compose = true
    }

    packaging {
        resources {
            excludes += setOf("/META-INF/{AL2.0,LGPL2.1}")
        }
    }

    testOptions {
        unitTests.all { test ->
            test.useJUnit()
            test.testLogging {
                events("passed", "failed", "skipped")
            }
        }
    }
}

dependencies {
    implementation(platform("androidx.compose:compose-bom:2024.12.01"))
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.webkit:webkit:1.12.1")

    debugImplementation("androidx.compose.ui:ui-tooling")
    testImplementation("junit:junit:4.13.2")
}

tasks.register("verifyAcasAssets") {
    group = "verification"
    description = "Checks that the reproducible upstream sync step has populated the A.C.A.S assets."
    val required = listOf(
        "app/src/main/assets/acas/UPSTREAM_MANIFEST.sha256",
        "app/src/main/assets/acas/app/index.html",
        "app/src/main/assets/acas/acas.user.js",
        "app/src/main/assets/acas/userscript-components/CommLink.js",
        "app/src/main/assets/acas/userscript-components/UniversalBoardDrawer.js",
        "app/src/main/assets/native/gm_polyfill.js",
        "app/src/main/assets/native/gui_shim.js",
        "app/src/main/assets/native/site_shim.js"
    )
    doLast {
        required.forEach { path ->
            check(rootProject.file(path).isFile) {
                "Missing $path -- run ./scripts/sync_upstream_acas.sh first"
            }
        }
        logger.lifecycle("A.C.A.S upstream assets present (${rootProject.file("app/src/main/assets/acas/UPSTREAM_META.json").readText().length} bytes of metadata)")
    }
}

tasks.named("preBuild") {
    dependsOn("verifyAcasAssets")
}
