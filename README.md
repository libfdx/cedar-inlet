# FDX Playground

Desktop, Android and browser examples built with [libFDX](https://github.com/libfdx/libfdx).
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

For Android, install SDK Platform 36 and Platform-Tools, connect a device
with USB debugging enabled, and choose a renderer.

```shell
./gradlew :3d:cedar-inlet:platform:android:libfdx_android_gles_run
./gradlew :3d:cedar-inlet:platform:android:libfdx_android_vulkan_run
```

See the [Cedar Inlet guide](3d/cedar-inlet/README.md) for the APK, touch
controls, Vulkan, WebGPU, benchmarks and asset tools.

Run `./gradlew :check` to test the examples and compile their launchers, including Android (SDK Platform 36).
Run `./gradlew :stage_pages` to build the browser apps in `build/pages/samples/`.
The `libfdxVersion` property in [gradle.properties](gradle.properties) pins the
plugin and libraries together. A snapshot version uses the first seven
characters of the libFDX commit followed by `-SNAPSHOT`.

## Work on libFDX locally

Keep `fdx-playground/` and `libfdx/` in the same parent directory. In
`fdx-playground/local.properties` (ignored by Git), set `localBuild=true`
and reload the Gradle project. Gradle builds the plugin and libraries from
`../libfdx`, including uncommitted changes. Run the usual sample tasks
without publishing anything to Maven.

For a fresh libFDX checkout or after native code changes, prepare the
runtime for the platform you use. Run the relevant task from the playground
with the native toolchain installed (CMake and a host C++ compiler for
desktop, CMake and Emscripten for web).

```shell
./gradlew :libfdx:libfdx:framework:fdx:platform:desktop:generate_runtime_fdx_host_native
./gradlew :libfdx:libfdx:framework:fdx:platform:web:generate_runtime_fdx_web_native
```

Set `localBuild=false` in `local.properties` to use the pinned version, or run
`./gradlew -PlocalBuild=false :check` for a single build. If the sibling
checkout is missing, Gradle warns and uses the published version.

## Add an example

1. Put the example under `<category>/<name>/`, with its own `core/`, `assets/`
   and `platform/` directories. Use lowercase letters, digits and hyphens in
   both path segments. Keep any source art and offline tools there too.
2. Register its modules in [settings.gradle.kts](settings.gradle.kts). Use the
   shared [version catalog](gradle/libs.versions.toml) for dependencies.
   For each new libFDX artifact, add its project path to the local substitutions
   in the settings file.
3. Add its test and compile tasks to `:check` in [build.gradle.kts](build.gradle.kts).
   Add its browser build to `:stage_pages` under the matching category and name.
4. Set `htmlTitle` in the web launcher build. The site reads the generated
   `<title>` for the [sample menu](https://libfdx.github.io/samples/) and the
   category menu. Link the example here and document its launch commands.

## Publication

Pushes and pull requests run both checks. When a push to `master` passes,
[Request Pages](https://github.com/libfdx/fdx-playground/actions/workflows/pages.yml)
immediately starts the [website build](https://github.com/libfdx/libfdx.github.io/actions/workflows/pages.yml).
The website builds the latest successful playground revision against the
published libFDX version and deploys it to `/samples/<category>/<name>/`.
A new libFDX publication also rebuilds the examples.

The [live commit](https://libfdx.github.io/last-verified-playground.txt)
identifies the deployed playground revision.

The dispatch job uses a private GitHub App installed only on
`libfdx/libfdx.github.io` with Actions write permission. It creates a short-lived
token after the build passes. To rotate the app key, update the
`PAGES_APP_PRIVATE_KEY` Actions secret in this repository. The
`PAGES_APP_CLIENT_ID` repository variable identifies the app.
