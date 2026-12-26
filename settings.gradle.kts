pluginManagement {
    val libfdxVersion = providers.gradleProperty("libfdxVersion").get()
    val localRepository = providers.environmentVariable("LIBFDX_MAVEN_REPOSITORY").orNull

    plugins {
        id("io.github.libfdx") version libfdxVersion
    }
    repositories {
        if (!localRepository.isNullOrBlank()) {
            maven {
                url = file(localRepository).toURI()
                content { includeGroup("io.github.libfdx") }
            }
        }
        mavenCentral()
        maven {
            url = uri("https://central.sonatype.com/repository/maven-snapshots/")
            mavenContent { snapshotsOnly() }
        }
        gradlePluginPortal()
    }
}

dependencyResolutionManagement {
    val localRepository = providers.environmentVariable("LIBFDX_MAVEN_REPOSITORY").orNull
    repositories {
        if (!localRepository.isNullOrBlank()) {
            maven {
                url = file(localRepository).toURI()
                content { includeGroup("io.github.libfdx") }
            }
        }
        mavenCentral()
        maven {
            url = uri("https://central.sonatype.com/repository/maven-snapshots/")
            mavenContent { snapshotsOnly() }
        }
    }
    versionCatalogs {
        create("libs") {
            version("libfdx", providers.gradleProperty("libfdxVersion").get())
        }
    }
}

rootProject.name = "cedar-inlet"

include(":core")
include(":art")
include(":platform:desktop")
include(":platform:web")
