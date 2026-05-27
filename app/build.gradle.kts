plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.compose)
    alias(libs.plugins.compose.compiler)
}

val nativePackageName = "PDA Cross"
val nativePackageVersion = "1.0.0"
val nativeDmgName = "$nativePackageName-$nativePackageVersion.dmg"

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
        buildTypes.release.proguard {
            // 7.2.2 (Compose 1.7.3 default) only reads up to class v62 (Java 18);
            // our modules compile to v65 under jvmToolchain(21). 7.5+ handles 21.
            version.set("7.5.0")
            // Shrinking alone strips the unused material-icons-extended classes
            // (the bulk of the savings). The optimizer rewrites parameter and
            // return types of lambdas/inline funs in kotlinx.coroutines and
            // compose-runtime in ways that produce VerifyError at runtime, so
            // we keep optimization off.
            optimize.set(false)
            obfuscate.set(false)
            configurationFiles.from(project.file("compose-desktop.pro"))
        }
        nativeDistributions {
            // jpackage cannot cross-compile: build Dmg on macOS, Msi on Windows.
            // Listing both formats lets each host produce its native installer
            // without editing this file.
            targetFormats(
                org.jetbrains.compose.desktop.application.dsl.TargetFormat.Dmg,
                org.jetbrains.compose.desktop.application.dsl.TargetFormat.Msi,
            )
            packageName = nativePackageName
            packageVersion = nativePackageVersion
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

// Drop non-(macOS/aarch64) sqlite-jdbc native binaries from the staged
// release bundle. The fat jar carries ~22MB of natives for 24 platforms;
// our macOS arm64 dmg only needs Mac/aarch64/libsqlitejdbc.dylib.
tasks.matching { it.name == "createReleaseDistributable" }.configureEach {
    doLast {
        val appContents = layout.buildDirectory
            .dir("compose/binaries/main-release/app/PDA Cross.app/Contents/app")
            .get().asFile
        val sqliteJar = appContents.listFiles { f ->
            f.name.startsWith("sqlite-jdbc") && f.name.endsWith(".jar")
        }?.firstOrNull() ?: return@doLast
        exec {
            workingDir = sqliteJar.parentFile
            isIgnoreExitValue = true
            commandLine(
                "zip", "-q", "-d", sqliteJar.name,
                "org/sqlite/native/FreeBSD/*",
                "org/sqlite/native/Linux/*",
                "org/sqlite/native/Linux-Android/*",
                "org/sqlite/native/Linux-Musl/*",
                "org/sqlite/native/Windows/*",
                "org/sqlite/native/Mac/x86_64/*",
            )
        }
    }
}

tasks.matching { it.name == "packageDmg" }.configureEach {
    val source = layout.buildDirectory.file("compose/binaries/main/dmg/$nativeDmgName")
    val target = rootProject.layout.projectDirectory.asFile.parentFile.resolve(nativeDmgName)

    inputs.file(source)
    outputs.file(target)

    doLast {
        val sourceFile = source.get().asFile
        check(sourceFile.isFile) {
            "DMG not found: ${sourceFile.absolutePath}"
        }
        sourceFile.copyTo(target, overwrite = true)
        println("DMG ready: ${target.absolutePath}")
    }
}
