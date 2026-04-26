plugins {
    alias(libs.plugins.kotlin.jvm)
}

kotlin {
    jvmToolchain(21)
}

dependencies {
    implementation(project(":core:nac"))
    // BouncyCastle moved from testImplementation → implementation in this
    // wave: DevKeystore now generates the dev/self-signed PKCS12 used by
    // SSL listeners. The ~3 MB ship cost is acceptable for a desktop tool.
    implementation(libs.bouncycastle.prov)
    implementation(libs.bouncycastle.pkix)
    testImplementation(libs.kotest.runner.junit5)
    testImplementation(libs.kotest.assertions.core)
    testImplementation(libs.kotest.property)
}

tasks.test {
    useJUnitPlatform()
}
