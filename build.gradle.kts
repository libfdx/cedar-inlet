plugins {
    base
}

tasks.check {
    dependsOn(":core:test", ":art:classes", ":platform:desktop:classes", ":platform:web:classes")
}
