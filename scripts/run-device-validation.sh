#!/usr/bin/env bash
# Run locally against a single disposable Android 15 emulator.
set -uo pipefail
cd "$(dirname "$0")/.." || exit 2
usage() { echo "Usage: scripts/run-device-validation.sh --disposable --output DIR [--serial emulator-N]"; }
output=""
disposable=false
serial="${ANDROID_SERIAL:-}"
while (($#)); do
  case "$1" in
    --output) output="${2:?Missing output directory}"; shift 2 ;;
    --serial) serial="${2:?Missing serial}"; shift 2 ;;
    --disposable) disposable=true; shift ;;
    --help) usage; exit 0 ;;
    *) usage >&2; exit 2 ;;
  esac
done
if ! "$disposable" || [[ -z "$output" ]]; then usage >&2; exit 2; fi
if [[ -e "$output/summary.json" || -e "$output/tested-apks.json" || -e "$output/validation-outcomes.json" ]]; then
  echo "Choose a fresh output directory for this run." >&2
  exit 2
fi
export PYTHONUTF8=1
python_cmd=python3
if [[ "$OSTYPE" == msys* || "$OSTYPE" == cygwin* ]]; then python_cmd=python; fi
bash scripts/run-device-tests.sh --disposable --output "$output" --serial "$serial"
tests_rc=$?
"$python_cmd" - "$output" "$tests_rc" <<'PY'
import json, re, subprocess, sys
from pathlib import Path
output = Path(sys.argv[1])
output.mkdir(parents=True, exist_ok=True)
tests_rc = int(sys.argv[2])
profile_rc = None
binding = output / "tested-apks.json"
# Never profile an unrelated installation after failed preflight or setup.
if binding.is_file():
    metadata = json.loads((output / "summary.json").read_text())
    serial = metadata["device"]
    if metadata["api"] != 35 or not re.fullmatch(r"emulator-\d+", serial):
        raise SystemExit("Invalid local emulator metadata")
    profile = output / "performance"
    profile.mkdir(exist_ok=True)
    log = profile / "host.log"
    with log.open("w", encoding="utf-8") as stream:
        profile_rc = subprocess.call([sys.executable, "scripts/profile-device.py", "--disposable",
            "--serial", serial, "--source-commit", metadata["sourceCommit"], "--duration", "12",
            "--cycles", "3", "--tested-apks", str(binding), "--output", str(profile)],
            stdout=stream, stderr=subprocess.STDOUT)
    print("\n".join(log.read_text(encoding="utf-8", errors="replace").splitlines()[-50:]))
result = {"instrumentationExitCode": tests_rc, "performanceExitCode": profile_rc,
          "performanceExecution": "executed" if profile_rc is not None else "not_run",
          "status": "passed" if tests_rc == profile_rc == 0 else "failed"}
(output / "validation-outcomes.json").write_text(json.dumps(result, indent=2) + "\n")
sys.exit(tests_rc or (profile_rc if profile_rc is not None else 1))
PY
