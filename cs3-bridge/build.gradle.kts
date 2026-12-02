plugins {
    kotlin("jvm")
    application
}

application {
    mainClass.set("com.ruststream.cs3.BridgeMainKt")
}

dependencies {
    implementation(project(":library"))
    implementation("de.femtopedia.dex2jar:dex-translator:2.4.25")
    implementation(libs.jackson.module.kotlin)
    implementation(libs.kotlinx.coroutines.core)
}
