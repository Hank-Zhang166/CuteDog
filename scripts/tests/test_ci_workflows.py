"""Run the same summary gates as Actions on tiny local evidence fixtures."""

import json
import os
from pathlib import Path
import subprocess
import sys
import tempfile
import textwrap
import unittest


WORKFLOWS = Path(__file__).resolve().parents[2] / ".github" / "workflows"
COMMIT = "a" * 40
SCENARIOS = ("doze", "kill", "reboot", "timezone")


def embedded_python(workflow, step):
    source = (WORKFLOWS / workflow).read_text(encoding="utf-8")
    block = source.split("- name: " + step, 1)[1].split("<<'PY'\n", 1)[1]
    return textwrap.dedent(block.split("\n          PY\n", 1)[0])


class WorkflowGates(unittest.TestCase):
    def setUp(self):
        temp = tempfile.TemporaryDirectory()
        self.addCleanup(temp.cleanup)
        self.root = Path(temp.name)
        self.summary = self.root / "job.md"
        self.evidence = self.root / "evidence"
        self.evidence.mkdir()
        self.env = dict(os.environ, GITHUB_STEP_SUMMARY=str(self.summary),
                        GITHUB_REPOSITORY="local/test", GITHUB_ENV=str(self.root / "env"),
                        GITHUB_SHA=COMMIT, EVIDENCE_ROOT=str(self.evidence),
                        SOURCE_COMMIT=COMMIT, GITHUB_RUN_ID="123", GITHUB_RUN_ATTEMPT="1",
                        REQUESTED_API="35", REQUESTED_SCENARIOS=" ".join(SCENARIOS))
        for key in ("HOST_TESTS", "BUILD", "APK_INPUTS", "KVM", "EMULATOR"):
            self.env[key + "_OUTCOME"] = "success"

    def write(self, name, value):
        path = self.evidence / name
        path.parent.mkdir(parents=True, exist_ok=True)
        path.write_text(json.dumps(value), encoding="utf-8")

    def execute(self, workflow, step, *args, success=True):
        cmd = [sys.executable, "-X", "utf8", "-", *args]
        result = subprocess.run(cmd, input=embedded_python(workflow, step), cwd=self.root,
                                env=self.env, capture_output=True, encoding="utf-8")
        self.assertEqual(result.returncode, 0 if success else 1, result.stderr)
        self.assertNotIn("Traceback", result.stderr)
        return result.stdout

    def recovery(self, success=True, install_mismatch=False, skip_setup=False, **doze):
        workflow = "system-recovery.yml"
        self.execute(workflow, "Initialize evidence")
        if not skip_setup:
            run = dict(sourceCommit=COMMIT, runId="123", runAttempt="1", requestedApi=35)
            apps = {"application": {"sha256": "1" * 64}, "instrumentation": {"sha256": "2" * 64}}
            self.write("build-inputs.json", dict(run, apks=apps, sourceDirty=False))
            self.write("device-wrapper-result.json", dict(run, phase="host_recovery", exitCode=0))
            for app in apps.values():
                app["installed"] = {"sha256": app["sha256"]}
            if install_mismatch:
                apps["application"]["installed"]["sha256"] = "3" * 64
            scenarios = {name: dict(status="passed", phase="complete", durationMs=61000,
                                    observation=dict(observedBeforeProbeRestart=True,
                                                     deepStateAtDelivery="IDLE", waitMs=60000))
                         for name in SCENARIOS}
            scenarios["doze"].update(doze)
            self.write("host/source-a/apk-b/run-c/summary.json",
                       dict(sourceCommit=COMMIT, apks=apps, sourceDirty=False, api=35,
                            overallStatus="passed", scenarios=scenarios))
        self.execute(workflow, "Bind actual results", success=success)
        self.execute(workflow, "Verify evidence hashes")
        return self.summary.read_text(encoding="utf-8")

    def test_all_four_measurements_required(self):
        report = self.recovery()
        self.assertEqual(report.count("| 通过 |"), 4)
        self.assertIn("休眠中送达", report)

    def test_missing_observation_or_delivery_outside_doze_fails(self):
        self.recovery(False, observation={})
        self.recovery(False, observation=dict(observedBeforeProbeRestart=True, deepStateAtDelivery="ACTIVE"))

    def test_binding_and_cleanup_are_mandatory(self):
        self.recovery(False, install_mismatch=True)
        self.recovery(False, cleanupErrors=["fixture"])
        self.env["KVM_OUTCOME"] = "failure"
        self.recovery(False)

    def test_failed_setup_has_no_fake_pass(self):
        report = self.recovery(False, skip_setup=True)
        self.assertNotIn("| 通过 |", report)

    def test_failure_location_survives_artifact_expiry_without_raw_text(self):
        report = self.recovery(False, status="failed", phase="observe", failureKind="delivery",
                               observation=dict(waitMs=660000), reason="private test text")
        self.assertIn("深度休眠 | 失败 | 等候系统通知", report)
        self.assertIn("660.0 s", report)
        self.assertNotIn("private test text", report)

    def test_device_phases_and_profile_must_all_succeed(self):
        def check(success):
            self.execute("android.yml", "Check Android 15 device evidence", str(self.evidence),
                         success=success)
        phases = {name: {"status": "passed", "counts": {"total": 2, "passed": 2}}
                  for name in ("granted", "denied")}
        meta = dict(sourceCommit=COMMIT, api=35, overallStatus="passed", phases=phases)
        self.write("summary.json", meta)
        self.write("validation-outcomes.json", dict(status="passed", performanceExitCode=0, instrumentationExitCode=0))
        check(False)
        self.write("performance/profile.json", {"status": "failed"})
        check(False)
        self.write("performance/profile.json", {"status": "partial"})
        check(True)
        self.write("performance/profile.json", {"status": "passed"})
        check(True)
        del phases["denied"]
        self.write("summary.json", meta)
        check(False)


if __name__ == "__main__":
    unittest.main()
