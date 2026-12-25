plugins {
    id("io.github.libfdx")
}

val sampleProjectPath = project.path.substringBefore(":platform:")

val sampleRoot = layout.projectDirectory.dir("../..")

dependencies {
    implementation(project("$sampleProjectPath:core"))
    implementation(project(":libfdx:backends:web"))
    implementation(project(":libfdx:framework:providers:graphics:gl:platform:web"))
    implementation(project(":libfdx:framework:providers:graphics:wgpu:platform:web"))
    implementation(libs.teavm.jso)
    implementation(libs.teavm.interop)
    compileOnly(libs.teavm.core)
}

libfdx {
    assets(sampleRoot.dir("assets"))

    web {
        mainClass.set("io.github.libfdx.samples.cedarinlet.web.CedarInletWebLauncher")
        htmlTitle.set("Cedar Inlet")
        canvasId.set("libfdx-canvas")
        htmlWidth.set(0)
        htmlHeight.set(0)
        serverPort.set(8081)
        target("webgl") {
            buildDescription.set("Builds the Cedar Inlet WebGL application.")
        }
        target("webgpu") {
            defaultPath.set("/?graphics=webgpu")
            buildDescription.set("Builds the Cedar Inlet WebGPU application.")
        }
        target("webgl_benchmark") {
            defaultPath.set("/?benchmark=1")
            runDescription.set("Serves Cedar Inlet with the WebGL benchmark selected.")
        }
        target("webgpu_benchmark") {
            defaultPath.set("/?graphics=webgpu&benchmark=1")
            runDescription.set("Serves Cedar Inlet with the WebGPU benchmark selected.")
        }
    }
}
