import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
}

// Chave de assinatura da versão para instalar (fora do repositório, que é público).
// Caminho do keystore.properties: -Pbigorna.assinatura=/caminho/keystore.properties ou variável BIGORNA_ASSINATURA.
val ficheiroAssinatura: File? = (findProperty("bigorna.assinatura") as String? ?: System.getenv("BIGORNA_ASSINATURA"))
    ?.let { file(it) }?.takeIf { it.isFile }
val assinatura = ficheiroAssinatura?.let { f ->
    Properties().apply { f.inputStream().use { load(it) } } to f.parentFile
}

android {
    namespace = "pt.bigorna.app"
    compileSdk = 37

    defaultConfig {
        applicationId = "pt.bigorna.app"
        minSdk = 26
        targetSdk = 36
        versionCode = 3
        versionName = "1.0.1"
    }

    signingConfigs {
        if (assinatura != null) {
            create("bigorna") {
                val (p, pasta) = assinatura
                storeFile = File(pasta, p.getProperty("storeFile"))
                storePassword = p.getProperty("storePassword")
                keyAlias = p.getProperty("keyAlias")
                keyPassword = p.getProperty("keyPassword")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            // Com a chave da BIGorna quando indicada; senão a de depuração (só para testes no Android Studio).
            signingConfig = signingConfigs.findByName("bigorna") ?: signingConfigs.getByName("debug")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
    }

    packaging {
        resources.excludes += "/META-INF/{AL2.0,LGPL2.1}"
    }
}

dependencies {
    implementation(project(":core"))

    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.core.splashscreen)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.lifecycle.process)
    implementation(libs.kotlinx.coroutines.android)

    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.ui.graphics)
    implementation(libs.compose.foundation)
    implementation(libs.compose.material3)
    implementation(libs.compose.material.icons)
    implementation(libs.compose.ui.tooling.preview)
    debugImplementation(libs.compose.ui.tooling)
}
