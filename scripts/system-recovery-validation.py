#!/usr/bin/env python3
"""Real Android reminder recovery on one explicitly disposable emulator.

No Gradle invocation, fake system broadcasts, force-stop substitution, database clearing,
or production debug entry points. A separate test-APK Instrumentation seeds fixtures;
all event/notification observations occur in adb/system_server before read-only inspection.

Examples:
  python3 scripts/system-recovery-validation.py self-test
  python3 scripts/system-recovery-validation.py run --disposable --serial emulator-5554 \
    --apk app/build/outputs/apk/debug/app-debug.apk \
    --test-apk app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk \
    --source-commit FULL_SOURCE_SHA --output artifacts/system-recovery

The real run requires already-built APKs and exclusive use of the selected emulator;
never overlap it with run-device-tests.sh, UI tests, or another adb operator. A per-serial
host lock excludes other copies of this script, and setup refuses active instrumentation.
Evidence is named with source and both APK hashes.
For a local preview, specify --package com.cutedog.app.motionpreview and pass
the two APKs built with the preview init script. Only Android 15 is exercised.
Doze runs first; allow-while-idle quotas can require up to roughly nine minutes. Forced
Doze verifies real OS idle state, not natural overnight idle entry. SIGINT/SIGTERM trigger
best-effort cleanup; SIGKILL, host power loss, and unreachable devices cannot run finally.
The recorded recovery-state.json describes pending restoration if the host is interrupted.
"""
import argparse
import datetime
import hashlib
import json
import os
from pathlib import Path
import re
import shlex
import shutil
import signal
import subprocess
import sys
import tempfile
import time
import unittest
from unittest import mock
import uuid

if os.name == "nt":
    import msvcrt
else:
    import fcntl

REPO = Path(__file__).resolve().parent.parent
PACKAGE = "com.cutedog.app"
PREVIEW_PACKAGE = PACKAGE + ".motionpreview"
SCENARIOS = ("doze", "kill", "reboot", "timezone")
SHA = re.compile(r"[0-9a-f]{40}")
BOOT_ID = re.compile(r"[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}")


class Blocked(RuntimeError):
    """The device or host cannot establish a required test precondition."""


def lock_device(stream):
    """Closing the stream releases this non-blocking, per-emulator host lock."""
    try:
        if os.name == "nt":
            stream.seek(0)
            msvcrt.locking(stream.fileno(), msvcrt.LK_NBLCK, 1)
        else:
            fcntl.flock(stream, fcntl.LOCK_EX | fcntl.LOCK_NB)
    except (BlockingIOError, PermissionError) as error:
        raise Blocked("Another recovery runner owns this emulator") from error


def now():
    return datetime.datetime.now(datetime.timezone.utc).isoformat()


def digest(path):
    value = hashlib.sha256()
    with Path(path).open("rb") as stream:
        for chunk in iter(lambda: stream.read(1024 * 1024), b""):
            value.update(chunk)
    return value.hexdigest()


def write_json(path, value):
    path = Path(path)
    path.parent.mkdir(parents=True, exist_ok=True)
    temporary = path.with_name(path.name + ".tmp")
    temporary.write_text(json.dumps(value, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
    temporary.replace(path)


def source_state(expected):
    if not SHA.fullmatch(expected):
        raise ValueError("--source-commit must be a full lowercase source SHA")
    def git(*args):
        return subprocess.check_output(["git", *args], cwd=REPO, text=True).strip()
    if git("rev-parse", "HEAD") != expected:
        raise ValueError("Declared source commit must equal this checkout HEAD")
    names = git("ls-files", "--cached", "--others", "--exclude-standard", "--", "app/src", "app/build.gradle.kts",
                "build.gradle.kts", "settings.gradle.kts", "gradle.properties", "gradle", "gradlew",
                "scripts/system-recovery-validation.py").splitlines()
    value = hashlib.sha256()
    for name in sorted(set(names)):
        path = REPO / name
        if path.is_file():
            value.update(name.encode()); value.update(b"\0"); value.update(bytes.fromhex(digest(path)))
    return {"sourceCommit": expected, "sourceDirty": bool(git("status", "--porcelain")),
            "sourceFilesSha256": value.hexdigest(),
            "sourceBindingNote": "APK-to-source mapping is supplied by the builder; hashes prove tested bytes, not reproducibility."}


def active_notification_records(text):
    """Exclude history, enqueued and snoozed records: they cannot prove a visible notification."""
    start = re.search(r"^\s*(?:Current )?Notification List:\s*$", text, re.MULTILINE)
    if not start:
        # AOSP omits the entire Notification List section when there are no active cards.
        # Require independent service-dump markers so a command error is not mistaken for emptiness.
        if "mArchive=" in text and "Ranking Config:" in text:
            return []
        raise Blocked("Unsupported or incomplete dumpsys notification output")
    body = text[start.end():]
    boundary = re.search(r"^\s*(?:Enqueued Notification List|Snoozed Notification List|Snoozed notifications|"
                         r"Notification listeners|Notification assistants|Ranking Config|Zen Mode|"
                         r"Notification history|Historical notifications|Archive|Toast Queue):", body, re.MULTILINE)
    if boundary:
        body = body[:boundary.start()]
    return re.findall(r"^\s*NotificationRecord\([^\n]*(?:\n(?!\s*NotificationRecord\()[^\n]*)*", body, re.MULTILINE)


def find_fixture_notification(text, seed, package=PACKAGE):
    matches = []
    for record in active_notification_records(text):
        header = record.lstrip().splitlines()[0]
        if (re.search(r"\bpkg=" + re.escape(package) + r"\s", header)
                and re.search(r"\buser=UserHandle\{0\}", header)
                and re.search(r"\bid=1\s", header)
                and re.search(r"\btag=" + str(seed["reminderId"]) + r"\s", header)
                and seed["title"] in record):
            token = re.search(r"delivery_token=String \(([^)]+)\)", record)
            if token and token[1] != f"due:{seed['dueAt']}":
                raise AssertionError("Active fixture notification has a stale delivery token")
            matches.append(record)
    if len(matches) > 1:
        raise AssertionError("More than one active notification matches the fixture identity")
    return matches[0] if matches else None


def temporary_idle_uids(text):
    # API26/35 print UID= entries in `dumpsys deviceidle tempwhitelist`.
    return {int(value) for value in re.findall(r"\bUID=(\d+)\b", text)}


def exact_appop(text):
    mode = re.search(r"SCHEDULE_EXACT_ALARM:\s*(allow|ignore|deny|default|foreground)", text)
    if mode: return mode[1]
    if "No operations" in text: return "default"
    raise Blocked("Cannot parse actual SCHEDULE_EXACT_ALARM app-op state")


def application_uid_from_outputs(package_dump, run_as_uid, package=PACKAGE):
    """Cross-check a real user-0 run-as UID against only the requested package's block."""
    numeric = run_as_uid.strip()
    if not re.fullmatch(r"[0-9]+", numeric):
        raise Blocked("run-as id -u did not return one strictly numeric application UID")
    uid = int(numeric)
    if not 10000 <= uid < 100000:
        raise Blocked("run-as UID is not a user-0 application UID")
    header = list(re.finditer(r"^([ \t]*)Package \[" + re.escape(package)
                             + r"\] \([^\n]+\):[ \t]*$", package_dump, re.MULTILINE))
    if len(header) != 1:
        raise Blocked("Cannot identify exactly one target Package block for UID verification")
    match = header[0]
    indent = match[1]
    lines = []
    for line in package_dump[match.end():].splitlines():
        if line.strip() and len(line) - len(line.lstrip(" \t")) <= len(indent):
            break
        lines.append(line)
    block = "\n".join(lines)
    if not re.search(r"^\s*User 0:[^\n]*\binstalled=true\b", block, re.MULTILINE):
        raise Blocked("Target package is not confirmed installed for user 0")
    fields = re.findall(r"^" + re.escape(indent + "  ") + r"(userId|appId)=(\d+)[ \t]*$",
                        block, re.MULTILINE)
    if not fields or {int(value) for _, value in fields} != {uid}:
        raise Blocked("Target package userId/appId is missing, conflicting, or differs from run-as UID")
    return {"uid": uid, "user": 0, "package": package, "runAsCommand": f"run-as {package} id -u",
            "packageFields": [{"field": name, "value": int(value)} for name, value in fields],
            "crossChecked": True}


def owner_user_unlocked(text):
    if re.search(r"(?:\{|,|\s)0=RUNNING_UNLOCKED(?:,|\}|\s)", text):
        return True
    owner = re.search(r"UserInfo\{0:[\s\S]*?(?=UserInfo\{|\Z)", text)
    return bool(owner and re.search(r"State:\s*RUNNING_UNLOCKED\b", owner[0]))


def probe_result(text):
    matches = re.findall(r"^INSTRUMENTATION_RESULT: recovery=(.+)$", text, re.MULTILINE)
    if len(matches) != 1 or not re.search(r"^INSTRUMENTATION_CODE: -1\s*$", text, re.MULTILINE):
        raise RuntimeError("Test-only recovery runner did not finish successfully; inspect raw instrumentation output")
    result = json.loads(matches[0])
    if result.get("status") != "ok":
        raise RuntimeError("Recovery probe reported an error")
    return result


def check_inspection(result, seed):
    if result.get("readOnly") is not True or result.get("fixture") != seed:
        raise AssertionError("Read-only probe fixture differs from the host-observed seed")
    item = result.get("item")
    if not item or any((item.get("id") != seed["reminderId"], item.get("dueAt") != seed["dueAt"],
                        item.get("timeZoneId") != seed["timeZoneId"], item.get("title") != seed["title"],
                        item.get("completed") is not False)):
        raise AssertionError("Persisted reminder changed or disappeared during recovery")
    records = result.get("deliveries", [])
    if len(records) != 1:
        raise AssertionError("Expected exactly one durable delivery occurrence")
    record = records[0]
    expected = {"reminderId": seed["reminderId"], "token": "due:" + str(seed["dueAt"]),
                "status": "sent", "attempts": 1, "dueAt": seed["dueAt"], "isSnooze": False}
    if any(record.get(key) != value for key, value in expected.items()):
        raise AssertionError("Durable delivery is not one successfully sent original occurrence")
    return record


def alarm_signals(dump, package, due):
    """Inspect only Android 15 pending alarms, never counts from Alarm Stats or removal history."""
    info = {"alarmPending": None, "reconcilePending": None}
    section = re.search(r"(?m)^\s*(\d+) pending alarms:[ \t]*$", dump)
    if not section:
        return info
    pending = dump[section.end():].split("LazyAlarmStore stats:", 1)[0]
    blocks = re.split(r"(?m)^\s*(?:RTC|ELAPSED)(?:_WAKEUP)? #\d+: ", pending)[1:]
    if len(blocks) != int(section[1]):
        return info
    info.update(alarmPending=False, reconcilePending=False)
    for block in blocks:
        header = block.splitlines()[0]
        if not header.endswith(" " + package + "}"):
            continue
        if "tag=*walarm*:com.cutedog.app.reminder.RECONCILE" in block:
            info["reconcilePending"] = True
        if (f" origWhen {due} " in header and "tag=*walarm*:com.cutedog.app.reminder.FIRE" in block):
            info["alarmPending"] = True
            flags = re.search(r"window=(\S+).*? flags=(0x[\da-fA-F]+)", block)
            if flags:
                info.update(window=flags[1], flags=flags[2])
    return info


def delivery_signals(outputs, seed, package):
    """Small, fixture-specific diagnostic data. No titles, device logs or unrelated app names."""
    info = alarm_signals(outputs.get("alarms", ""), package, seed["dueAt"])
    state = re.search(r"\bmState=([A-Z_]+)\b", outputs.get("deviceidle", ""))
    grant = re.search(r"android\.permission\.POST_NOTIFICATIONS: granted=(true|false)", outputs.get("package", ""))
    try:
        exact = exact_appop(outputs.get("exact-appop", ""))
    except Blocked:
        exact = None
    # Both fields are required: subsequent runs on a reused emulator can recycle a row ID.
    marker = (r"\bCuteDogReminders\s*:\s*phase=([a-z_]+) id=" + str(seed["reminderId"])
              + r" due=" + str(seed["dueAt"]) + r"(?!\d)")
    stages = [stage for stage in re.findall(marker, outputs.get("logcat", ""))
              if stage in {"scheduled", "received", "claimed", "notified", "blocked", "failed", "reconciled", "reconcile"}]
    info.update(deepState=state[1] if state else None, notificationGranted=(grant[1] == "true") if grant else None,
                exactAlarmMode=exact, stages=stages, receiverObserved=("received" in stages) if stages else None)
    return info


def record_latency(result, seed, delivery):
    """Compare device wall times, not CI host time. Neither a log nor a DB write replaces system proof."""
    notice = result["observation"]
    markers = result["diagnostics"].get("stages", [])
    if "reconciled" in markers:
        notice["path"] = "reconciled"
    elif "received" in markers:
        notice["path"] = "primary"
    else:
        notice["path"] = "unconfirmed"
    attempt = delivery.get("lastAttemptAt")
    if attempt and seed.get("scheduled"):
        notice["attemptDelayMs"] = attempt - seed["dueAt"]


def verify_idle_delivery(observation):
    """The 660 s evidence window must not turn a delayed safety check into a timely primary pass."""
    delay = observation.get("attemptDelayMs")
    if observation.get("path") == "reconciled":
        raise AssertionError("Deep idle delivery required the recovery alarm")
    if type(delay) is not int or not 0 <= delay < 120_000:
        raise AssertionError("Deep idle attempt missing, early or past the 120 s recovery threshold")


class Host:
    def __init__(self, args, root, metadata):
        self.args, self.root, self.metadata = args, root, metadata
        self.package = getattr(args, "package", PACKAGE)
        self.test_package = self.package + ".test"
        self.runner = self.test_package + "/com.cutedog.app.reminder.SystemRecoveryProbeRunner"
        self.raw = root / "setup"
        self.counter = 0
        self.restore = {}
        self.probe_processes = []
        self.current_fixture = None
        self.command_log = root / "commands.jsonl"
        self.summary_path = root / "summary.json"

    def save(self):
        write_json(self.summary_path, self.metadata)
        write_json(self.root / "recovery-state.json", {"device": self.args.serial, "restore": self.restore,
                    "fixture": self.current_fixture, "recordedAt": now(),
                    "note": "If host finally could not run, use the recorded original state to restore this disposable emulator."})

    def execute(self, argv, label, timeout=30, check=True):
        self.raw.mkdir(parents=True, exist_ok=True)
        self.counter += 1
        base = self.raw / f"{self.counter:05d}-{label}"
        start = now()
        try:
            result = subprocess.run([str(part) for part in argv], capture_output=True,
                                    encoding="utf-8", errors="replace", timeout=timeout)
            stdout, stderr, code = result.stdout, result.stderr, result.returncode
        except subprocess.TimeoutExpired as error:
            stdout = error.stdout or ""; stderr = error.stderr or ""
            if isinstance(stdout, bytes): stdout = stdout.decode(errors="replace")
            if isinstance(stderr, bytes): stderr = stderr.decode(errors="replace")
            stderr += "\nHOST_COMMAND_TIMEOUT\n"; code = 124
        base.with_suffix(".stdout.txt").write_text(stdout, encoding="utf-8")
        base.with_suffix(".stderr.txt").write_text(stderr, encoding="utf-8")
        with self.command_log.open("a") as stream:
            stream.write(json.dumps({"at": start, "argv": [str(part) for part in argv], "exitCode": code,
                                     "stdout": str(base.with_suffix('.stdout.txt').relative_to(self.root)),
                                     "stderr": str(base.with_suffix('.stderr.txt').relative_to(self.root))}) + "\n")
        if check and code:
            raise Blocked(f"{label} failed with exit {code}; see {base.relative_to(self.root)}.*.txt")
        return subprocess.CompletedProcess(argv, code, stdout, stderr)

    def adb(self, *args, label="adb", timeout=30, check=True):
        return self.execute([self.args.adb, "-s", self.args.serial, *args], label, timeout, check)

    def shell(self, *args, label="shell", timeout=30, check=True):
        return self.adb("shell", shlex.join([str(part) for part in args]), label=label, timeout=timeout, check=check)

    def snapshot(self, name):
        outputs = {}
        for label, command in (("notifications", ("dumpsys", "notification", "--noredact")),
                               ("alarms", ("dumpsys", "alarm")), ("processes", ("dumpsys", "activity", "processes")),
                               ("pending-intents", ("dumpsys", "activity", "intents")),
                               ("deviceidle", ("dumpsys", "deviceidle")), ("package", ("dumpsys", "package", self.package)),
                               ("exact-appop", ("cmd", "appops", "get", self.package, "SCHEDULE_EXACT_ALARM")),
                               ("boot-id", ("cat", "/proc/sys/kernel/random/boot_id")),
                               ("uptime", ("cat", "/proc/uptime"))):
            response = self.shell(*command, label=name + "-" + label, timeout=15, check=False)
            if not response.returncode:
                outputs[label] = response.stdout
        logs = self.adb("logcat", "-d", "-v", "threadtime", "-s", "CuteDogReminders:V", "AndroidRuntime:E",
                        "ActivityManager:I", "AlarmManager:I", "BroadcastQueue:I", "*:S", label=name + "-logcat", check=False)
        if not logs.returncode:
            outputs["logcat"] = logs.stdout
        if self.current_fixture and "seed" in self.current_fixture:
            return delivery_signals(outputs, self.current_fixture["seed"], self.package)
        return {}

    def probe_arguments(self, operation, scenario, run_id):
        values = {"recoveryOperation": operation, "recoveryScenario": scenario, "recoveryRunId": run_id,
                  "recoverySourceCommit": self.metadata["sourceCommit"],
                  "recoveryApplicationSha256": self.metadata["apks"]["application"]["sha256"],
                  "recoveryInstrumentationSha256": self.metadata["apks"]["instrumentation"]["sha256"],
                  "recoveryDelayMillis": str(self.args.seed_delay * 1000)}
        command = ["am", "instrument", "-w", "-r"]
        for key, value in values.items(): command.extend(["-e", key, value])
        return command + [self.runner]

    def probe(self, operation, scenario, run_id):
        result = self.shell(*self.probe_arguments(operation, scenario, run_id), label="probe-" + operation, timeout=60)
        return probe_result(result.stdout)

    def seed(self, scenario, run_id):
        self.current_fixture = {"scenario": scenario, "runId": run_id}
        self.save()
        if scenario != "kill":
            self.probe("seed", scenario, run_id)
        else:
            # A ready file is the synchronization point; this process is expected to be SIGKILLed.
            output = (self.raw / "seed-held-instrumentation.stdout.txt").open("w")
            errors = (self.raw / "seed-held-instrumentation.stderr.txt").open("w")
            command = [self.args.adb, "-s", self.args.serial, "shell", shlex.join(self.probe_arguments("seed", scenario, run_id))]
            process = subprocess.Popen(command, stdout=output, stderr=errors, text=True)
            self.probe_processes.append((process, output, errors))
            with self.command_log.open("a") as stream:
                stream.write(json.dumps({"at": now(), "argv": command, "expectedTermination": "host SIGKILL of target app PID",
                                         "stdout": str((self.raw / 'seed-held-instrumentation.stdout.txt').relative_to(self.root))}) + "\n")
        deadline = time.monotonic() + 45
        while time.monotonic() < deadline:
            result = self.shell("run-as", self.package, "cat", f"files/system-recovery/{run_id}.json", label="seed-ready", check=False)
            if result.returncode == 0:
                seed = json.loads(result.stdout)
                if (seed.get("runId") != run_id or seed.get("scenario") != scenario
                        or seed.get("sourceCommit") != self.metadata["sourceCommit"]
                        or seed.get("applicationSha256") != self.metadata["apks"]["application"]["sha256"]
                        or seed.get("instrumentationSha256") != self.metadata["apks"]["instrumentation"]["sha256"]):
                    raise AssertionError("Ready fixture provenance differs from this run")
                write_json(self.raw.parent / "seed.json", seed)
                self.current_fixture["seed"] = seed; self.save()
                return seed
            time.sleep(0.5)
        raise RuntimeError("Test probe did not publish a ready fixture")

    def assert_live_window(self, seed):
        if seed["scheduled"]:
            device_seconds = self.shell("date", "+%s", label="event-device-time").stdout.strip()
            if int(device_seconds) * 1000 + 5000 >= seed["dueAt"]:
                raise Blocked("Fixture deadline arrived before the real system event; increase --seed-delay")

    def assert_no_fixture_notification(self, seed, label):
        text = self.shell("dumpsys", "notification", "--noredact", label=label).stdout
        if find_fixture_notification(text, seed, self.package):
            raise Blocked("Fixture notification already exists before the observation window; event attribution is invalid")

    def change_timezone(self, zone, label):
        command = self.restore.get("timezoneSetter")
        if not command:
            raise Blocked("Device exposes no supported real timezone setter")
        args = ["cmd", "alarm", "set-timezone", zone] if command == "alarm" else [
            "cmd", "time_zone_detector", "suggest_manual_time_zone", "--zone_id", zone]
        result = self.shell(*args, label=label, check=False)
        if result.returncode:
            raise Blocked("System timezone setter was denied")
        deadline = time.monotonic() + 15
        while time.monotonic() < deadline:
            actual = self.shell("getprop", "persist.sys.timezone", label=label + "-observed").stdout.strip()
            if actual == zone: return
            time.sleep(0.5)
        raise Blocked("System timezone did not actually change")

    def action(self, scenario, seed):
        self.assert_live_window(seed)
        self.assert_no_fixture_notification(seed, "before-event-no-fixture-notification")
        if scenario == "kill":
            pid = seed["pid"]
            pids = self.shell("pidof", self.package, label="kill-before-pids").stdout.split()
            if str(pid) not in pids:
                raise Blocked("Ready probe PID is no longer the actual application process")
            before = self.shell("run-as", self.package, "cat", f"/proc/{pid}/stat", label="kill-before-proc-stat").stdout
            result = self.shell("run-as", self.package, "kill", "-9", str(pid), label="actual-sigkill", check=False)
            if result.returncode:
                raise Blocked("Same-UID SIGKILL is unavailable; force-stop is deliberately not a substitute")
            deadline = time.monotonic() + 10
            while time.monotonic() < deadline:
                pids = self.shell("pidof", self.package, label="kill-after-pids", check=False).stdout.split()
                if str(pid) not in pids: break
                time.sleep(0.2)
            else: raise AssertionError("Old application PID survived SIGKILL")
            package = self.shell("dumpsys", "package", self.package, label="kill-stopped-state").stdout
            if not re.search(r"User 0:[^\n]*stopped=false", package):
                raise Blocked("Package is stopped; this would not be a process-death recovery test")
            self.assert_no_fixture_notification(seed, "after-kill-before-deadline-no-notification")
            self.assert_live_window(seed)
            return {"method": "same-UID SIGKILL", "killedPid": pid, "priorProcStat": before.strip(),
                    "packageStopped": False, "eventCompletedBeforeDeadline": True}
        if scenario == "reboot":
            previous = self.shell("cat", "/proc/sys/kernel/random/boot_id", label="before-real-reboot").stdout.strip()
            if not BOOT_ID.fullmatch(previous): raise Blocked("Cannot record a valid kernel boot ID before reboot")
            self.adb("reboot", label="actual-adb-reboot")
            deadline = time.monotonic() + self.args.reboot_timeout
            observed_reboot = False
            while time.monotonic() < deadline:
                state = self.adb("get-state", label="reboot-adb-state", timeout=10, check=False)
                if state.returncode == 0 and state.stdout.strip() == "device":
                    boot = self.shell("getprop", "sys.boot_completed", label="reboot-boot-completed", check=False).stdout.strip()
                    current = self.shell("cat", "/proc/sys/kernel/random/boot_id", label="reboot-new-boot-id", check=False).stdout.strip()
                    if boot == "1" and BOOT_ID.fullmatch(current) and current != previous:
                        observed_reboot = True
                        user = self.shell("dumpsys", "user", label="reboot-user-state", check=False, timeout=10)
                        # Android 15 can report boot_completed during RUNNING_UNLOCKING.
                        if not user.returncode and owner_user_unlocked(user.stdout):
                            return {"method": "adb reboot", "beforeBootId": previous, "afterBootId": current,
                                    "bootCompleted": True, "userUnlocked": True}
                time.sleep(2)
            if observed_reboot:
                raise Blocked("Real reboot completed but owner storage did not unlock before the deadline")
            raise Blocked("Real reboot did not complete with a changed kernel boot ID within the deadline")
        if scenario == "doze":
            idle = self.shell("dumpsys", "deviceidle", label="doze-before-state").stdout
            whitelist = self.shell("dumpsys", "deviceidle", "whitelist", label="doze-whitelist").stdout
            if re.search(r"(?:^|,)" + re.escape(self.package) + r"(?:,|$)", whitelist, re.MULTILINE):
                raise Blocked("Application is exempted from Doze by a permanent whitelist")
            self.await_no_exemption(wait_seconds=0)
            self.restore["dozeChanged"] = True; self.save()
            self.shell("dumpsys", "battery", "unplug", label="actual-battery-unplug")
            self.shell("input", "keyevent", "KEYCODE_SLEEP", label="actual-screen-sleep")
            self.shell("dumpsys", "deviceidle", "force-idle", "deep", label="actual-force-deep-idle", check=False)
            deep = self.shell("dumpsys", "deviceidle", "get", "deep", label="doze-deep-state").stdout.strip()
            if deep != "IDLE": raise Blocked("System did not actually enter deep IDLE")
            self.assert_no_fixture_notification(seed, "entered-idle-before-deadline-no-notification")
            self.assert_live_window(seed)
            return {"method": "framework forced deep Doze", "deepState": deep, "permanentWhitelist": False,
                    "eventCompletedBeforeDeadline": True}
        # No alarm was scheduled for this overdue fixture. The real timezone receiver must restore it.
        if seed["scheduled"]: raise AssertionError("Timezone fixture must not have an existing alarm")
        intents = self.shell("dumpsys", "activity", "intents", label="timezone-before-intents").stdout
        if f"cutedog://reminder/{seed['reminderId']}/FIRE" in intents:
            raise AssertionError("Timezone fixture unexpectedly has a pending alarm intent before timezone change")
        actual_before = self.shell("getprop", "persist.sys.timezone", label="timezone-immediately-before-setter").stdout.strip()
        if not actual_before: raise Blocked("Cannot establish the timezone immediately before the real setter")
        selected = "Etc/UTC" if actual_before != "Etc/UTC" else "Asia/Tokyo"
        self.assert_no_fixture_notification(seed, "immediately-before-timezone-setter-no-notification")
        self.change_timezone(selected, "actual-system-timezone-change")
        return {"method": "system timezone service setter", "beforeTimeZone": actual_before, "afterTimeZone": selected,
                "fixtureHadAlarm": False, "fixtureWasOverdue": True}

    def observe(self, scenario, seed):
        start = next_progress = time.monotonic()
        deadline = start + self.args.delivery_timeout
        progress = self.metadata["scenarios"][scenario]["observation"] = {"polls": 0}
        while time.monotonic() < deadline:
            result = self.shell("dumpsys", "notification", "--noredact", label="observe-active-notifications")
            found = find_fixture_notification(result.stdout, seed, self.package)
            progress.update(waitMs=round(1000 * (time.monotonic() - start)), polls=progress["polls"] + 1)
            if found:
                # The success evidence is frozen BEFORE any inspection or restoration can start the app.
                progress.update(at=now(), observedBeforeProbeRestart=True)
                if scenario == "doze":
                    state = self.shell("dumpsys", "deviceidle", "get", "deep", label="delivery-deep-state").stdout.strip()
                    progress["deepStateAtDelivery"] = state
                    if state != "IDLE": raise AssertionError("Notification appeared only after leaving deep Doze")
                write_json(self.raw.parent / "system-observation.json", {**progress, "fixtureNotification": found})
                return progress
            if time.monotonic() >= next_progress:
                print(f"{scenario}: waiting for the fixture's actual system notification", flush=True)
                next_progress = time.monotonic() + 30
            time.sleep(2)
        raise AssertionError("No matching active system notification appeared within the declared observation window")

    def verify_installed(self, package, expected):
        locations = self.shell("pm", "path", package, label="installed-" + package).stdout.splitlines()
        paths = [line.removeprefix("package:").strip() for line in locations if line.startswith("package:")]
        if len(paths) != 1 or not paths[0].endswith("/base.apk"):
            raise Blocked("Expected exactly one installed base APK, without splits: " + package)
        result = self.shell("sha256sum", paths[0], label="installed-sha256-" + package).stdout.split()
        if not result or result[0] != expected:
            raise AssertionError("Installed APK bytes differ from the supplied file: " + package)
        return {"devicePath": paths[0], "sha256": result[0]}

    def setup(self):
        if not self.args.disposable or not re.fullmatch(r"emulator-\d+", self.args.serial):
            raise Blocked("Explicit --disposable and an emulator-N serial are required; physical devices are refused")
        if self.shell("getprop", "ro.kernel.qemu", label="emulator-identity").stdout.strip() != "1":
            raise Blocked("Selected device is not an Android emulator")
        if self.shell("am", "get-current-user", label="current-user").stdout.strip() != "0":
            raise Blocked("This fixture supports only the unlocked owner user 0")
        self.metadata["api"] = int(self.shell("getprop", "ro.build.version.sdk", label="api").stdout.strip())
        if self.metadata["api"] != 35:
            raise Blocked("Recovery validation requires Android 15 (API 35)")
        activities = self.shell("dumpsys", "activity", "activities", label="initial-activities").stdout
        if re.search(r"(?:mResumedActivity|topResumedActivity)[^\n]*" + re.escape(self.package) + "/", activities):
            raise Blocked("Application UI is currently resumed; use an idle disposable emulator")
        instrumentations = self.shell("dumpsys", "activity", "instrumentation", label="initial-instrumentation").stdout
        if "Active instrumentation:" in instrumentations and re.search(r"InstrumentationRecord\{", instrumentations):
            raise Blocked("Another instrumentation run is active on this emulator")
        services = self.shell("dumpsys", "activity", "services", self.package, label="initial-services").stdout
        if "OverlayService" in services:
            raise Blocked("Stop the overlay through its normal UI before isolating this system recovery run")
        for label, path in (("application", self.args.apk), ("instrumentation", self.args.test_apk)):
            self.adb("install", "-r", "-t", path, label="install-" + label, timeout=60)
            package = self.package if label == "application" else self.test_package
            self.metadata["apks"][label]["installed"] = self.verify_installed(package, self.metadata["apks"][label]["sha256"])
        registered = self.shell("pm", "list", "instrumentation", label="installed-runners").stdout
        if not re.search(r"(?m)^instrumentation:" + re.escape(self.runner)
                         + r"\s+\(target=" + re.escape(self.package) + r"\)\s*$", registered):
            raise Blocked("SystemRecoveryProbeRunner is not registered for the selected application")
        run_as = self.shell("run-as", self.package, "id", "-u", label="probe-run-as-uid", check=False)
        if run_as.returncode:
            raise Blocked("The application must be debuggable so same-UID probe files and SIGKILL are available")
        package = self.shell("dumpsys", "package", self.package, label="initial-package").stdout
        uid = application_uid_from_outputs(package, run_as.stdout, self.package)
        self.metadata["applicationUid"] = uid["uid"]
        self.metadata["applicationUidVerification"] = uid
        write_json(self.raw / "application-uid-verification.json", uid)
        self.restore["notificationGranted"] = bool(re.search(r"android\.permission\.POST_NOTIFICATIONS: granted=true", package))
        exact = self.shell("cmd", "appops", "get", self.package, "SCHEDULE_EXACT_ALARM", label="initial-exact-appop", check=False).stdout
        self.restore["exactAlarmAppOp"] = exact_appop(exact) if self.metadata["api"] >= 31 else "not_applicable"
        self.restore["timezone"] = self.shell("getprop", "persist.sys.timezone", label="initial-timezone").stdout.strip()
        if not self.restore["timezone"]:
            raise Blocked("Cannot record the emulator's original timezone for reliable restoration")
        self.restore["autoTimeZone"] = self.shell("settings", "get", "global", "auto_time_zone", label="initial-auto-timezone").stdout.strip()
        self.restore["initialBattery"] = self.shell("dumpsys", "battery", label="initial-battery").stdout
        idle = self.shell("dumpsys", "deviceidle", label="initial-idle").stdout
        if "UPDATES STOPPED" in self.restore["initialBattery"] or "mForceIdle=true" in idle:
            raise Blocked("Emulator already has simulated battery/forced-idle state; refusing to overwrite it")
        power = self.shell("dumpsys", "power", label="initial-power").stdout
        if not re.search(r"mWakefulness=(?:Awake|Asleep|Dozing|Dreaming)\b", power):
            raise Blocked("Cannot record the emulator's current screen wakefulness")
        self.restore["screenAwake"] = "mWakefulness=Awake" in power
        alarm_help = self.shell("cmd", "alarm", "help", label="alarm-service-help", check=False).stdout
        detector_help = self.shell("cmd", "time_zone_detector", "help", label="timezone-service-help", check=False).stdout
        self.restore["timezoneSetter"] = ("alarm" if "set-timezone" in alarm_help else
                                            "detector" if "suggest_manual_time_zone" in detector_help else None)
        self.restore["permissionsChanged"] = True; self.save()
        if self.metadata["api"] >= 33:
            self.shell("pm", "grant", self.package, "android.permission.POST_NOTIFICATIONS", label="grant-notification")
        if self.metadata["api"] >= 31:
            self.shell("cmd", "appops", "set", self.package, "SCHEDULE_EXACT_ALARM", "allow", label="allow-exact-alarms")
        self.save()

    def restore_device(self):
        """Runs after measurement is frozen; no cleanup-triggered delivery can change its result."""
        errors = []
        def attempt(name, operation):
            try: operation()
            except Exception as error: errors.append({"operation": name, "error": str(error)})
        if self.restore.get("dozeChanged"):
            attempt("unforce-doze", lambda: self.shell("dumpsys", "deviceidle", "unforce", label="restore-unforce-doze"))
            attempt("reset-battery", lambda: self.shell("dumpsys", "battery", "reset", label="restore-battery"))
            attempt("restore-screen", lambda: self.shell("input", "keyevent", "KEYCODE_WAKEUP" if self.restore.get("screenAwake") else "KEYCODE_SLEEP", label="restore-screen"))
            def verify_idle_battery():
                idle = self.shell("dumpsys", "deviceidle", label="verify-restored-idle").stdout
                battery = self.shell("dumpsys", "battery", label="verify-restored-battery").stdout
                if ("mForceIdle=false" not in idle or "UPDATES STOPPED" in battery
                        or not re.search(r"^\s*level:\s*\d+", battery, re.MULTILINE)):
                    raise RuntimeError("Forced Doze or simulated battery state remains active after restoration")
            attempt("verify-idle-battery-restoration", verify_idle_battery)
            self.restore["dozeChanged"] = bool(errors)
        if self.restore.get("deepEnabledByHost"):
            def restore_deep_mode():
                self.shell("dumpsys", "deviceidle", "disable", "deep", label="restore-deep-idle-switch")
                if "mDeepEnabled=false" not in self.shell("dumpsys", "deviceidle", label="verify-original-idle-switch").stdout:
                    raise RuntimeError("Deep idle switch not restored to its original disabled state")
                self.restore["deepEnabledByHost"] = False
            attempt("restore-deep-idle-switch", restore_deep_mode)
        # Remove this fixture before restoring timezone; that restoration emits another real system event.
        if self.current_fixture:
            fixture = self.current_fixture
            def clean_fixture():
                result = self.probe("cleanup", fixture["scenario"], fixture["runId"])
                if result.get("fixtureFileRemoved") is not True:
                    raise RuntimeError("Probe did not confirm removal of its own fixture metadata")
                self.current_fixture = None
            attempt("delete-only-fixture", clean_fixture)
        if self.restore.get("timezoneChanged"):
            before_errors = len(errors)
            attempt("restore-timezone", lambda: self.change_timezone(self.restore["timezone"], "restore-original-timezone"))
            if self.restore["autoTimeZone"] == "null":
                attempt("restore-auto-timezone", lambda: self.shell("settings", "delete", "global", "auto_time_zone", label="restore-auto-timezone"))
            else:
                attempt("restore-auto-timezone", lambda: self.shell("settings", "put", "global", "auto_time_zone", self.restore["autoTimeZone"], label="restore-auto-timezone"))
            def verify_auto_zone():
                actual = self.shell("settings", "get", "global", "auto_time_zone", label="verify-restored-auto-timezone").stdout.strip()
                if actual != self.restore["autoTimeZone"]:
                    raise RuntimeError("Automatic timezone setting differs from its original state")
            attempt("verify-auto-timezone-restoration", verify_auto_zone)
            self.restore["timezoneChanged"] = len(errors) != before_errors
        self.save()
        return errors

    def restore_permissions(self):
        errors = []
        if self.restore.get("permissionsChanged"):
            commands = []
            if self.metadata.get("api", 0) >= 33:
                commands.append(("pm", "grant" if self.restore["notificationGranted"] else "revoke", self.package, "android.permission.POST_NOTIFICATIONS"))
            if self.metadata.get("api", 0) >= 31:
                commands.append(("cmd", "appops", "set", self.package, "SCHEDULE_EXACT_ALARM", self.restore["exactAlarmAppOp"]))
            for command in commands:
                try: self.shell(*command, label="restore-permission")
                except Exception as error: errors.append(str(error))
            try:
                if self.metadata.get("api", 0) >= 33:
                    package = self.shell("dumpsys", "package", self.package, label="verify-restored-notification-permission").stdout
                    granted = bool(re.search(r"android\.permission\.POST_NOTIFICATIONS: granted=true", package))
                    if granted != self.restore["notificationGranted"]:
                        raise RuntimeError("Notification permission was not restored to its original state")
                if self.metadata.get("api", 0) >= 31:
                    actual = self.shell("cmd", "appops", "get", self.package, "SCHEDULE_EXACT_ALARM", label="verify-restored-exact-appop").stdout
                    if exact_appop(actual) != self.restore["exactAlarmAppOp"]:
                        raise RuntimeError("Exact alarm app-op was not restored to its original state")
            except Exception as error:
                errors.append(str(error))
            self.restore["permissionsChanged"] = bool(errors)
        for process, output, errors_stream in self.probe_processes:
            if process.poll() is None:
                process.terminate()
                try: process.wait(timeout=5)
                except subprocess.TimeoutExpired: process.kill(); process.wait(timeout=5)
            output.close(); errors_stream.close()
        self.save()
        return errors

    def prepare_deep_idle(self, result):
        # Some API 35 system images ship with deep idle off. Only change the dedicated
        # emulator, never whitelist the app, and persist rollback before issuing the command.
        idle = self.shell("dumpsys", "deviceidle", label="doze-switch-preflight").stdout
        enabled = re.search(r"\bmDeepEnabled=(true|false)\b", idle)
        if not enabled or "mForceIdle=false" not in idle:
            raise Blocked("Cannot establish the initial deep idle switch and unforced state")
        result["deepEnabledByHost"] = enabled.group(1) == "false"
        if result["deepEnabledByHost"]:
            self.restore["deepEnabledByHost"] = True
            self.save()
            self.shell("dumpsys", "deviceidle", "enable", "deep", label="enable-deep-idle")
            if "mDeepEnabled=true" not in self.shell("dumpsys", "deviceidle", label="verify-deep-idle-switch").stdout:
                raise Blocked("Android image did not enable deep idle")

    def await_no_exemption(self, wait_seconds):
        # A previous test's wake-up can leave a temporary allowlist entry. Do not consume
        # the new fixture's alarm interval waiting for it, and never modify the allowlist.
        deadline = time.monotonic() + wait_seconds
        while True:
            text = self.shell("dumpsys", "deviceidle", "tempwhitelist", label="doze-temporary-whitelist").stdout
            if "Unknown command" in text or "Error:" in text:
                raise Blocked("Cannot inspect actual temporary Doze exemptions")
            if self.metadata["applicationUid"] % 100000 not in temporary_idle_uids(text):
                return
            if time.monotonic() >= deadline:
                raise Blocked("Application still has a temporary idle exemption")
            time.sleep(1)

    def run_scenario(self, scenario):
        result = self.metadata["scenarios"][scenario]
        start = entered = time.monotonic()
        result.update(status="running", startedAt=now(), runId=uuid.uuid4().hex, phase="preflight", phaseMs={})

        def phase(name):
            nonlocal entered
            moment = time.monotonic()
            result["phaseMs"][result["phase"]] = round((moment - entered) * 1000)
            entered = moment
            if name:
                result["phase"] = name
                self.save()
        self.raw = self.root / scenario / "raw"
        self.raw.mkdir(parents=True, exist_ok=True)
        self.save()
        try:
            if scenario == "doze":
                self.prepare_deep_idle(result)
                self.await_no_exemption(wait_seconds=30)
            if scenario == "timezone":
                if not self.restore.get("timezoneSetter"):
                    raise Blocked("This Android image exposes no supported real timezone setter")
                # Configure automatic detection before the fixture exists; its configuration
                # events must not be mistaken for the explicit timezone setter under test.
                self.restore["timezoneChanged"] = True; self.save()
                self.shell("settings", "put", "global", "auto_time_zone", "0", label="timezone-disable-auto-before-seed")
                if self.shell("settings", "get", "global", "auto_time_zone", label="timezone-auto-disabled").stdout.strip() != "0":
                    raise Blocked("Cannot disable automatic timezone detection before seeding")
            phase("seed")
            seed = self.seed(scenario, result["runId"])
            result["beforeEvent"] = self.snapshot("before-event")
            phase("event")
            result["action"] = self.action(scenario, seed)
            phase("observe")
            result["observation"] = self.observe(scenario, seed)
            result["diagnostics"] = self.snapshot("observed-before-probe-restart")
            phase("inspect")
            # Required evidence is already saved. This re-entry may disturb system notifications/alarms.
            inspection = self.probe("inspect", scenario, result["runId"])
            write_json(self.raw.parent / "database-inspection.json", inspection)
            delivery = check_inspection(inspection, seed)
            record_latency(result, seed, delivery)
            if scenario == "doze":
                verify_idle_delivery(result["observation"])
            result.update(status="passed", passedAt=now())
        except InterruptedError as error:
            result.update(status="failed", failureKind="interrupted", reason=str(error))
            raise
        except Blocked as error:
            result.update(status="blocked", failureKind="environment", reason=str(error))
        except Exception as error:
            kind = "internal"
            if isinstance(error, AssertionError):
                kind = "delivery" if result["phase"] == "observe" else "integrity"
            result.update(status="failed", failureKind=kind, reason=f"{error.__class__.__name__}: {error}")
        finally:
            phase("complete" if result["status"] == "passed" else None)
            result["durationMs"] = round((entered - start) * 1000)
            result["measurementEndedAt"] = now()
            # Freeze evidence before restoration can wake the app or change its permissions.
            # In particular, never overwrite the pre-inspection snapshot with a restarted process.
            if "diagnostics" not in result:
                try:
                    result["diagnostics"] = self.snapshot(result["status"] + "-before-cleanup")
                except Exception as error:
                    result["diagnosticError"] = type(error).__name__
            self.save()
            result["cleanupErrors"] = self.restore_device()
            if result["cleanupErrors"] and result["status"] == "passed":
                result.update(status="failed", failureKind="cleanup", phase="cleanup",
                              reason="Device state or fixture restoration failed")
            result["finishedAt"] = now()
            self.save()
        print(f"{scenario}: {result['status']}", flush=True)
        print(json.dumps({key: result.get(key) for key in ("phase", "durationMs", "failureKind",
                          "beforeEvent", "diagnostics", "observation")}), flush=True)
        if result["cleanupErrors"]:
            raise RuntimeError("Device/fixture cleanup failed; remaining scenarios will not run")


def run(args):
    if not args.disposable or not re.fullmatch(r"emulator-\d+", args.serial):
        raise ValueError("Only an explicitly --disposable emulator-N is supported")
    metadata = source_state(args.source_commit)
    apks = {}
    for name, path in (("application", args.apk), ("instrumentation", args.test_apk)):
        if not path.is_file() or path.stat().st_size == 0: raise ValueError("Missing APK: " + str(path))
        apks[name] = {"path": str(path.resolve()), "sha256": digest(path), "bytes": path.stat().st_size}
    identity = f"apk-{apks['application']['sha256']}-test-{apks['instrumentation']['sha256']}"
    if os.name == "nt":
        # Keep nested adb evidence paths below MAX_PATH. Full hashes remain in summary.json.
        root = args.output / (args.source_commit[:12] + "-" + hashlib.sha256(identity.encode()).hexdigest()[:12] + "-" + uuid.uuid4().hex[:12])
    else:
        root = args.output / ("source-" + args.source_commit) / identity / ("run-" + uuid.uuid4().hex)
    root.mkdir(parents=True, exist_ok=False)
    metadata.update(schemaVersion=1, startedAt=now(), device=args.serial, package=args.package, disposableEmulator=True, apks=apks,
                    overallStatus="not_run", scenarios={name: {"status": "not_run"} for name in args.scenarios},
                    scope="Real process SIGKILL, kernel reboot, forced framework Doze and real timezone change; force-stop and natural idle entry are not covered.")
    host = Host(args, root, metadata); host.save()
    lock_path = Path(tempfile.gettempdir()) / ("cutedog-system-recovery-" + args.serial + ".lock")
    previous_signals = {}
    def interrupted(signum, frame):
        raise InterruptedError(f"Host received signal {signum}")
    try:
        with lock_path.open("a+") as lock:
            lock_device(lock)
            for sig in (signal.SIGINT, signal.SIGTERM):
                previous_signals[sig] = signal.signal(sig, interrupted)
            try:
                metadata["overallStatus"] = "running"; host.save()
                host.setup()
                for scenario in args.scenarios: host.run_scenario(scenario)
            finally:
                # Avoid a second signal interrupting restoration. SIGKILL cannot be handled.
                for sig in previous_signals: signal.signal(sig, signal.SIG_IGN)
                host.raw = root / "final-cleanup"
                metadata["finalCleanupErrors"] = host.restore_device() + host.restore_permissions()
    except Blocked as error:
        metadata.update(hostError=f"Blocked: {error}", hostFailureKind="environment")
    except Exception as error:
        metadata["hostError"] = f"{error.__class__.__name__}: {error}"
    finally:
        for sig, handler in previous_signals.items(): signal.signal(sig, handler)
        states = [value["status"] for value in metadata["scenarios"].values()]
        metadata["overallStatus"] = "passed" if (states and all(state == "passed" for state in states)
            and not metadata.get("hostError") and not metadata.get("finalCleanupErrors")) else "not_passed"
        metadata["finishedAt"] = now(); host.save()
        hashes = {str(path.relative_to(root)): digest(path) for path in root.rglob("*")
                  if path.is_file() and path.name != "evidence-sha256.json"}
        write_json(root / "evidence-sha256.json", hashes)
        print(root, flush=True)
    return 0 if metadata["overallStatus"] == "passed" else 1


class HostBoundaryTests(unittest.TestCase):
    def uid_fixture(self, api):
        root = REPO / "scripts/tests/fixtures/system-recovery-uid"
        provenance = json.loads((root / "provenance.json").read_text())
        values = []
        for name in (f"api{api}-package.stdout.txt", f"api{api}-run-as-id.stdout.txt"):
            file = root / name
            data = file.read_bytes().replace(b"\r\n", b"\n")  # Git for Windows checkout
            self.assertEqual(len(data), provenance["files"][name]["bytes"])
            self.assertEqual(hashlib.sha256(data).hexdigest(), provenance["files"][name]["sha256"])
            values.append(data.decode("utf-8"))
        # The original CI ran verbose `id`. This derives unit-test numeric input from
        # that real stdout; it does not pretend `id -u` was already run on a device.
        verbose_uid = re.match(r"uid=(\d+)\(", values[1])
        self.assertIsNotNone(verbose_uid)
        return values[0], verbose_uid[1]

    def test_uid_matches_real_api26_and_api35_package_stdout(self):
        for api, expected, field in ((26, 10077, "userId"), (35, 10209, "appId")):
            with self.subTest(api=api):
                package, numeric = self.uid_fixture(api)
                observed = application_uid_from_outputs(package, numeric + "\n")
                self.assertEqual(observed["uid"], expected)
                self.assertEqual(observed["packageFields"], [{"field": field, "value": expected}])

    def test_uid_ignores_other_package_and_global_uid_fields(self):
        package, numeric = self.uid_fixture(35)
        unrelated = "userId=10001\n  Package [com.unrelated.app] (123):\n    userId=10002\n    User 0: installed=true\n"
        self.assertEqual(application_uid_from_outputs(unrelated + package, numeric)["uid"], 10209)

    def test_uid_rejects_conflicting_missing_or_duplicate_target_identity(self):
        package, numeric = self.uid_fixture(35)
        variants = [package.replace("    appId=10209", "    appId=10209\n    userId=10210"),
                    package.replace("    appId=10209", "    appId=10210"),
                    package.replace("    appId=10209", ""),
                    package.replace("installed=true", "installed=false"), package + package]
        for value in variants:
            with self.assertRaises(Blocked): application_uid_from_outputs(value, numeric)

    def test_uid_requires_numeric_owner_application_uid(self):
        package, numeric = self.uid_fixture(35)
        for value in ("", "0", "1010209", "10209\n10209", "uid=10209(u0_a209)", "10209 warning"):
            with self.subTest(value=value), self.assertRaises(Blocked):
                application_uid_from_outputs(package, value)

    def seed(self):
        return {"reminderId": 42, "title": "Recovery doze unique-token", "dueAt": 1234, "timeZoneId": "Etc/UTC"}
    def notification(self, title=None, tag="42"):
        return ("NotificationRecord(0x123: pkg=com.cutedog.app user=UserHandle{0} id=1 tag=" + tag + " importance=4)\n"
                "  android.title=String (" + (title or self.seed()["title"]) + ")\n")

    def test_package_binding_and_active_notification_identity(self):
        seed = self.seed()
        text = "Notification List:\n" + self.notification() + "  delivery_token=String (due:1234)\n"
        preview = text.replace(PACKAGE, PREVIEW_PACKAGE)
        self.assertIsNone(find_fixture_notification(preview, seed))
        self.assertIsNotNone(find_fixture_notification(preview, seed, PREVIEW_PACKAGE))
        self.assertIsNone(find_fixture_notification(text.replace("{0}", "{10}"), seed))
        self.assertIsNone(find_fixture_notification(text.replace("tag=42", "tag=42-other"), seed))
        with self.assertRaises(AssertionError):
            find_fixture_notification(text.replace("due:1234", "due:12340"), seed)
        package, uid = self.uid_fixture(35)
        preview_dump = package.replace(PACKAGE, PREVIEW_PACKAGE)
        self.assertTrue(application_uid_from_outputs(preview_dump, uid, PREVIEW_PACKAGE)["crossChecked"])
        with self.assertRaises(Blocked):
            application_uid_from_outputs(preview_dump, uid)
        runner = Host(argparse.Namespace(package=PREVIEW_PACKAGE), Path("."), {}).runner
        self.assertEqual(runner, PREVIEW_PACKAGE + ".test/com.cutedog.app.reminder.SystemRecoveryProbeRunner")

    def test_pending_alarm_excludes_history_and_other_occurrences(self):
        text = (
            "  2 pending alarms: \n"
            "    RTC_WAKEUP #1: Alarm{f0ab92a type 0 origWhen 1234 whenElapsed 25 com.cutedog.app}\n"
            "      tag=*walarm*:com.cutedog.app.reminder.FIRE\n"
            "      type=RTC_WAKEUP window=0 exactAllowReason=permission count=0 flags=0x5\n"
            "    RTC_WAKEUP #0: Alarm{f0ab92b type 0 origWhen 1300 whenElapsed 91 com.cutedog.app}\n"
            "      tag=*walarm*:com.cutedog.app.reminder.RECONCILE\n"
            "  LazyAlarmStore stats:\n  Alarm Stats:\n    *walarm*:com.cutedog.app.reminder.FIRE\n")
        self.assertEqual(alarm_signals(text, PACKAGE, 1234),
                         {"alarmPending": True, "reconcilePending": True, "window": "0", "flags": "0x5"})
        self.assertFalse(alarm_signals(text, PACKAGE, 123)["alarmPending"])
        self.assertFalse(alarm_signals(text, PREVIEW_PACKAGE, 1234)["reconcilePending"])
        self.assertIsNone(alarm_signals(text.replace("2 pending", "3 pending"), PACKAGE, 1234)["alarmPending"])
        self.assertIsNone(alarm_signals("Unknown command", PACKAGE, 1234)["alarmPending"])

    def test_stages_are_scoped_redacted_and_do_not_claim_primary_delivery_on_recovery(self):
        seed = {**self.seed(), "scheduled": True}
        logs = "\n".join("I CuteDogReminders: phase=" + line for line in (
            "scheduled id=42 due=1234", "received id=42 due=12340", "received id=420 due=1234",
            "reconciled id=42 due=1234", "notified id=42 due=1234 PRIVATE"))
        signals = delivery_signals({"logcat": logs, "exact-appop": "SCHEDULE_EXACT_ALARM: allow",
                                    "deviceidle": "mState=IDLE mLightState=OVERRIDE",
                                    "package": "android.permission.POST_NOTIFICATIONS: granted=true"}, seed, PACKAGE)
        self.assertEqual(signals["stages"], ["scheduled", "reconciled", "notified"])
        self.assertEqual(signals["deepState"], "IDLE")
        self.assertEqual(signals["exactAlarmMode"], "allow")
        self.assertTrue(signals["notificationGranted"])
        self.assertFalse(signals["receiverObserved"])
        self.assertNotIn("PRIVATE", json.dumps(signals))
        for markers, route in ((signals["stages"], "reconciled"), (["received"], "primary"),
                               (["received", "reconciled"], "reconciled"), ([], "unconfirmed")):
            result = {"observation": {}, "diagnostics": {"stages": markers}}
            record_latency(result, seed, {"lastAttemptAt": 1600})
            self.assertEqual(result["observation"], {"path": route, "attemptDelayMs": 366})

    def test_temporary_exemption_must_expire_before_seeding(self):
        host = Host(argparse.Namespace(), Path("."), {"applicationUid": 10209})
        exempt = subprocess.CompletedProcess([], 0, "UID=10209: duration=1000\n", "")
        clear = subprocess.CompletedProcess([], 0, "UID=10210: duration=1000\n", "")
        with mock.patch.object(host, "shell", side_effect=[exempt, clear, exempt]) as shell, mock.patch.object(time, "sleep"):
            host.await_no_exemption(30)
            self.assertEqual(shell.call_count, 2)
            with self.assertRaises(Blocked):
                host.await_no_exemption(0)

    def test_doze_notification_must_arrive_in_deep_idle(self):
        text = "Notification List:\n" + self.notification()
        for state in ("ACTIVE", "IDLE"):
            with self.subTest(state=state), tempfile.TemporaryDirectory() as tmp:
                host = Host(argparse.Namespace(delivery_timeout=660), Path(tmp), {"scenarios": {"doze": {}}})
                responses = [subprocess.CompletedProcess([], 0, s, "") for s in (text, state)]
                with mock.patch.object(host, "shell", side_effect=responses):
                    if state == "ACTIVE":
                        with self.assertRaises(AssertionError):
                            host.observe("doze", self.seed())
                    else:
                        observed = host.observe("doze", self.seed())
                        self.assertEqual(observed["deepStateAtDelivery"], "IDLE")
                        self.assertNotIn(self.seed()["title"], json.dumps(observed))

    def test_only_actual_active_notification_matches(self):
        text = "Notification List:\n  " + self.notification() + "Enqueued Notification List:\n"
        self.assertIsNotNone(find_fixture_notification(text, self.seed()))
        for suffix in ("Enqueued Notification List:", "Snoozed Notification List:", "Archive:"):
            with self.subTest(section=suffix):
                self.assertIsNone(find_fixture_notification("Notification List:\n" + suffix + "\n" + self.notification(), self.seed()))
        self.assertIsNone(find_fixture_notification("Notification List:\n" + self.notification(tag="420"), self.seed()))
        self.assertIsNone(find_fixture_notification("Notification List:\n" + self.notification(title="old fixture"), self.seed()))
        with self.assertRaises(Blocked): find_fixture_notification(self.notification(), self.seed())
    def test_aosp_empty_notification_dump_is_a_valid_empty_state(self):
        for suffix in ("", "mSystemReady=true\n"):
            text = "Current Notification Manager state:\n  mArchive=Archive (0 notifications)\n  Ranking Config:\n" + suffix
            self.assertEqual(active_notification_records(text), [])
            self.assertIsNone(find_fixture_notification(text, self.seed()))
        with self.assertRaises(Blocked): active_notification_records("Permission Denial: cannot dump notification")
        with self.assertRaises(Blocked): active_notification_records("mSystemReady=true\n")

    def test_duplicate_notification_is_not_success(self):
        with self.assertRaises(AssertionError):
            find_fixture_notification("Current Notification List:\n" + self.notification() * 2, self.seed())
    def test_real_temporary_whitelist_format(self):
        self.assertEqual(temporary_idle_uids("Temp whitelist schedule:\n    UID=10123: duration=1000 reason=test\n    UID=1000: duration=1000\n"), {10123, 1000})
        self.assertEqual(temporary_idle_uids(""), set())
        self.assertEqual(exact_appop("No operations."), "default")
        self.assertEqual(exact_appop("SCHEDULE_EXACT_ALARM: allow; time=123"), "allow")
        with self.assertRaises(Blocked): exact_appop("Unknown operation")

    def test_boot_unlock_requires_owner_user(self):
        self.assertTrue(owner_user_unlocked("UserInfo{0:Owner:c13}\n  State: RUNNING_UNLOCKED\n"))
        self.assertTrue(owner_user_unlocked("Started users state: {0=RUNNING_UNLOCKED, 10=RUNNING_LOCKED}"))
        self.assertFalse(owner_user_unlocked("UserInfo{0:Owner:c13}\n State: RUNNING_LOCKED\nUserInfo{10:Guest:1}\n State: RUNNING_UNLOCKED\n"))
        self.assertFalse(owner_user_unlocked("Started users state: {0=RUNNING_LOCKED, 10=RUNNING_UNLOCKED}"))

    def test_probe_requires_actual_success_code(self):
        self.assertEqual(probe_result('INSTRUMENTATION_RESULT: recovery={"status":"ok"}\nINSTRUMENTATION_CODE: -1\n')["status"], "ok")
        for value in ('INSTRUMENTATION_CODE: -1\n', 'INSTRUMENTATION_RESULT: recovery={"status":"ok"}\nINSTRUMENTATION_CODE: 0\n'):
            with self.assertRaises(RuntimeError): probe_result(value)
    def test_inspection_rejects_replay_or_changed_schedule(self):
        seed = self.seed()
        result = {"readOnly": True, "fixture": seed, "item": {"id": 42, "dueAt": 1234, "timeZoneId": "Etc/UTC",
                   "title": seed["title"], "completed": False}, "deliveries": [{"reminderId": 42, "token": "due:1234",
                   "status": "sent", "attempts": 1, "dueAt": 1234, "isSnooze": False}]}
        check_inspection(result, seed)
        result["deliveries"][0]["attempts"] = 2
        with self.assertRaises(AssertionError): check_inspection(result, seed)
        result["deliveries"][0]["attempts"] = 1
        result["item"]["dueAt"] = 5678
        with self.assertRaises(AssertionError): check_inspection(result, seed)


    def test_idle_preflight_preserves_enabled_and_refuses_unknown_or_forced_state(self):
        with tempfile.TemporaryDirectory() as temporary:
            host = Host(argparse.Namespace(serial="emulator-5554"), Path(temporary), {})
            with mock.patch.object(host, "shell") as shell:
                shell.return_value.stdout = "mDeepEnabled=true mForceIdle=false"
                result = {}
                host.prepare_deep_idle(result)
                self.assertFalse(result["deepEnabledByHost"])
                for state in ("mForceIdle=false", "mDeepEnabled=false mForceIdle=true"):
                    shell.return_value.stdout = state
                    with self.assertRaises(Blocked):
                        host.prepare_deep_idle({})
                self.assertEqual(host.restore_device(), [])
                self.assertEqual([call.args for call in shell.call_args_list], [("dumpsys", "deviceidle")] * 3)

    def test_disabled_idle_is_restored_even_when_enabling_is_inconclusive(self):
        for enabled in (True, False):
            with self.subTest(enabled=enabled), tempfile.TemporaryDirectory() as temporary:
                host = Host(argparse.Namespace(serial="emulator-5554"), Path(temporary), {})
                off = "mDeepEnabled=false mForceIdle=false"
                responses = [off, "", "mDeepEnabled=true" if enabled else off, "", off]
                outputs = [subprocess.CompletedProcess([], 0, item, "") for item in responses]
                with mock.patch.object(host, "shell", side_effect=outputs) as shell:
                    if enabled:
                        host.prepare_deep_idle({})
                    else:
                        with self.assertRaises(Blocked):
                            host.prepare_deep_idle({})
                    self.assertTrue(host.restore["deepEnabledByHost"])
                    self.assertEqual(host.restore_device(), [])
                    self.assertFalse(host.restore["deepEnabledByHost"])
                    self.assertEqual(shell.call_args_list[1].args[-2:], ("enable", "deep"))
                    self.assertEqual(shell.call_args_list[3].args[-2:], ("disable", "deep"))

    def test_cleanup_attempts_all_independent_restorations(self):
        with tempfile.TemporaryDirectory() as temporary:
            args = argparse.Namespace(serial="emulator-5554")
            host = Host(args, Path(temporary), {})
            host.restore = {"dozeChanged": True, "screenAwake": True, "timezoneChanged": True,
                            "timezone": "Etc/UTC", "autoTimeZone": "1"}
            host.current_fixture = {"scenario": "timezone", "runId": "a" * 32}
            calls = []
            def shell(*words, **kwargs):
                calls.append(words)
                if "unforce" in words: raise RuntimeError("emulated unforce failure")
                output = ("mForceIdle=false" if words == ("dumpsys", "deviceidle") else "level: 100" if words == ("dumpsys", "battery")
                          else "1" if words[:2] == ("settings", "get") else "")
                return subprocess.CompletedProcess(words, 0, output, "")
            with mock.patch.object(host, "shell", side_effect=shell), mock.patch.object(
                    host, "probe", side_effect=RuntimeError("emulated probe failure")), mock.patch.object(
                    host, "change_timezone", side_effect=RuntimeError("emulated timezone failure")):
                errors = host.restore_device()
            self.assertEqual(len(errors), 3)
            self.assertIn(("dumpsys", "battery", "reset"), calls)
            self.assertIn(("input", "keyevent", "KEYCODE_WAKEUP"), calls)
            self.assertIn(("settings", "put", "global", "auto_time_zone", "1"), calls)
            self.assertIsNotNone(host.current_fixture)
            self.assertTrue(host.restore["timezoneChanged"])
            self.assertTrue(host.restore["dozeChanged"])

    def test_idle_recovery_does_not_hide_a_primary_delivery_regression(self):
        verify_idle_delivery({"path": "primary", "attemptDelayMs": 250})
        # Diagnostic logcat may be truncated. Timestamps are durable database evidence.
        verify_idle_delivery({"path": "unconfirmed", "attemptDelayMs": 300})
        for result in ({"path": "reconciled", "attemptDelayMs": 450},
                       {"attemptDelayMs": -1}, {"attemptDelayMs": 120_000}, {}):
            with self.subTest(observation=result), self.assertRaises(AssertionError):
                verify_idle_delivery(result)

    def test_failed_system_observation_never_reenters_inspection(self):
        with tempfile.TemporaryDirectory() as temporary:
            metadata = {"scenarios": {"kill": {"status": "not_run"}}}
            host = Host(argparse.Namespace(serial="emulator-5554"), Path(temporary), metadata)
            with mock.patch.object(host, "seed", return_value=self.seed()), mock.patch.object(host, "snapshot", return_value={}), \
                    mock.patch.object(host, "action", return_value={"method": "fixture"}), \
                    mock.patch.object(host, "observe", side_effect=AssertionError("no system notification")), \
                    mock.patch.object(host, "probe") as probe, \
                    mock.patch.object(host, "restore_device", return_value=[]) as cleanup:
                with mock.patch("builtins.print"):
                    host.run_scenario("kill")
            probe.assert_not_called()
            cleanup.assert_called_once()
            self.assertEqual(metadata["scenarios"]["kill"]["status"], "failed")
            self.assertEqual(metadata["scenarios"]["kill"]["failureKind"], "delivery")
            self.assertEqual(metadata["scenarios"]["kill"]["phase"], "observe")
            self.assertIn("observe", metadata["scenarios"]["kill"]["phaseMs"])
            self.assertIn("measurementEndedAt", metadata["scenarios"]["kill"])

    def test_event_window_rejects_an_already_due_fixture(self):
        with tempfile.TemporaryDirectory() as temporary:
            host = Host(argparse.Namespace(serial="emulator-5554"), Path(temporary), {})
            seed = {**self.seed(), "scheduled": True, "dueAt": 15_000}
            with mock.patch.object(host, "shell", return_value=subprocess.CompletedProcess([], 0, "11\n", "")):
                with self.assertRaises(Blocked): host.assert_live_window(seed)
            text = "Notification List:\n" + self.notification()
            with mock.patch.object(host, "shell", return_value=subprocess.CompletedProcess([], 0, text, "")):
                with self.assertRaises(Blocked): host.assert_no_fixture_notification(self.seed(), "fixture")

    def test_permission_restore_continues_after_one_failure(self):
        with tempfile.TemporaryDirectory() as temporary:
            host = Host(argparse.Namespace(serial="emulator-5554"), Path(temporary), {"api": 35})
            host.restore = {"permissionsChanged": True, "notificationGranted": False, "exactAlarmAppOp": "default"}
            def restore_shell(*words, **kwargs):
                if words[:2] == ("pm", "revoke"): raise RuntimeError("emulated revoke failure")
                return subprocess.CompletedProcess(words, 0, "No operations." if words[:3] == ("cmd", "appops", "get") else "", "")
            with mock.patch.object(host, "shell", side_effect=restore_shell) as shell:
                errors = host.restore_permissions()
            self.assertEqual(shell.call_count, 4)
            self.assertEqual(len(errors), 1)
            self.assertTrue(host.restore["permissionsChanged"])


def main():
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    commands = parser.add_subparsers(dest="command", required=True)
    commands.add_parser("self-test", help="Host parser/policy tests only; never claims Android execution")
    execute = commands.add_parser("run")
    execute.add_argument("--serial", required=True)
    execute.add_argument("--disposable", action="store_true")
    execute.add_argument("--package", choices=(PACKAGE, PREVIEW_PACKAGE), default=PACKAGE)
    execute.add_argument("--apk", type=Path, required=True)
    execute.add_argument("--test-apk", type=Path, required=True)
    execute.add_argument("--source-commit", required=True)
    execute.add_argument("--output", type=Path, default=REPO / "artifacts/system-recovery")
    execute.add_argument("--adb", default=shutil.which("adb") or "/workspace/tooling/android-sdk/platform-tools/adb")
    execute.add_argument("--scenarios", nargs="+", choices=SCENARIOS, default=list(SCENARIOS))
    execute.add_argument("--seed-delay", type=int, choices=range(20, 181), metavar="20..180", default=60)
    execute.add_argument("--delivery-timeout", type=int, default=660)
    execute.add_argument("--reboot-timeout", type=int, default=240)
    args = parser.parse_args()
    if args.command == "self-test":
        suite = unittest.defaultTestLoader.loadTestsFromTestCase(HostBoundaryTests)
        return 0 if unittest.TextTestRunner(verbosity=2).run(suite).wasSuccessful() else 1
    if len(set(args.scenarios)) != len(args.scenarios): parser.error("Do not repeat a scenario")
    if args.delivery_timeout < 20 or args.reboot_timeout < 30: parser.error("Observation/reboot timeouts are too short")
    return run(args)


if __name__ == "__main__":
    try:
        raise SystemExit(main())
    except (ValueError, OSError) as error:
        raise SystemExit(str(error)) from error
