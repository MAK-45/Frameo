import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.kotlin.jvm)
}

// Java 8 seulement : une fonction plus récente compilerait ici, puis ferait planter le cadre.
java {
    sourceCompatibility = JavaVersion.VERSION_1_8
    targetCompatibility = JavaVersion.VERSION_1_8
}

kotlin {
    compilerOptions {
        jvmTarget = JvmTarget.JVM_1_8
        freeCompilerArgs.add("-Xjdk-release=1.8")
    }
}

dependencies {
    compileOnly(libs.android.json)
    testImplementation(libs.android.json)
    testImplementation(libs.junit)
    testImplementation(libs.zxing)
}

tasks.register<JavaExec>("devServer") {
    description = "Ouvre la télécommande dans un navigateur du PC, avec un faux cadre."
    group = "application"
    mainClass = "io.github.mak45.cadre.DevServerKt"
    classpath = sourceSets.test.get().runtimeClasspath
}
