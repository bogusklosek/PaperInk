plugins {
    id("dev.klosek.paperink.kotlin-conventions")
    id("dev.klosek.paperink.publishing")
}

dependencies {
    api(libs.slf4j.api)
    implementation(libs.snakeyaml)
    testImplementation(kotlin("test"))
}

tasks.test {
    useJUnitPlatform()
    environment("PAPERINK_TEST_PORT", "25570")
}