#!/usr/bin/env python3
"""Package the built client for beta testers as a Prism/MultiMC importable instance.

The client jar and its runtime libraries become instance-local artifacts, so the
archive does not depend on this checkout, .mvn caches or development paths.
Requires a completed ./build.sh (target/Myaulex-V2-<version>.jar and target/lib).
"""
import json
import re
import shutil
import sys
import zipfile
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
TARGET = ROOT / "target"
NAME = "Myaulex-Beta"
UID = "myaulex.beta"
LIB_VERSION = "1.0"
LIB_GROUP = "myau.beta"


def fail(message):
    print(message, file=sys.stderr)
    sys.exit(1)


pom = (ROOT / "pom.xml").read_text(encoding="utf-8")
match = re.search(r"<version>([^<]+)</version>", pom)
if not match:
    fail("Cannot read the project version from pom.xml")
version = match.group(1)

client_jar = TARGET / f"Myaulex-V2-{version}.jar"
lib_dir = TARGET / "lib"
if not client_jar.is_file() or not lib_dir.is_dir():
    fail("Missing build output; run ./build.sh first.")

stage = TARGET / "beta" / NAME
if stage.exists():
    shutil.rmtree(stage)
(stage / "libraries").mkdir(parents=True)
(stage / "patches").mkdir()
(stage / ".minecraft").mkdir()
(stage / ".minecraft" / "saves").mkdir()

libraries = []
used = set()


def add(source: Path, name: str):
    """Copy one jar in as a local MultiMC library and return its coordinate."""
    if name in used:
        fail(f"Duplicate library name {name} for {source.name}")
    used.add(name)
    shutil.copyfile(source, stage / "libraries" / f"{name}-{LIB_VERSION}.jar")
    libraries.append({"name": f"{LIB_GROUP}:{name}:{LIB_VERSION}", "MMC-hint": "local"})


def library_name(stem: str) -> str:
    cleaned = re.sub(r"[^A-Za-z0-9._+-]", "-", stem)
    candidate, index = cleaned, 2
    while candidate in used:
        candidate = f"{cleaned}-{index}"
        index += 1
    return candidate


# The client jar is listed first: it owns the patched Minecraft classes, so it must
# win any classpath tie against the vanilla jar the Minecraft component contributes.
add(client_jar, library_name("myaulex-client"))
for jar in sorted(lib_dir.glob("*.jar")):
    add(jar, library_name(jar.stem))

arguments = " ".join([
    "--username ${auth_player_name}",
    "--version ${version_name}",
    "--gameDir ${game_directory}",
    "--assetsDir ${assets_root}",
    "--assetIndex 1.8",
    "--uuid ${auth_uuid}",
    "--accessToken ${auth_access_token}",
    "--userType ${user_type}",
    "--versionType ${version_type}",
    "--userProperties {}",
])

patch = {
    "formatVersion": 1,
    "name": "Myaulex Beta Client",
    "uid": UID,
    "version": version,
    "mainClass": "net.minecraft.client.main.Main",
    "minecraftArguments": arguments,
    "libraries": libraries,
}
(stage / "patches" / f"{UID}.json").write_text(json.dumps(patch, indent=2) + "\n", encoding="utf-8")

pack = {
    "formatVersion": 1,
    "components": [
        {"uid": "net.minecraft", "version": "1.8.9", "important": True},
        {"uid": UID, "version": version, "cachedName": "Myaulex Beta", "important": False},
    ],
}
(stage / "mmc-pack.json").write_text(json.dumps(pack, indent=2) + "\n", encoding="utf-8")

(stage / "instance.cfg").write_text(
    "\n".join([
        "InstanceType=OneSix",
        f"name={NAME}",
        "OverrideMemory=true",
        "MinMemAlloc=512",
        "MaxMemAlloc=2048",
        "OverrideJavaArgs=true",
        "JvmArgs=-XX:+UseG1GC",
        "",
    ]),
    encoding="utf-8",
)

client_file = f"myaulex-client-{LIB_VERSION}.jar"
(stage / "run-standalone.sh").write_text(
    "\n".join([
        "#!/usr/bin/env bash",
        "# Fallback launcher: Prism is the supported path; this runs the same packaged files.",
        "set -euo pipefail",
        'cd -- "$(dirname -- "${BASH_SOURCE[0]}")"',
        'assets="${MYAULEX_ASSETS:-$HOME/.local/share/PrismLauncher/assets}"',
        'if [[ ! -f "$assets/indexes/1.8.json" ]]; then',
        '    echo "Missing 1.8 assets index at $assets/indexes/1.8.json" >&2',
        '    echo "Set MYAULEX_ASSETS to a Minecraft 1.8.9 assets folder." >&2',
        "    exit 1",
        "fi",
        "mkdir -p game",
        'exec java -Xms512m -Xmx2g -XX:+UseG1GC \\',
        f'    -cp "libraries/{client_file}:libraries/*" net.minecraft.client.main.Main \\',
        '    --username "${MYAULEX_USERNAME:-BetaTester}" --version Myaulex-V2 \\',
        '    --gameDir "$PWD/game" --assetsDir "$assets" --assetIndex 1.8 \\',
        '    --uuid 00000000000000000000000000000000 --accessToken 0 --userType legacy \\',
        "    --userProperties '{}' \"$@\"",
        "",
    ]),
    encoding="utf-8",
)
(stage / "run-standalone.sh").chmod(0o755)

(stage / "README-BETA.md").write_text(
    f"""# Myaulex Beta ({version}, Linux x86_64)

This is a **Linux x86_64** build. The bundled native text bridge and LWJGL natives
are Linux-only, so it will not run on Windows or macOS.

## Requirements

- Linux x86_64 with a working OpenGL 4.6-capable driver (Wayland or X11)
- **Java 21** (Prism must be told to use it; see below)
- System `freetype` and `harfbuzz` libraries (normal on desktop distributions)

## Import into Prism Launcher

1. Prism Launcher -> **Add Instance** -> **Import from zip** -> choose this archive.
2. Right-click the new **Myaulex Beta** instance -> **Edit** -> **Settings** ->
   **Java** -> enable the Java override and select a **Java 21** installation.
   Prism guesses Java 8 from the 1.8.9 component; the client requires 21.
3. Keep memory at 2 GB (the instance is configured for 512 MB - 2 GB) and launch.

The first launch downloads the vanilla 1.8.9 assets through Prism. The client uses
your Prism account for the Minecraft session; the separate Myaulex account
sign-in inside the client is unrelated to it.

## What is inside

- `libraries/` - the client jar plus every runtime library it needs, registered as
  local libraries in `patches/{UID}.json`. No files are downloaded from us.
- `patches/{UID}.json` - the launcher component: main class, game arguments and
  library list. `libraries` replaces the vanilla 1.8.9 library list, so the
  client's LWJGL 3 stack is used instead of vanilla LWJGL 2.
- `run-standalone.sh` - fallback if Prism cannot launch the instance. It needs a
  1.8.9 assets folder (`MYAULEX_ASSETS`, default Prism's shared assets) and runs
  offline as `BetaTester` unless `MYAULEX_USERNAME` is set.

## Known limits

- Linux x86_64 only; no Windows/macOS build exists yet.
- The instance is a custom component, not a Mojang version: if Prism reports an
  unresolved version or launches plain vanilla 1.8.9, send the instance's
  `logs/latest.log` (the classpath order is the cause we would fix).
- No updater: a new beta is a new archive, imported next to the old instance.
""",
    encoding="utf-8",
)

archive = TARGET / "beta" / f"{NAME}-{version}-linux-x86_64.zip"
with zipfile.ZipFile(archive, "w", zipfile.ZIP_DEFLATED, compresslevel=1) as bundle:
    for path in sorted(stage.rglob("*")):
        if path.is_file():
            bundle.write(path, Path(NAME) / path.relative_to(stage))

print(f"Staged:  {stage}")
print(f"Archive: {archive} ({archive.stat().st_size / (1024 * 1024):.1f} MiB)")
print(f"Client jar + {len(libraries) - 1} libraries, version {version}")
