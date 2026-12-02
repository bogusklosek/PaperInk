plugins {
    id("dev.klosek.paperink.kotlin-conventions")
    id("dev.klosek.paperink.publishing")
}

dependencies {
    api(project(":paperink-core"))
    compileOnly(libs.paper.api)
}
