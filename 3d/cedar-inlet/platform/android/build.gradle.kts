import io.github.libfdx.gradle.LibfdxAndroidRunTask

plugins {
    alias(libs.plugins.android.application)
    id("io.github.libfdx")
}

val appId = "io.github.libfdx.samples.cedarinlet.android"
val sampleRoot = layout.projectDirectory.dir("../..")

android {
    namespace = appId
    compileSdk = 36

    defaultConfig {
        applicationId = appId
        minSdk = 29
        targetSdk = 36
        versionCode = 1
        versionName = "1.0"
    }

    // Keep the debugger available in debug builds. Run the 3D scene with normal ART optimizations.
    buildTypes.create("play") {
        initWith(buildTypes.getByName("release"))
        signingConfig = signingConfigs.getByName("debug")
        matchingFallbacks += "release"
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    sourceSets.getByName("main").assets.directories.add(sampleRoot.dir("assets").asFile.absolutePath)
}

base {
    archivesName.set("cedar-inlet")
}

dependencies {
    implementation(project(":3d:cedar-inlet:core"))
    implementation(libs.libfdx.backendAndroid)
    runtimeOnly(libs.libfdx.vulkanAndroidJni)
}

libfdx {
    android {
        applicationId.set(appId)
        variantName.set("play")
        adbExecutable.set(androidComponents.sdkComponents.adb)
        target("gles") {
            displayName.set("Cedar Inlet (OpenGL ES)")
            activity.set("$appId.CedarInletAndroidActivity")
            runDescription.set("Installs and launches Cedar Inlet with OpenGL ES and touch controls.")
        }
        target("vulkan") {
            displayName.set("Cedar Inlet (Vulkan)")
            activity.set("$appId.CedarInletAndroidActivity")
            runDescription.set("Installs and launches Cedar Inlet with Vulkan and touch controls.")
        }
        target("gles_benchmark") {
            displayName.set("Cedar Inlet benchmark (OpenGL ES)")
            activity.set("$appId.CedarInletAndroidActivity")
            runDescription.set("Runs the mobile reference tour on OpenGL ES and logs the results.")
        }
        target("vulkan_benchmark") {
            displayName.set("Cedar Inlet benchmark (Vulkan)")
            activity.set("$appId.CedarInletAndroidActivity")
            runDescription.set("Runs the mobile reference tour on Vulkan and logs the results.")
        }
    }
}

val stopCedarInlet = tasks.register<Exec>("stopCedarInlet") {
    description = "Closes the previous Cedar Inlet session on the connected device."
    commandLine(androidComponents.sdkComponents.adb.get().asFile, "shell", "am", "force-stop", appId)
}

// Stop before reinstalling. Otherwise System UI can reopen the previous
// foreground activity with its old intent during package replacement.
tasks.matching { it.name == "installPlay" }.configureEach {
    mustRunAfter(stopCedarInlet)
}

// The libFDX plugin registers its Android launch tasks after evaluating the targets.
afterEvaluate {
    tasks.named<LibfdxAndroidRunTask>("libfdx_android_gles_run") {
        dependsOn(stopCedarInlet)
    }
    tasks.named<LibfdxAndroidRunTask>("libfdx_android_vulkan_run") {
        dependsOn(stopCedarInlet)
        booleanExtras.put("vulkan", "true")
    }
    tasks.named<LibfdxAndroidRunTask>("libfdx_android_gles_benchmark_run") {
        dependsOn(stopCedarInlet)
        booleanExtras.put("benchmark", "true")
    }
    tasks.named<LibfdxAndroidRunTask>("libfdx_android_vulkan_benchmark_run") {
        dependsOn(stopCedarInlet)
        booleanExtras.put("vulkan", "true")
        booleanExtras.put("benchmark", "true")
    }
}
