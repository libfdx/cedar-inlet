import java.util.Properties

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
        google()
        mavenCentral()
        maven {
            url = uri("https://central.sonatype.com/repository/maven-snapshots/")
            mavenContent { snapshotsOnly() }
        }
        gradlePluginPortal()
    }
}

val localProperties = Properties()
providers.fileContents(layout.settingsDirectory.file("local.properties")).asText.orNull?.let { contents ->
    localProperties.load(contents.reader())
}

val localBuild = (gradle.startParameter.projectProperties["localBuild"]
    ?: localProperties.getProperty("localBuild")
    ?: providers.gradleProperty("localBuild").orNull).toBoolean()

val libfdx = file("../libfdx")
val libfdxPlugin = libfdx.resolve("libfdx/tools/gradle-plugin")
if (localBuild && libfdx.resolve("settings.gradle.kts").isFile &&
    libfdxPlugin.resolve("settings.gradle.kts").isFile
) {
    includeBuild(libfdxPlugin)
    includeBuild(libfdx) {
        dependencySubstitution {
            fun substituteLibfdx(artifact: String, path: String) {
                substitute(module("io.github.libfdx:$artifact")).using(project(":libfdx:$path"))
            }

            substituteLibfdx("application", "framework:application")
            substituteLibfdx("asset_manager", "framework:assets:manager")
            substituteLibfdx("g3d", "framework:g3d")
            substituteLibfdx("ui_kit", "framework:ui-kit")
            substituteLibfdx("graphics_effects", "extensions:graphics:effects")
            substituteLibfdx("graphics_impostors", "extensions:graphics:impostors")
            substituteLibfdx("graphics_planar_reflections", "extensions:graphics:planar-reflections")
            substituteLibfdx("graphics_terrain", "extensions:graphics:terrain")
            substituteLibfdx("graphics_visibility", "extensions:graphics:visibility")
            substituteLibfdx("graphics_water", "extensions:graphics:water")
            substituteLibfdx("graphics_wind", "extensions:graphics:wind")

            substituteLibfdx("backend_android", "backends:android")
            substituteLibfdx("backend_desktop", "backends:desktop")
            substituteLibfdx("backend_desktop_cpp", "backends:desktop_cpp")
            substituteLibfdx("backend_web", "backends:web")
            substituteLibfdx("gl_desktop", "framework:providers:graphics:gl:platform:desktop")
            substituteLibfdx("gl_web", "framework:providers:graphics:gl:platform:web")
            substituteLibfdx("vulkan_android_jni", "framework:providers:graphics:vulkan:platform:android_jni")
            substituteLibfdx("vulkan_desktop", "framework:providers:graphics:vulkan:platform:desktop")
            substituteLibfdx("wgpu_core", "framework:providers:graphics:wgpu:core")
            substituteLibfdx("wgpu_desktop_ffm", "framework:providers:graphics:wgpu:platform:desktop_ffm")
            substituteLibfdx("wgpu_web", "framework:providers:graphics:wgpu:platform:web")

            substituteLibfdx("tools_font", "tools:font")
            substituteLibfdx("tools_impostor", "tools:impostor")
            substituteLibfdx("tools_shader", "tools:shader")
            substituteLibfdx("tools_ui_preview", "tools:ui-preview")
        }
    }
} else if (localBuild) {
    logger.warn("No libFDX checkout found at $libfdx. Using published artifacts despite localBuild=true.")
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
        google()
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

rootProject.name = "fdx-playground"

include(":3d:cedar-inlet:core")
include(":3d:cedar-inlet:art")
include(":3d:cedar-inlet:platform:android")
include(":3d:cedar-inlet:platform:desktop")
include(":3d:cedar-inlet:platform:web")
