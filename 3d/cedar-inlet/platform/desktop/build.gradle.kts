plugins {
    id("io.github.libfdx")
}

val sampleRoot = layout.projectDirectory.dir("../..")

tasks.processResources {
    from(sampleRoot.dir("assets"))
    mustRunAfter(":3d:cedar-inlet:art:exportModels", ":3d:cedar-inlet:art:exportDriftwood", ":3d:cedar-inlet:art:exportWarehouse",
        ":3d:cedar-inlet:art:bakeShoreStones", ":3d:cedar-inlet:art:bakeBasinCover", ":3d:cedar-inlet:art:bakeMeadowGrass", ":3d:cedar-inlet:art:bakeFirImpostors",
        ":3d:cedar-inlet:art:bakeSurfaceWear", ":3d:cedar-inlet:art:bakePrintedFittings", ":3d:cedar-inlet:art:bakeWindowGlass", ":3d:cedar-inlet:art:bakeWindowViews",
        ":3d:cedar-inlet:art:bakeWarehouse", ":3d:cedar-inlet:art:bakePorchLight", ":3d:cedar-inlet:art:bakeHeadwall",
        ":3d:cedar-inlet:art:bakeSurfaceHeights", ":3d:cedar-inlet:art:bakeShoreDeposits", ":3d:cedar-inlet:art:bakeWindRipples", ":3d:cedar-inlet:art:bakeCloudVolume",
        ":3d:cedar-inlet:art:bakeShoreShaders")
}

val glRuntime = configurations.create("glRuntimeClasspath") { isCanBeConsumed = false }
val vulkanRuntime = configurations.create("vulkanRuntimeClasspath") { isCanBeConsumed = false }
val webGpuRuntime = configurations.create("wgpuRuntimeClasspath") {
    isCanBeConsumed = false
    attributes.attribute(org.gradle.api.attributes.java.TargetJvmVersion.TARGET_JVM_VERSION_ATTRIBUTE, 25)
}

dependencies {
    implementation(project(":3d:cedar-inlet:core"))
    implementation(libs.libfdx.g3d)
    implementation(libs.libfdx.backendDesktop)
    implementation(libs.libfdx.wgpuCore)
    glRuntime(libs.libfdx.glDesktop)
    vulkanRuntime(libs.libfdx.vulkanDesktop)
    webGpuRuntime(libs.libfdx.wgpuDesktopFfm)
}

libfdx {
    assets(sampleRoot.dir("assets"))

    desktopJvm {
        mainClass.set("io.github.libfdx.samples.cedarinlet.desktop.CedarInletDesktopLauncher")
        forwardSystemProperty("libfdx.sample.exitAfterFrames")
        target("gl") {
            displayName.set("OpenGL")
            runtimeClasspath(glRuntime)
            systemProperty("libfdx.sample.graphics", "gl")
            launchProperty("graphics", "gl")
        }
        target("vulkan") {
            displayName.set("Vulkan")
            runtimeClasspath(vulkanRuntime)
            systemProperty("libfdx.sample.graphics", "vulkan")
            launchProperty("graphics", "vulkan")
        }
        target("benchmark") {
            displayName.set("Benchmark (Vulkan)")
            runtimeClasspath(vulkanRuntime)
            systemProperty("libfdx.sample.graphics", "vulkan")
            systemProperty("libfdx.sample.benchmark", "true")
            systemProperty("libfdx.sample.hidden", "false")
            launchProperty("graphics", "vulkan")
            launchProperty("benchmark", "true")
            launchProperty("hidden", "false")
        }
        target("benchmark_hidden") {
            displayName.set("Hidden benchmark (Vulkan)")
            runtimeClasspath(vulkanRuntime)
            systemProperty("libfdx.sample.graphics", "vulkan")
            systemProperty("libfdx.sample.benchmark", "true")
            systemProperty("libfdx.sample.hidden", "true")
            launchProperty("graphics", "vulkan")
            launchProperty("benchmark", "true")
            launchProperty("hidden", "true")
        }
        target("wgpu") {
            displayName.set("WebGPU")
            runtimeClasspath(webGpuRuntime)
            systemProperty("libfdx.sample.graphics", "wgpu")
            launchProperty("graphics", "wgpu")
        }
    }
}

fun forwardArtTask(name: String) {
    tasks.register(name) {
        description = "Forward to the Cedar Inlet art project."
        dependsOn(":3d:cedar-inlet:art:$name")
    }
}

forwardArtTask("bakeFirImpostors")
forwardArtTask("bakeShoreDeposits")
forwardArtTask("bakeWindRipples")
forwardArtTask("bakeShoreStones")
forwardArtTask("bakeBasinCover")
forwardArtTask("bakeMeadowGrass")
forwardArtTask("bakeHeadwall")
forwardArtTask("bakeCloudVolume")
forwardArtTask("bakeSurfaceHeights")
forwardArtTask("exportDriftwood")
forwardArtTask("exportWarehouse")
forwardArtTask("bakeSurfaceWear")
forwardArtTask("bakeWindowGlass")
forwardArtTask("bakeWarehouse")
forwardArtTask("bakeShoreShaders")
