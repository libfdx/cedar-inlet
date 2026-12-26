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
   and `platform/` directories. Use lowercase letters, digits and hyphens in
   both path segments. Keep any source art and offline tools there too.
2. Register its modules in [settings.gradle.kts](settings.gradle.kts). Use the
   shared [version catalog](gradle/libs.versions.toml) for dependencies.
3. Add its test and compile tasks to `:check` in [build.gradle.kts](build.gradle.kts).
   Add its browser build to `:stage_pages` under the matching category and name.
4. Set `htmlTitle` in the web launcher build. The site reads the generated
   `<title>` for the [sample menu](https://libfdx.github.io/samples/) and the
   category menu. Link the example here and document its launch commands.

## Publication

Pushes and pull requests run both checks. The website schedules a
[playground check](https://github.com/libfdx/libfdx.github.io/actions/workflows/check-playground.yml)
every 15 minutes. It compares the latest successful push to `master` with the
[published commit](https://libfdx.github.io/last-verified-playground.txt).
If they match or a deployment is underway, it waits for the next check.

A new playground commit or libFDX publication triggers the
[Pages build](https://github.com/libfdx/libfdx.github.io/actions/workflows/pages.yml).
It uses the same published libFDX version for all examples. Each example keeps
its own URL under `/samples/<category>/<name>/`.
