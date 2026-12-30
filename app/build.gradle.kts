plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

val numero = (System.getenv("GITHUB_RUN_NUMBER") ?: "1").toInt()
val firma: String? = System.getenv("KEYSTORE_FILE")

android {
    namespace = "com.assa.centinela"
    compileSdk = 34
    defaultConfig {
        applicationId = "com.assa.centinela"
        minSdk = 26
        targetSdk = 34
        // Siempre sube, aunque se vuelva a crear el repositorio: así Android acepta actualizar encima.
        versionCode = (System.currentTimeMillis() / 60_000 - 29_453_760).toInt()
        versionName = rootProject.file("version.txt").readText().trim()
        // Número de compilación de GitHub, para saber exactamente qué APK está instalada.
        resValue("string", "compilacion", "$numero")
    }
    signingConfigs {
        if (firma != null) create("fija") {
            storeFile = file(firma)
            storePassword = System.getenv("KEYSTORE_PASSWORD")
            keyAlias = System.getenv("KEY_ALIAS")
            keyPassword = System.getenv("KEYSTORE_PASSWORD")
        }
    }
    buildTypes {
        release {
            isMinifyEnabled = false
            if (firma != null) signingConfig = signingConfigs.getByName("fija")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
    packaging { resources.excludes += listOf("META-INF/versions/**", "META-INF/*.SF", "META-INF/*.DSA",
        "META-INF/*.RSA", "META-INF/DEPENDENCIES", "META-INF/LICENSE*", "META-INF/NOTICE*", "META-INF/OSGI-INF/**") }
    lint { checkReleaseBuilds = false }
}

dependencies {
    implementation("eu.agno3.jcifs:jcifs-ng:2.1.9") // carpeta de red (SMB2/SMB3)
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303")
}
