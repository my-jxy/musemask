import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
}

// Release signing is read from an uncommitted keystore.properties
// (see .gitignore). Without it, release builds stay unsigned and
// debug builds are unaffected.
val keystorePropsFile = rootProject.file("keystore.properties")
val keystoreProps = Properties()
if (keystorePropsFile.exists()) {
    keystorePropsFile.inputStream().use { keystoreProps.load(it) }
}

android {
    namespace = "com.an.musemask"
    // Miuix 0.9.5-rc05 requires compiling against API 37.2.
    compileSdk {
        version = release(37) {
            minorApiLevel = 2
        }
    }

    defaultConfig {
        applicationId = "com.an.musemask"
        minSdk = 26
        targetSdk = 35
        versionCode = 111
        versionName = "1.0.11"
    }

    signingConfigs {
        if (keystorePropsFile.exists()) {
            create("release") {
                storeFile = file(keystoreProps.getProperty("storeFile"))
                storePassword = keystoreProps.getProperty("storePassword")
                keyAlias = keystoreProps.getProperty("keyAlias")
                keyPassword = keystoreProps.getProperty("keyPassword")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
            if (keystorePropsFile.exists()) {
                signingConfig = signingConfigs.getByName("release")
            }
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
    }
}

dependencies {
    testImplementation("junit:junit:4.13.2")
    // Real org.json on the JVM so ProfileCatalog's JSON paths
    // run in unit tests instead of hitting android.jar stubs.
    testImplementation("org.json:json:20240303")
    compileOnly("io.github.libxposed:api:102.0.0")
    implementation("io.github.libxposed:service:102.0.0")
    // Settings / self-check / guide UI: Kotlin + Compose + Miuix
    // (HyperOS design language, Apache-2.0). The hook layer stays
    // plain Java and talks to the UI through remote preferences.
    implementation("androidx.activity:activity-compose:1.13.0")
    // Miuix 0.9.5-rc05 with the glass stack (miuix-blur / glass /
    // squircle / material / icons-symbol), the same set HyperGreeze
    // ships, so the floating glass navigation and glass top bar
    // match its parameters by construction. Blur needs
    // RuntimeShader (API 33+); below that the glass components fall
    // back to opaque fills (backdrop = null) and nothing crashes.
    implementation("top.yukonga.miuix.kmp:miuix-ui-android:0.9.5-rc05")
    implementation("top.yukonga.miuix.kmp:miuix-preference-android:0.9.5-rc05")
    implementation("top.yukonga.miuix.kmp:miuix-icons-symbol-android:0.9.5-rc05")
    implementation("top.yukonga.miuix.kmp:miuix-material-android:0.9.5-rc05")
    implementation("top.yukonga.miuix.kmp:miuix-blur-android:0.9.5-rc05")
    implementation("top.yukonga.miuix.kmp:miuix-squircle-android:0.9.5-rc05")
    implementation("top.yukonga.miuix.kmp:miuix-glass-android:0.9.5-rc05")
}
