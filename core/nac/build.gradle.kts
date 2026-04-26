plugins {
    alias(libs.plugins.kotlin.jvm)
}

kotlin {
    jvmToolchain(21)
}

dependencies {
    implementation(project(":core:codec"))
    implementation(project(":core:iso8583"))
    implementation(project(":core:storage"))
    implementation(project(":core:crypto"))
    implementation(project(":core:emvtlv"))
    testImplementation(libs.kotest.runner.junit5)
    testImplementation(libs.kotest.assertions.core)
}

tasks.test {
    useJUnitPlatform()
}
