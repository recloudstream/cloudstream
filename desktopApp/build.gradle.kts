import org.jetbrains.compose.desktop.application.dsl.TargetFormat

plugins {
    alias(libs.plugins.kotlin.multiplatform)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.compose.multiplatform)
    alias(libs.plugins.compose.compiler)
}

kotlin {
    jvm {}

    sourceSets {
        all {
            languageSettings {
                optIn("com.lagradost.cloudstream3.InternalAPI")
                optIn("com.lagradost.cloudstream3.Prerelease")
            }
        }

        commonMain.dependencies {
            implementation(libs.compose.resources)
        }

        jvmMain.dependencies {
            implementation(libs.bundles.compose)
            implementation(libs.kotlinx.coroutines.core)
            implementation(libs.kotlinx.coroutines.swing)
            implementation(libs.kotlinx.collections.immutable)
            implementation(libs.kotlinx.serialization.json)
            implementation(libs.kotlinx.datetime)
            implementation(libs.ktor.client.java)
            implementation(libs.nicehttp)
            implementation(libs.jackson.module.kotlin)
            implementation("com.google.code.gson:gson:2.11.0")
            implementation(libs.coil.network.ktor3)
            implementation("de.femtopedia.dex2jar:dex-translator:2.4.39")
            implementation(compose.desktop.currentOs) {
                // compose.desktop.currentOs imports the wrong material 2, so we exclude it
                exclude(group = "org.jetbrains.compose.material", module = "material")
            }
            implementation(project(":shared"))
            implementation(project(":library"))
        }

        jvmTest.dependencies {
            implementation(libs.kotlin.test)
            implementation(libs.kotlinx.coroutines.test)
        }
    }
}

compose.resources {
    publicResClass = false
    packageOfResClass = "com.lagradost.cloudstream4.desktop.generated.resources"
    generateResClass = always
}

// java.lang.System::load has been called by org.jetbrains.skiko.LibraryLoader in an unnamed module
tasks.withType<JavaExec> {
    jvmArgs("--enable-native-access=ALL-UNNAMED")
}

compose.desktop {
    application {
        mainClass = "com.lagradost.cloudstream4.MainKt"
        jvmArgs("--enable-native-access=ALL-UNNAMED")

        nativeDistributions {
            targetFormats(TargetFormat.Msi, TargetFormat.Exe, TargetFormat.Dmg, TargetFormat.Deb)
            packageName = "CloudStream"
            packageVersion = "4.9.1"
            description = "CloudStream Desktop - Cross-platform media discovery and streaming client"
            vendor = "CloudStream"
            copyright = "Copyright (C) CloudStream (GPL-3.0)"
            includeAllModules = false
            modules(
                "java.base",
                "java.desktop",
                "java.instrument",
                "java.logging",
                "java.management",
                "java.naming",
                "java.net.http",
                "java.prefs",
                "java.scripting",
                "java.security.sasl",
                "java.sql",
                "java.xml",
                "jdk.charsets",
                "jdk.crypto.cryptoki",
                "jdk.crypto.ec",
                "jdk.localedata",
                "jdk.unsupported",
                "jdk.unsupported.desktop",
                "jdk.zipfs",
            )

            val iconsRoot = project.file("src/desktop-icons")
            macOS {
                bundleID = "com.lagradost.cloudstream4"
            }
            windows {
                iconFile.set(iconsRoot.resolve("icon-windows.ico"))
                menuGroup = "CloudStream"
                dirChooser = true
                perUserInstall = true
                shortcut = true
                upgradeUuid = "7e41a2b9-9f56-4d8a-8c34-6b8e0d12a4f5"
                exePackageVersion = "4.9.1"
                msiPackageVersion = "4.9.1"
            }
            linux {
                iconFile.set(iconsRoot.resolve("icon-linux.png"))
                menuGroup = "AudioVideo"
                packageName = "cloudstream"
            }
        }
    }
}