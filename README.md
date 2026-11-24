# Myaulex V2

Myaulex V2 is a standalone Minecraft 1.8.9 client built with Java 21, Maven and
LWJGL 3. It is the active recode and migration of Myaulex. Argentum is its new
work-in-progress rendering implementation. The deprecated V1 Forge client is a
separate project and is not required to build or run V2.

## Build

Select Java 21 with JAVA_HOME or PATH. On Linux x86_64, install a C compiler,
pkg-config, and FreeType/HarfBuzz development libraries for the native font bridge.

```sh
./build.sh
./check-runtime.sh
```

The build runs tests and produces target/Myaulex-V2-2.0.0-SNAPSHOT.jar,
target/lib/ and target/natives/. Keep the distribution together. Use
`./build.sh clean` for a clean build. The native bridge currently targets Linux
x86_64; other platforms require separate validation.

## Development launch

Provide a legitimate Minecraft 1.8.9 asset index at .assets/indexes/1.8.json
and its referenced hashed objects under .assets/objects/, then run:

```sh
./run-dev.sh
```

This opens an offline development session and stores its data in .run/.
`MYAULEX_WINDOW_BACKEND=x11 ./run-dev.sh` selects X11 instead of automatic backend
selection. Custom characters are disabled by default; --custom-models enables
them for a test, and --model-preview opens their isolated viewer.

See [docs/index.md](docs/index.md) for development, architecture and asset guidance.
Agent workflow belongs in [AGENTS.md](AGENTS.md). Third-party attribution is in
[third-party/NOTICE.md](third-party/NOTICE.md).
