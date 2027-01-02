// Módulo Kotlin sem Android: modelos, sincronização e a ligação à lógica em Rust (../../rust/nucleo e ../../rust/android).
// Compila e testa em qualquer JVM com o Rust instalado: ./gradlew :core:test
plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.kotlin.serialization)
}

java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
    }
}

dependencies {
    api(libs.kotlinx.coroutines.core)
    api(libs.kotlinx.serialization.json)
    testImplementation(kotlin("test"))
    testImplementation(libs.junit.jupiter)
    testImplementation(libs.kotlinx.coroutines.test)
    testRuntimeOnly(libs.junit.platform.launcher)
}

// A biblioteca em Rust para a máquina onde correm os testes (a do telemóvel é feita por rust/compilar-android.sh).
val rust = rootProject.file("../rust")
val bibliotecaRust = tasks.register<Exec>("bibliotecaRust") {
    description = "Compila a lógica em Rust para os testes."
    workingDir = rust
    commandLine("cargo", "build", "--locked", "-p", "bigorna-android")
    outputs.file(rust.resolve("target/debug/${System.mapLibraryName("bigorna")}"))
    outputs.upToDateWhen { false } // o cargo sabe melhor do que o Gradle se há alguma coisa para compilar
}

tasks.test {
    useJUnitPlatform()
    // Os testes dependem também da biblioteca e dos dois servidores: repetem-se quando algum muda.
    inputs.files(bibliotecaRust, rootProject.file("../server.py"), rootProject.file("../bin/bigorna-servidor"))
    systemProperty("java.library.path", rust.resolve("target/debug").path)
}
