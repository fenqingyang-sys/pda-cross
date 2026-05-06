plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.compose)
    alias(libs.plugins.compose.compiler)
}

kotlin {
    jvmToolchain(21)
}

dependencies {
    implementation(project(":core:codec"))
    implementation(project(":core:crypto"))
    implementation(project(":core:iso8583"))
    implementation(project(":core:emvtlv"))
    implementation(project(":core:nac"))
    implementation(project(":core:storage"))
    implementation(project(":core:transport"))
    implementation(compose.desktop.currentOs)
    implementation(compose.material3)
    implementation(compose.materialIconsExtended)
    implementation(libs.kotlinx.coroutines.core)
    implementation(libs.kotlinx.coroutines.swing)
    implementation(libs.slf4j.api)
    runtimeOnly(libs.slf4j.simple)
    implementation(libs.jserialcomm)

    testImplementation(libs.kotest.runner.junit5)
    testImplementation(libs.kotest.assertions.core)
    testImplementation(libs.kotest.property)
    testImplementation(libs.mockk)
}

compose.desktop {
    application {
        mainClass = "cross.pda.app.MainKt"
        nativeDistributions {
            // jpackage cannot cross-compile: build Dmg on macOS, Msi on Windows.
            // Listing both formats lets each host produce its native installer
            // without editing this file.
            targetFormats(
                org.jetbrains.compose.desktop.application.dsl.TargetFormat.Dmg,
                org.jetbrains.compose.desktop.application.dsl.TargetFormat.Msi,
            )
            packageName = "PDA Cross"
            packageVersion = "1.0.0"
            modules("java.sql")
            macOS {
                bundleID = "cross.pda.app"
                iconFile.set(project.file("icon/PdaCross.icns"))
            }
            windows {
                menuGroup = "PDA Cross"
                upgradeUuid = "8d2c7bd6-3a7e-4b82-94d5-8c2a2c9a4f01"
            }
        }
    }
}

tasks.test {
    useJUnitPlatform()
}
