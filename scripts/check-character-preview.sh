#!/usr/bin/env bash
set -euo pipefail
cd -- "$(dirname -- "${BASH_SOURCE[0]}")/.."
captures=$(realpath -m -- "${1:-target/character-preview-check}")
mkdir -p "$captures"
out=$(mktemp -d "$captures/pulchra-preview.XXXXXX")
export MYAULEX_WINDOW_BACKEND="${MYAULEX_WINDOW_BACKEND:-x11}"

preview() { ./run-dev.sh --model-preview "$@"; }
preview --capture "$out/front.png" --clip idle --item empty --yaw 0 --pitch 10 --zoom 1
preview --capture "$out/repeat.png" --clip idle --item empty --yaw 0 --pitch 10 --zoom 1
preview --capture "$out/side.png" --clip idle --item empty --yaw 90 --pitch 10 --zoom 1
preview --animation-sequence "$out/walk-4" --clip walk --animation-duration 2 --animation-frames 4 --item empty
preview --animation-sequence "$out/walk-16" --clip walk --animation-duration 2 --animation-frames 16 --item empty
preview --animation-sequence "$out/sword-4" --clip idle --action sword --animation-duration .5 --animation-frames 4 --item diamond_sword
preview --animation-sequence "$out/sword-16" --clip idle --action sword --animation-duration .5 --animation-frames 16 --item diamond_sword
preview --animation-sequence "$out/sword-4-repeat" --clip idle --action sword --animation-duration .5 --animation-frames 4 --item diamond_sword

# Sample every shipped motion, including transitions, with its authored duration.
while read -r clip duration action; do
    if [[ "$action" == true ]]; then
        item=diamond_sword
        case "$clip" in throw) item=snowball;; place) item=stone;; break) item=diamond_pickaxe;; swing) item=empty;; esac
        preview --animation-sequence "$out/all-clips/$clip" --clip idle --action "$clip" --animation-duration "$duration" --animation-frames 4 --item "$item"
    else
        preview --animation-sequence "$out/all-clips/$clip" --clip "$clip" --animation-duration "$duration" --animation-frames 4 --item empty
    fi
done < <(python3 - <<'CATALOG'
import json
from pathlib import Path
root=Path('Assets/custom-models/pulchra-prepared')
report=json.loads((root/'bake-report.json').read_text())
actions={'sword','swing','block','throw','place','break'}
for name,spec in sorted(report['clips'].items()):
    print(name,spec['duration'],str(name in actions).lower())
CATALOG
)

python3 - "$out" <<'PY'
import hashlib
import json
import pathlib
import sys

root = pathlib.Path(sys.argv[1])
def digest(path):
    return hashlib.sha256((root / path).read_bytes()).digest()
for path in ('front.png', 'repeat.png', 'side.png'):
    image = root / path
    assert image.is_file() and image.stat().st_size > 10_000, f'missing or empty capture: {image}'
assert digest('front.png') == digest('repeat.png'), 'identical idle captures must match byte for byte'
assert digest('front.png') != digest('side.png'), 'camera orbit must change the image'
for name, count, clip, action in (
    ('walk-4', 4, 'walk', 'none'), ('walk-16', 16, 'walk', 'none'),
    ('sword-4', 4, 'idle', 'sword'), ('sword-16', 16, 'idle', 'sword')):
    directory = root / name
    timeline = json.loads((directory / 'timeline.json').read_text())
    frames = timeline['frames']
    assert len(frames) == count and timeline['baseClip'] == clip and timeline['actionClip'] == action
    assert timeline['resolvedBaseClip'] == ('swordIdle' if action == 'sword' else clip)
    assert timeline['springWarmupSeconds'] == 2
    hashes = []
    for index, frame in enumerate(frames):
        image = directory / frame['file']
        assert image.is_file() and image.stat().st_size > 10_000, f'missing frame: {image}'
        assert abs(frame['clockSeconds'] - index * (2 if name.startswith('walk') else .5) / count) < 1e-6
        assert frame['camera'] == {'yaw': 0, 'pitch': 10, 'zoom': 1}
        hashes.append(hashlib.sha256(image.read_bytes()).digest())
    assert len(set(hashes)) >= (3 if count == 4 else 8), f'{name} should show animated variation'
for index in range(4):
    assert digest(f'sword-4/frame-{index:03d}.png') == digest(f'sword-4-repeat/frame-{index:03d}.png')
profile=json.loads(pathlib.Path('Assets/custom-models/pulchra-prepared/character.json').read_text())
for clip in profile['clips']:
    frames=json.loads((root/'all-clips'/clip/'timeline.json').read_text())['frames']
    assert len(frames)==4
    assert all((root/'all-clips'/clip/f['file']).stat().st_size>10_000 for f in frames)
print(f'Character preview passed: {root}')
PY
