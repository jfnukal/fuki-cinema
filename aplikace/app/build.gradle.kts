plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.parcelize")
}

// Číslo verze dává sestavení na GitHubu, aby každá další verze byla vyšší.
val cislo = System.getenv("CISLO_VERZE")?.toInt() ?: 1
// Podpisový klíč je jen v tajemstvích GitHubu, nikdy v repozitáři.
val klic = System.getenv("KLIC_SOUBOR")?.takeIf { it.isNotBlank() }

android {
    namespace = "cz.fuki.kino"
    compileSdk = 36

    defaultConfig {
        applicationId = "cz.fuki.kino"
        minSdk = 23
        // Schválně 23: aplikace je jen pro projektor s Androidem 6.
        targetSdk = 23
        versionCode = cislo
        versionName = "0.$cislo"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }
    buildFeatures { aidl = true; buildConfig = true }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    signingConfigs {
        if (klic != null) create("fuki") {
            storeFile = file(klic)
            storePassword = System.getenv("KLIC_HESLO")
            keyAlias = "fuki-kino"
            keyPassword = System.getenv("KLIC_HESLO")
        }
    }
    buildTypes {
        getByName("release") {
            isMinifyEnabled = false
            signingConfig = signingConfigs.getByName(if (klic != null) "fuki" else "debug")
        }
    }
    lint { checkReleaseBuilds = false }
}

dependencies {
    implementation("androidx.annotation:annotation:1.9.1")
    // Přehrávač videí na pozadí, stejný základ má i Plex. Umí opakovat bez zaseknutí.
    implementation("androidx.media3:media3-exoplayer:1.8.0")
    // Živé vysílání (HLS). Stejná verze jako přehrávač.
    implementation("androidx.media3:media3-exoplayer-hls:1.8.0")
    // Chráněné vysílání ČT (DASH s Widevine). Zatím ho pouští jen Zkouška TV.
    implementation("androidx.media3:media3-exoplayer-dash:1.8.0")
    // Jen výpočet QR kódu, žádný foťák.
    implementation("com.google.zxing:core:3.5.3")
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303")
    androidTestImplementation("androidx.test:runner:1.6.2")
    androidTestImplementation("androidx.test:rules:1.6.1")
    androidTestImplementation("androidx.test.ext:junit:1.2.1")
}
