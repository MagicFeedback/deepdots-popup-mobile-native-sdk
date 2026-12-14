import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import org.jetbrains.kotlin.gradle.plugin.mpp.apple.XCFramework
import org.gradle.api.publish.maven.MavenPublication
import java.util.Properties

plugins {
    alias(libs.plugins.kotlinMultiplatform)
    alias(libs.plugins.androidLibrary)
    alias(libs.plugins.composeMultiplatform)
    alias(libs.plugins.composeCompiler)
    id("maven-publish")
    id("signing")
    alias(libs.plugins.kotlinSerialization)
    alias(libs.plugins.roborazzi)
}

group = providers.gradleProperty("PUBLISHING_GROUP").orNull ?: "com.deepdots"
version = providers.gradleProperty("PUBLISHING_VERSION").orNull ?: "0.1.0"

val localReleaseProperties = Properties().apply {
    val localPropertiesFile = rootProject.file(".gradle/gradle.properties")
    if (localPropertiesFile.isFile) {
        localPropertiesFile.inputStream().use(::load)
    }
}

fun localReleaseProperty(name: String): String? =
    localReleaseProperties.getProperty(name)?.takeIf { it.isNotBlank() }

// GitHub Actions pasa un secret que no existe como cadena VACIA, no como ausente: sin esto
// `SIGNING_KEY_ID=""` llegaba a useInMemoryPgpKeys como id de clave y la firma fallaba con
// "Could not read PGP secret key" (primer release por CI, v0.6.1).
fun String?.nonBlank(): String? = this?.takeIf { it.isNotBlank() }

val ossrhUsername = providers.gradleProperty("ossrhUsername")
    .orElse(providers.environmentVariable("OSSRH_USERNAME"))
    .orNull.nonBlank() ?: localReleaseProperty("ossrhUsername")
val ossrhPassword = providers.gradleProperty("ossrhPassword")
    .orElse(providers.environmentVariable("OSSRH_PASSWORD"))
    .orNull.nonBlank() ?: localReleaseProperty("ossrhPassword")
val signingKeyId = providers.gradleProperty("signing.keyId")
    .orElse(providers.environmentVariable("SIGNING_KEY_ID"))
    .orNull.nonBlank() ?: localReleaseProperty("signing.keyId")
val signingPassword = providers.gradleProperty("signing.password")
    .orElse(providers.environmentVariable("SIGNING_PASSWORD"))
    .orNull.nonBlank() ?: localReleaseProperty("signing.password")
val signingInMemoryKey = providers.gradleProperty("signingInMemoryKey")
    .orElse(providers.environmentVariable("SIGNING_IN_MEMORY_KEY"))
    .orElse(providers.environmentVariable("SIGNING_KEY"))
    .orNull.nonBlank() ?: localReleaseProperty("signingInMemoryKey")
val signingKeyRingFile = providers.gradleProperty("signing.secretKeyRingFile")
    .orNull.nonBlank() ?: localReleaseProperty("signing.secretKeyRingFile")
val skipGradleSigning = providers.gradleProperty("skipGradleSigning")
    .map { it.equals("true", ignoreCase = true) }
    .orElse(false)

// Versión del SDK para `deepdots_sdk` (SdkIdentity): se genera desde PUBLISHING_VERSION en cada
// build, así nunca se desalinea de lo publicado en Maven / SPM.
val generateSdkBuildInfo by tasks.registering {
    val sdkVersion = project.version.toString()
    val outDir = layout.buildDirectory.dir("generated/sdkBuildInfo/commonMain/kotlin")
    inputs.property("version", sdkVersion)
    outputs.dir(outDir)
    doLast {
        val file = outDir.get().file("com/deepdots/sdk/SdkBuildInfo.kt").asFile
        file.parentFile.mkdirs()
        file.writeText(
            """
            |package com.deepdots.sdk
            |
            |// Generado por la tarea `generateSdkBuildInfo` (shared/build.gradle.kts). No editar.
            |internal object SdkBuildInfo {
            |    const val VERSION: String = "$sdkVersion"
            |}
            |""".trimMargin()
        )
    }
}

kotlin {
    val xcf = XCFramework()
    androidTarget { // proper android target registration
        compilerOptions { jvmTarget.set(JvmTarget.JVM_17) }
        publishLibraryVariants("release") // publish the Android release variant
    }
    iosArm64()
    iosSimulatorArm64()
    // removed iosX64 due to missing actuals; rely on arm64 simulator

    // Apply ObjC generics and minimum iOS deployment target to all iOS native binaries
    targets.withType<org.jetbrains.kotlin.gradle.plugin.mpp.KotlinNativeTarget>().configureEach {
        val targetName = name
        if (targetName.startsWith("ios")) {
            binaries.all {
                freeCompilerArgs += listOf("-Xobjc-generics")
                // Solo agregar linkerOpts a targets físicos, no simulador. Ojo: dentro de
                // `binaries.all` el `name` es el del BINARIO (debugTest, releaseFramework…), así
                // que hay que mirar el del target o el flag se cuela en el simulador y `ld` falla
                // con "unknown options: -mios-version-min".
                if (!targetName.contains("Simulator", ignoreCase = true)) {
                    linkerOpts("-mios-version-min=13.0")
                }
            }
            binaries.framework {
                baseName = "DeepdotsSDK"
                isStatic = true
                xcf.add(this)
            }
        }
    }

    sourceSets {
        val androidMain by getting {
            dependencies {
                implementation(libs.androidx.activity.compose)
                // Use explicit dependency to avoid catalog parse issues
                implementation("io.coil-kt:coil-compose:2.7.0")
                implementation(libs.ktor.client.okhttp)
                implementation(libs.androidx.recyclerview)
                // Ciclo de vida automático (ON_START/ON_STOP del proceso).
                implementation(libs.androidx.lifecycle.process)
                // Pantallas por Fragment solo si la app ya trae androidx.fragment.
                compileOnly(libs.androidx.fragment)
            }
        }
        val commonMain by getting {
            kotlin.srcDir(generateSdkBuildInfo)
            dependencies {
                implementation(compose.runtime)
                implementation(compose.foundation)
                implementation(compose.material3)
                implementation(compose.ui)
                implementation(compose.components.resources)
                implementation(compose.components.uiToolingPreview)
                implementation(libs.androidx.lifecycle.viewmodelCompose)
                implementation(libs.androidx.lifecycle.runtimeCompose)
                // Ktor client + serialization
                implementation(libs.ktor.client.core)
                implementation(libs.ktor.client.content.negotiation)
                implementation(libs.ktor.serialization.kotlinx.json)
                implementation(libs.kotlinx.serialization.json)
            }
        }
        // Add iOS Ktor engine directly to platform source sets
        val iosArm64Main by getting {
            dependencies { implementation(libs.ktor.client.darwin) }
        }
        val iosSimulatorArm64Main by getting {
            dependencies { implementation(libs.ktor.client.darwin) }
        }
        // Remove fragile dependsOn wiring
        // val iosMain by getting { dependencies { implementation(libs.ktor.client.darwin) } }
        // val iosArm64Main by getting { dependsOn(iosMain) }
        // val iosSimulatorArm64Main by getting { dependsOn(iosMain) }
        commonTest.dependencies { implementation(libs.kotlin.test) }
        // ReleaseContractTest lee InitOptions por reflexión para generar release/config.schema.json.
        val androidUnitTest by getting {
            dependencies {
                implementation(kotlin("reflect"))
                // Pruebas de UI en la JVM (DD-269 toques de dedo, DD-270 capturas por tamaño):
                // Compose de verdad sobre Robolectric, sin emulador.
                implementation(libs.robolectric)
                implementation(libs.compose.ui.test.junit4)
                implementation(libs.roborazzi)
                implementation(libs.roborazzi.compose)
                implementation(libs.roborazzi.rule)
            }
        }
        // DD-273: las comprobaciones clave del popup en dispositivos reales (Firebase Test Lab) y
        // en el emulador. Las mismas que DD-269/DD-270, pero con el WebView de verdad y el survey
        // «SDK Test App · Simple» de DEV. Dispositivos: testlab/devices.yml.
        val androidInstrumentedTest by getting {
            dependencies {
                implementation(libs.androidx.test.runner)
                implementation(libs.androidx.testExt.junit)
                implementation(libs.compose.ui.test.junit4)
                implementation(libs.kotlin.test)
            }
        }
    }

    // Configure iOS frameworks
    // (Removed duplicate configuration to avoid creating the same framework twice)
}

android {
    namespace = "com.deepdots.sdk"
    compileSdk = libs.versions.android.compileSdk.get().toInt()
    defaultConfig {
        minSdk = libs.versions.android.minSdk.get().toInt()
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        // Viajan dentro del AAR y R8 las aplica en la app del cliente.
        consumerProguardFiles("consumer-rules.pro")
    }
    testOptions {
        unitTests { isIncludeAndroidResources = true }
        // APK de las pruebas en dispositivo (DD-273): sin esto sale con targetSdk = minSdk y
        // Android 14+ abre el aviso "app para una versión antigua", que se queda el foco.
        targetSdk = libs.versions.android.targetSdk.get().toInt()
    }
    packaging { resources { excludes += "/META-INF/{AL2.0,LGPL2.1}" } }
    buildTypes { getByName("release") { isMinifyEnabled = false }; getByName("debug") { } }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }

    sourceSets.getByName("main") {
        assets.srcDirs("src/androidMain/assets")
    }
}

// Configuración de toolchain Java para asegurar JDK 17
java {
    toolchain {
        languageVersion.set(JavaLanguageVersion.of(17))
    }
}

dependencies {
    debugImplementation(compose.uiTooling)
    debugImplementation(libs.compose.ui.test.manifest)
}

val copyAarToDist by tasks.registering(Copy::class) {
    dependsOn(tasks.named("assembleRelease"))
    from(layout.buildDirectory.file("outputs/aar/shared-release.aar"))
    into(rootProject.layout.projectDirectory.dir("dist/android"))
}

val copyIosFrameworksToDist by tasks.registering(Copy::class) {
    dependsOn(tasks.named("assemble"))
    from(layout.buildDirectory.dir("bin")) {
        include("iosArm64/releaseFramework/**")
        include("iosSimulatorArm64/releaseFramework/**")
    }
    into(rootProject.layout.projectDirectory.dir("dist/ios"))
}

tasks.register("buildSdkDist") {
    group = "distribution"
    description = "Builds Android AAR and iOS frameworks and copies them to dist/"
    dependsOn(copyAarToDist, copyIosFrameworksToDist)
}

// ReleaseContractTest lee release/ (manifiesto, schema y fixtures): sin declararlo como entrada,
// la caché de Gradle daría el test por bueno aunque esos ficheros cambien.
tasks.withType<Test>().configureEach {
    inputs.dir(rootProject.layout.projectDirectory.dir("release"))
        .withPropertyName("releaseContract")
        .withPathSensitivity(PathSensitivity.RELATIVE)
    inputs.property("updateReleaseSchema", providers.environmentVariable("UPDATE_RELEASE_SCHEMA").orElse(""))
}

// Simulador de los tests de iOS: `-PiosTestDevice=<nombre o UDID>`. Sin la propiedad decide el
// plugin de Kotlin; en CI se pasa el UDID de un iPhone que exista en el runner, para que el
// release no dependa de qué modelos trae cada imagen de macOS.
providers.gradleProperty("iosTestDevice").orNull?.takeIf { it.isNotBlank() }?.let { testDevice ->
    tasks.withType<org.jetbrains.kotlin.gradle.targets.native.tasks.KotlinNativeSimulatorTest>().configureEach {
        device.set(testDevice)
    }
}

// Eliminar tareas automáticas de descarga; usaremos vendorización manual mediante scripts

publishing {
    publications {
        withType<MavenPublication>().configureEach {
            groupId = project.group.toString()
            artifactId = "shared-${name.replace("Publication", "").lowercase()}"
            version = project.version.toString()

            pom {
                name.set("Deepdots SDK")
                description.set("Deepdots Popup SDK - Kotlin Multiplatform library for Android and iOS")
                url.set("https://github.com/MagicFeedback/deepdots-popup-mobile-native-sdk")
                licenses {
                    license {
                        name.set("The Apache License, Version 2.0")
                        url.set("https://www.apache.org/licenses/LICENSE-2.0.txt")
                    }
                }
                scm {
                    connection.set("scm:git:https://github.com/MagicFeedback/deepdots-popup-mobile-native-sdk.git")
                    developerConnection.set("scm:git:ssh://git@github.com:MagicFeedback/deepdots-popup-mobile-native-sdk.git")
                    url.set("https://github.com/MagicFeedback/deepdots-popup-mobile-native-sdk")
                }
                developers {
                    developer {
                        id.set("deepdots")
                        name.set("Deepdots Team")
                        url.set("https://deepdots.com")
                    }
                }
            }
        }
    }

    repositories {
        maven {
            name = "ReleaseStaging"
            url = uri(rootProject.layout.buildDirectory.dir("release-staging-repo"))
        }

        maven {
            name = "OSSRH"
            url = uri("https://ossrh-staging-api.central.sonatype.com/service/local/staging/deploy/maven2/")

            credentials {
                username = ossrhUsername
                password = ossrhPassword
            }
        }
    }
}

// Signing con GPG (macOS friendly, funciona en CI)
signing {
    if (skipGradleSigning.get()) {
        logger.lifecycle("Gradle publication signing disabled via -PskipGradleSigning=true.")
        return@signing
    }

    val inMemoryKey = signingInMemoryKey
    val keyPath = signingKeyRingFile
    val keyPassword = signingPassword

    if (!inMemoryKey.isNullOrBlank() && !keyPassword.isNullOrBlank()) {
        useInMemoryPgpKeys(signingKeyId, inMemoryKey, keyPassword)
        sign(publishing.publications)
    } else if (!keyPath.isNullOrBlank() && !keyPassword.isNullOrBlank()) {
        useInMemoryPgpKeys(file(keyPath).readText(), keyPassword)
        sign(publishing.publications)
    } else {
        logger.lifecycle(
            "PGP signing not configured. Set signingInMemoryKey/SIGNING_KEY or signing.secretKeyRingFile plus signing.password."
        )
    }
}

// Removed CocoaPods podspec generation: using SPM binary distribution for iOS

tasks.register("publishToMavenCentral") {
    group = "publishing"
    description = "Publishes all publications to OSSRH staging (Maven Central)."
    doFirst {
        check(!ossrhUsername.isNullOrBlank() && !ossrhPassword.isNullOrBlank()) {
            "Missing OSSRH credentials. Set ossrhUsername/ossrhPassword or OSSRH_USERNAME/OSSRH_PASSWORD."
        }
    }
    dependsOn("publishAllPublicationsToOSSRHRepository")
}
