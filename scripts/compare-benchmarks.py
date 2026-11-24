#!/usr/bin/env python3
"""Compare repeated recorder runs; report variability without claiming significance."""
import argparse
import json
from pathlib import Path
from statistics import median


def load(path):
    path = Path(path)
    data = json.loads((path / "summary.json" if path.is_dir() else path).read_text())
    if data.get("truncated") or data.get("frames", 0) < 2 or data.get("stopReason") != "duration complete":
        raise ValueError(f"Incomplete recording: {path}")
    return data


def compare(baseline, candidate):
    reference = baseline[0]
    warnings = []
    for key in ("graphicsSettings", "javaVersion", "memoryMaxBytes", "availableProcessors"):
        if any(run.get(key) != reference.get(key) for run in baseline + candidate):
            warnings.append(f"Different {key}; control this before attributing gains to a patch.")
    durations = [run.get("captureDurationMs") for run in baseline + candidate]
    if any(not isinstance(value, (int, float)) or value <= 0 for value in durations):
        warnings.append("Missing measured duration; GC totals are not comparable.")
    elif max(durations) > min(durations) * 1.05:
        warnings.append("Measured durations differ by over 5%; GC totals are not comparable.")
    if len(baseline) < 3 or len(candidate) < 3:
        warnings.append("Fewer than three runs per build; results are preliminary.")
    metrics = {}
    for key in ("fpsAverage", "frameMsP50", "frameMsP95", "frameMsP99", "chunkBuildMeanMs", "gcCollectionTimeMs"):
        before = [run[key] for run in baseline if isinstance(run.get(key), (int, float))]
        after = [run[key] for run in candidate if isinstance(run.get(key), (int, float))]
        if not before or not after:
            continue
        a, b = median(before), median(after)
        metrics[key] = {"baselineMedian": a, "candidateMedian": b,
                        "baselineRange": [min(before), max(before)],
                        "candidateRange": [min(after), max(after)],
                        "changePercent": (b - a) / a * 100 if a else None,
                        "betterWhen": "higher" if key == "fpsAverage" else "lower"}
    return {"baselineRuns": len(baseline), "candidateRuns": len(candidate),
            "warnings": warnings, "metrics": metrics}


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--baseline", nargs="+", required=True, help="Recording directories or summary JSON files")
    parser.add_argument("--candidate", nargs="+", required=True)
    args = parser.parse_args()
    try:
        print(json.dumps(compare([load(p) for p in args.baseline], [load(p) for p in args.candidate]), indent=2))
    except (ValueError, OSError) as error:
        parser.error(str(error))
