plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.dfirzen.noctube"
    compileSdk = 35
    buildToolsVersion = "35.0.0"

    defaultConfig {
        applicationId = "com.dfirzen.noctube"
        minSdk = 26
        targetSdk = 35
        versionCode = 10
        versionName = "0.4.4"

        ndk {
            abiFilters += listOf("arm64-v8a", "armeabi-v7a")
        }
    }

    // Assinatura debug estável: se a keystore compartilhada existir em
    // workspace/tools (fora do repositório), todos os builds da Kaguya saem
    // com a mesma assinatura e instalam por cima. Sem ela, vale a padrão.
    val stableDebugKeystore = file("../../../tools/noctube-debug.keystore")
    if (stableDebugKeystore.exists()) {
        signingConfigs.getByName("debug") {
            storeFile = stableDebugKeystore
            storePassword = "android"
            keyAlias = "androiddebugkey"
            keyPassword = "android"
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }

    packaging {
        jniLibs {
            // O youtubedl-android executa binários (python/yt-dlp/ffmpeg)
            // extraídos das libs nativas; precisa do empacotamento legado.
            useLegacyPackaging = true
        }
    }
}

dependencies {
    implementation("io.github.junkfood02.youtubedl-android:library:0.18.1")
    implementation("io.github.junkfood02.youtubedl-android:ffmpeg:0.18.1")
    // Já vinha transitivo (runtime) da biblioteca; declarado para usar o FileProvider.
    implementation("androidx.core:core-ktx:1.8.0")
}
