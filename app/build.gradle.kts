plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.borba.gravador"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.borba.gravador"
        minSdk = 26
        targetSdk = 34
        versionCode = 8
        versionName = "1.4"
    }

    // Assinatura fixa: a chave vem dos Secrets do GitHub na hora de
    // compilar. Sem isso cada compilacao assinava com uma chave
    // diferente e o Android recusava instalar por cima da anterior.
    signingConfigs {
        create("release") {
            val caminhoChave = System.getenv("KEYSTORE_PATH")
            if (!caminhoChave.isNullOrBlank()) {
                storeFile = file(caminhoChave)
                storePassword = System.getenv("KEYSTORE_PASSWORD")
                keyAlias = System.getenv("KEY_ALIAS")
                keyPassword = System.getenv("KEY_PASSWORD")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            signingConfig = signingConfigs.getByName("release")
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }
}

dependencies {
    implementation("androidx.core:core-ktx:1.13.1")
}
