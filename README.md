# FDX Playground

Desktop and browser examples built with [libFDX](https://github.com/libfdx/libfdx).
Each example keeps its code, assets, launchers and guide together.

| Example | Run in your browser | Source |
| --- | --- | --- |
| Cedar Inlet | [Explore the lake](https://libfdx.github.io/samples/3d/cedar-inlet/) | [Code, controls and art](3d/cedar-inlet/) |

## Build and run

Use JDK 25 and the wrapper at the repository root. In PowerShell, use
`.\gradlew.bat` in place of `./gradlew`.

```shell
./gradlew :3d:cedar-inlet:platform:desktop:libfdx_desktop_jvm_gl_run
./gradlew :3d:cedar-inlet:platform:web:libfdx_web_webgl_run
```

See the [Cedar Inlet guide](3d/cedar-inlet/README.md) for Vulkan, WebGPU,
benchmarks and asset tools.

Run `./gradlew :check` to test the examples and compile their launchers.
Run `./gradlew :stage_pages` to build the browser apps in `build/pages/samples/`.
The `libfdxVersion` property in [gradle.properties](gradle.properties) pins the
plugin and libraries together. A snapshot version uses the first seven
characters of the libFDX commit followed by `-SNAPSHOT`.

## Add an example

1. Put the example under `<category>/<name>/`, with its own `core/`, `assets/`
   and `platform/` directories. Keep any source art and offline tools there too.
2. Register its modules in [settings.gradle.kts](settings.gradle.kts). Use the
   shared [version catalog](gradle/libs.versions.toml) for dependencies.
3. Add its test and compile tasks to `:check` in [build.gradle.kts](build.gradle.kts).
   Add its browser build to `:stage_pages` under the matching category and name.
4. Link the example here and include its launch commands in its guide.

Pushes and pull requests run both checks. The [libFDX website](https://github.com/libfdx/libfdx.github.io)
publishes successful `master` pushes under `/samples/<category>/<name>/`.
It rebuilds the examples against the same published libFDX version as the
rest of the site.
