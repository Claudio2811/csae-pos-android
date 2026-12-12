// **Sprint Mobile 1 (2026-08-16):** build del modulo :app.
// Single-module por ahora. En Sprint 2 podemos dividir en :data, :domain, :ui.
plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.ksp)
    alias(libs.plugins.hilt)
}

import java.util.Properties
import java.io.FileInputStream

// **Release signing:** keystore.properties NO se commitea (esta en .gitignore).
// Contiene las credenciales del keystore de release. Si el archivo no existe
// (ej: build local sin configurar release), el build sigue funcionando con
// el signing de debug (util para CI sin secrets).
val keystorePropsFile = rootProject.file("app/keystore.properties")
val keystoreProps = Properties().apply {
    if (keystorePropsFile.exists()) {
        load(FileInputStream(keystorePropsFile))
    }
}

// **Port a csae-cloud (2026-10-21):** URL de la API por buildType.
//
// La URL DEBE terminar en "/" (Retrofit lo exige: "api/v1/comensales" se
// resuelve contra "<base>/api/v1/comensales").
//
// Se puede overridear desde la linea de comandos (sin tocar el repo):
//   .\gradlew.bat :app:assembleRelease -PcsaeApiBaseUrl=https://mi-host/
val csaeApiBaseUrl: String = (project.findProperty("csaeApiBaseUrl") as String?)
    ?: "https://csae-cloud.claudiolo2811.workers.dev/"

android {
    // **F60 (2026-08-18, release upgrade):** cl.csae.pos para que el APK
    // haga upgrade in-place sobre la version F60 que el operador ya tiene
    // instalada. Si se cambia a cl.csae.mobile, se instalaria como app paralela.
    namespace = "cl.csae.pos"
    compileSdk = 35

    defaultConfig {
        applicationId = "cl.csae.pos"
        // minSdk 26 = Android 8.0. Cubre 95%+ del mercado y nos da
        // DataStore + WorkManager + encrypcion con hardware.
        minSdk = 26
        targetSdk = 35
        // **F60b (2026-08-18, fix 404 body):** bump versionCode sobre F60 (28)
        // para que Android reconozca el upgrade y mantenga los datos locales
        // (Room cache, DataStore, EncryptedSharedPrefs).
        //
        // **31 (2026-12-11, base local cifrada con SQLCipher):** nuevo bump para
        // que el APK del release firmado por CI se instale como upgrade sobre el
        // que ya esta en las tablets.
        versionCode = 31
        versionName = "2.0.0-csaecloud"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        vectorDrawables { useSupportLibrary = true }

        // **Port a csae-cloud (2026-10-21):** la URL del backend. Antes
        // estaba hardcodeada en AppModule.kt contra el backend Azure
        // (muerto: HTTP 403).
        buildConfigField("String", "API_BASE_URL", "\"$csaeApiBaseUrl\"")

        // **F60b (2026-08-18, abi filter):** ML Kit barhopper (QR scanning)
        // incluye native libs para 4 arquitecturas (~19 MB). Las tablets
        // del casino son arm64-v8a (Android moderno). Filtramos para que
        // el APK final no incluya x86/x86_64 (solo emulador) ni armeabi-v7a
        // (legacy). Ahorra ~14 MB y reduce el tamano de descarga.
        ndk {
            abiFilters += listOf("arm64-v8a")
        }
    }

    // **F60b (2026-08-18, release signing):** configura el signing de release
    // solo si keystore.properties existe. Si no, fallback a debug signing
    // (util para CI sin secret).
    signingConfigs {
        create("release") {
            if (keystorePropsFile.exists()) {
                storeFile = file(keystoreProps["RELEASE_STORE_FILE"] as String)
                storePassword = keystoreProps["RELEASE_STORE_PASSWORD"] as String
                keyAlias = keystoreProps["RELEASE_KEY_ALIAS"] as String
                keyPassword = keystoreProps["RELEASE_KEY_PASSWORD"] as String
            }
        }
    }

    buildTypes {
        release {
            // **F60b (2026-08-18):** R8 minify + shrink para reducir de ~22 MB
            // a ~3 MB. Reglas detalladas en proguard-rules.pro (kotlinx-serialization,
            // Retrofit, Hilt, Compose, CameraX, ML Kit, ZXing, ServiceLocator).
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
        // **Sprint Mobile 1 (2026-08-16):** build type debug apunta al
        // dev environment (Azure dev). En Sprint 2 podemos agregar un
        // buildType "staging" o "demo" para otros casinos.
        debug {
            // Configurado via BuildConfig.API_BASE_URL mas abajo.
        }
    }

    // Habilitar BuildConfig para tener API_BASE_URL segun buildType.
    buildFeatures {
        compose = true
        buildConfig = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }

    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
    }
}

dependencies {
    // AndroidX core
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.activity.compose)

    // Compose
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.material.icons)
    implementation(libs.androidx.navigation.compose)
    debugImplementation(libs.androidx.compose.ui.tooling)

    // Hilt
    implementation(libs.hilt.android)
    ksp(libs.hilt.compiler)
    implementation(libs.androidx.hilt.navigation.compose)
    // **F50:** hilt-work para inyectar dependencias al ConsumoSyncWorker.
    implementation(libs.androidx.hilt.work)
    ksp(libs.androidx.hilt.compiler)

    // Room
    implementation(libs.androidx.room.runtime)
    implementation(libs.androidx.room.ktx)
    // SQLCipher + androidx.sqlite: base local cifrada en reposo.
    implementation(libs.sqlcipher.android)
    implementation(libs.androidx.sqlite.ktx)
    ksp(libs.androidx.room.compiler)

    // DataStore
    implementation(libs.androidx.datastore.preferences)

    // Networking
    implementation(libs.retrofit.core)
    implementation(libs.retrofit.kotlinx.converter)
    implementation(libs.okhttp.core)
    implementation(libs.okhttp.logging)
    implementation(libs.kotlinx.serialization.json)

    // Coroutines
    implementation(libs.kotlinx.coroutines.android)

    // **F50 (2026-08-17, mobile offline-queue):** WorkManager + hilt-work
    // para sincronizar la cola de consumos cuando hay red.
    implementation(libs.androidx.work.runtime.ktx)

    // **F52 (2026-08-17, QR scanning):** CameraX + ML Kit.
    implementation(libs.androidx.camera.camera2)
    implementation(libs.androidx.camera.lifecycle)
    implementation(libs.androidx.camera.view)
    implementation(libs.mlkit.barcode.scanning)

    // Security (EncryptedSharedPreferences / EncryptedFile)
    implementation(libs.androidx.security.crypto)

    // Testing
    testImplementation(libs.junit)
    // **F50 (2026-08-17, mobile offline-queue tests):** MockWebServer +
    // coroutines-test para validar el flujo offline->online end-to-end
    // sin pegarle al backend real.
    testImplementation(libs.mockwebserver)
    testImplementation(libs.kotlinx.coroutines.test)
    androidTestImplementation(libs.androidx.junit)
    androidTestImplementation(libs.androidx.espresso.core)
    androidTestImplementation(platform(libs.androidx.compose.bom))
}
