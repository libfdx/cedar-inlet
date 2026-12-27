plugins {
    id("java-library")
}

java {
    sourceCompatibility = JavaVersion.toVersion(25)
    targetCompatibility = JavaVersion.toVersion(25)
}

base {
    archivesName.set("sample_cedarinlet_core")
}

dependencies {
    api(libs.libfdx.application)
    implementation(libs.libfdx.assetManager)
    implementation(libs.libfdx.g3d)
    implementation(libs.libfdx.uiKit)
    implementation(libs.libfdx.graphicsEffects)
    implementation(libs.libfdx.graphicsImpostors)
    implementation(libs.libfdx.graphicsPlanarReflections)
    implementation(libs.libfdx.graphicsTerrain)
    implementation(libs.libfdx.graphicsVisibility)
    implementation(libs.libfdx.graphicsWater)
    implementation(libs.libfdx.graphicsWind)
    testImplementation(libs.junit)
    testRuntimeOnly(libs.junit.launcher)
}

tasks.processResources {
    from(layout.projectDirectory.dir("../assets"))
    mustRunAfter(":3d:cedar-inlet:art:exportModels", ":3d:cedar-inlet:art:exportDriftwood", ":3d:cedar-inlet:art:exportWarehouse",
        ":3d:cedar-inlet:art:bakeShoreStones", ":3d:cedar-inlet:art:bakeBasinCover", ":3d:cedar-inlet:art:bakeMeadowGrass", ":3d:cedar-inlet:art:bakeFirImpostors",
        ":3d:cedar-inlet:art:bakeSurfaceWear", ":3d:cedar-inlet:art:bakePrintedFittings", ":3d:cedar-inlet:art:bakeWindowGlass", ":3d:cedar-inlet:art:bakeWindowViews",
        ":3d:cedar-inlet:art:bakeWarehouse", ":3d:cedar-inlet:art:bakePorchLight", ":3d:cedar-inlet:art:bakeHeadwall",
        ":3d:cedar-inlet:art:bakeSurfaceHeights", ":3d:cedar-inlet:art:bakeShoreDeposits", ":3d:cedar-inlet:art:bakeWindRipples", ":3d:cedar-inlet:art:bakeCloudVolume",
        ":3d:cedar-inlet:art:bakeShoreShaders")
}

tasks.test {
    useJUnitPlatform()
}
