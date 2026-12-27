import java.io.ByteArrayOutputStream
import java.io.OutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Properties
import java.util.TimeZone
import javax.inject.Inject

plugins {
    alias(libs.plugins.android.application)
}

/** L'heure du dernier commit, en secondes depuis 1970. Zéro sans Git, ou dans une archive du projet : elle doit se compiler aussi. */
abstract class LastCommit : ValueSource<Long, LastCommit.Parameters> {
    interface Parameters : ValueSourceParameters {
        val project: DirectoryProperty
    }

    @get:Inject
    abstract val commands: ExecOperations

    override fun obtain(): Long = try {
        val output = ByteArrayOutputStream()
        commands.exec {
            workingDir = parameters.project.get().asFile
            commandLine("git", "log", "-1", "--format=%ct")
            standardOutput = output
            errorOutput = OutputStream.nullOutputStream()
        }
        output.toString().trim().toLong()
    } catch (_: Exception) {
        0
    }
}

val committedAt = providers.of(LastCommit::class) { parameters.project = rootDir }.get()

android {
    namespace = "io.github.mak45.cadre"
    compileSdk = 36

    defaultConfig {
        applicationId = "io.github.mak45.cadre"
        minSdk = 23
        targetSdk = 28 // volontaire : au-delà, Android interdit l'accès direct à la carte SD
        // Le cadre compare ce numéro à celui de la dernière version publiée. Il grandit tout seul, et tient dans un entier.
        versionCode = (committedAt / 10).toInt().coerceAtLeast(1)
        versionName = SimpleDateFormat("yyyy.MM.dd.HHmm").apply { timeZone = TimeZone.getTimeZone("UTC") }.format(Date(committedAt * 1000))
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
