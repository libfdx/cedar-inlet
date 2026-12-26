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
    mustRunAfter(":art:exportModels", ":art:exportDriftwood", ":art:exportWarehouse",
        ":art:bakeShoreStones", ":art:bakeBasinCover", ":art:bakeMeadowGrass", ":art:bakeFirImpostors",
        ":art:bakeSurfaceWear", ":art:bakePrintedFittings", ":art:bakeWindowGlass", ":art:bakeWindowViews",
        ":art:bakeWarehouse", ":art:bakePorchLight", ":art:bakeHeadwall",
        ":art:bakeSurfaceHeights", ":art:bakeShoreDeposits", ":art:bakeWindRipples", ":art:bakeCloudVolume",
        ":art:bakeShoreShaders")
}

tasks.test {
    useJUnitPlatform()
}
