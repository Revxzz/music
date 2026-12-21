#!/bin/bash
# Re-run the API probe and validate every saved sample is valid JSON.
set -e
cd "$(dirname "$0")/.."
python3 scripts/probe_api.py
echo "--- validating samples ---"
python3 -c "
import json, glob, sys
bad = []
for p in sorted(glob.glob('docs/api-samples/*.json')):
    try:
        json.load(open(p))
    except Exception as e:
        bad.append((p, str(e)))
print(f'{len(glob.glob(\"docs/api-samples/*.json\"))} samples, bad: {bad or \"none\"}')"
