import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
}

android {
    namespace = "io.github.mak45.cadre"
    compileSdk = 36

    defaultConfig {
        applicationId = "io.github.mak45.cadre"
        minSdk = 23
        targetSdk = 28 // volontaire : au-delà, Android interdit l'accès direct à la carte SD
        versionCode = 1
        versionName = "0.1.0"
    }

    // La clé livrée avec le projet est publique : pratique, car toute version compilée met à jour la précédente.
    // Pour ta propre clé, crée keystore.properties à la racine (fichier, motDePasse, alias).
    signingConfigs {
        create("cadre") {
            val personal = rootProject.file("keystore.properties")
            if (personal.exists()) {
                val key = Properties().apply { personal.inputStream().use(::load) }
                storeFile = rootProject.file(key.getProperty("fichier"))
                storePassword = key.getProperty("motDePasse")
                keyAlias = key.getProperty("alias")
                keyPassword = key.getProperty("motDePasse")
            } else {
                storeFile = file("cle-dev.keystore")
                storePassword = "cadre-dev"
                keyAlias = "cadre"
                keyPassword = "cadre-dev"
            }
        }
    }

    buildTypes {
        debug {
            signingConfig = signingConfigs["cadre"]
        }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs["cadre"]
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_1_8
        targetCompatibility = JavaVersion.VERSION_1_8
    }

    lint {
        abortOnError = true
        checkDependencies = true
        disable += "ExpiredTargetSdkVersion" // règle du Play Store, sans objet ici
    }

    testOptions {
        unitTests.isIncludeAndroidResources = true
    }
}

dependencies {
    implementation(project(":core"))
    testImplementation(libs.junit)
    testImplementation(libs.robolectric)
}
