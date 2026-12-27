plugins {
    base
}

tasks.check {
    dependsOn(
        ":3d:cedar-inlet:core:test",
        ":3d:cedar-inlet:art:classes",
        ":3d:cedar-inlet:platform:android:compilePlayJavaWithJavac",
        ":3d:cedar-inlet:platform:desktop:classes",
        ":3d:cedar-inlet:platform:web:classes"
    )
}

tasks.register<Sync>("stage_pages") {
    group = "publishing"
    description = "Builds the browser examples and stages them under build/pages/samples."
    into(layout.buildDirectory.dir("pages/samples"))
    dependsOn(":3d:cedar-inlet:platform:web:libfdx_web_webgl_build")
    from(project(":3d:cedar-inlet:platform:web").layout.buildDirectory.dir("dist/web/webapp")) {
        into("3d/cedar-inlet")
    }
    doLast {
        val cedar = destinationDir.resolve("3d/cedar-inlet")
        check(cedar.resolve("index.html").length() > 0)
        check(cedar.resolve("app.wasm").length() > 0)
        check(cedar.resolve("assets/structures/warehouse.glb").length() > 0)
    }
}
