#!/usr/bin/env -S uv run python3
"""Exercise release.sh from outside a disposable checkout, without GitHub or an SDK."""

import hashlib
from pathlib import Path
import re
import shutil
import subprocess
import tempfile
import unittest


GAMES = ("AbyssalGarden", "CrimsonLoong", "OilPaint3D", "StarDrift", "SkyCoaster")
COLLECTION = ("--games", "v2.0.0")
SINGLE = ("--app", "StarDrift", "v2.0.0")

# The test PATH contains only the tools below and explicitly selected utilities.
# APK doubles contain the app and variant so renaming a file cannot change its manifest.
TOOLS = r"""#!/bin/bash
set -eu
tool=${0##*/}
echo "$tool" >> "$LOG"
if [[ "$*" == *stdin_probe* ]] || env | grep -q stdin_probe; then
  echo leaked >> "$LOG"
  exit 98
fi
case "$tool" in
  git)
    case "$3" in
      remote) echo https://github.com/example/fixture.git ;;
      rev-parse) echo "$OID" ;;
      status) ;;
      ls-remote)
        printf '%s\trefs/heads/main\n' "$OID"
        if [[ "$FAIL" == tag ]]; then echo existing; fi ;;
      *) exit 90 ;;
    esac ;;
  gh)
    printf '%s\n' "$@" > "$LOG.args"
    [[ "$FAIL" != upload ]] || exit 32 ;;
  shasum|sha256sum)
    if [[ "$FAIL" == checksum && "$*" == *"-c "* ]]; then exit 33; fi
    exec "$CHECKSUM" "$@" ;;
  keytool)
    read -r probe
    [[ "$probe" == stdin_probe ]]
    printf fixture ;;
  gradlew)
    app=${PWD##*/}
    [[ "$app" != "$FAIL" ]] || exit 31
    variant=debug file=app-debug.apk
    if [[ "$*" == *assembleRelease* ]]; then
      variant=release file=app-release-unsigned.apk
    fi
    dir=app/build/outputs/apk/$variant
    mkdir -p "$dir"
    echo "$app $variant" > "$dir/$file"
    if [[ "$app" == SkyCoaster && -n "${STAGE:-}" ]]; then
      first="$STAGE/AbyssalGarden-v2.0.0-release.apk"
      case "$FAIL" in
        extra) cp "$dir/$file" "$STAGE/.extra.APK" ;;
        missing) mv "$first" "$HOME/removed" ;;
        renamed) mv "$first" "$STAGE/stray.apk" ;;
        changed) echo replaced > "$first" ;;
        link) mv "$HOME/link" "$first" ;;
        collision) echo existing > "$STAGE/SkyCoaster-v2.0.0-release.apk" ;;
        manifest) echo existing > "$STAGE/SHA256SUMS.txt" ;;
      esac
    fi
    echo '{"outputFile": "app-release-unsigned.apk"}' > "$dir/output-metadata.json" ;;
  aapt)
    read -r app variant < "$3"
    if [[ "$2" == xmltree ]]; then
      if [[ "$FAIL" == testOnly ]]; then echo 'android:testOnly(0x01010272)=(type 0x12)0xffffffff'; fi
      exit 0
    fi
    [[ "$2" == badging ]]
    major=2
    if [[ "$app" == HelloPico || "$app" == IPhoneDuo || "$FAIL" == legacy ]]; then major=1; fi
    code=${major}0000
    if [[ "$FAIL" == code ]]; then code=1; fi
    pkg=$(echo "$app" | tr '[:upper:]' '[:lower:]')
    echo "package: name='com.riba2534.$pkg' versionCode='$code' versionName='$major.0.0' sdk"
    echo "native-code: 'arm64-v8a'"
    echo "launchable-activity: name='main'"
    if [[ "$variant" == debug || "$FAIL" == debug ]]; then echo application-debuggable; fi ;;
  apksigner)
    if [[ "$1" == sign ]]; then
      read -r probe
      [[ "$probe" == stdin_probe ]]
      while [[ "$1" != --out ]]; do shift; done
      cp "$3" "$2"
      if [[ "$FAIL" == signedDebug ]]; then echo 'StarDrift debug' > "$2"; fi
    else
      echo "Number of signers: 1"
      if [[ "$FAIL" == signer ]]; then PIN=wrong; fi
      echo "Signer #1 certificate SHA-256 digest: $PIN"
    fi ;;
  zipalign) [[ "$FAIL" != alignment ]] ;;
  *) exit 91 ;;
esac
"""


class ReleaseTest(unittest.TestCase):
    def setUp(self):
        tmp = tempfile.TemporaryDirectory(prefix="release-test-")
        self.addCleanup(tmp.cleanup)
        base = Path(tmp.name).resolve()
        self.root = base / "checkout"
        self.cwd = base / "outside"
        self.script = self.root / "scripts/release.sh"
        self.log = base / "calls"
        self.args = base / "calls.args"
        binary = base / "bin"
        sdk = base / "sdk/build-tools/35.0.0"
        for directory in (self.cwd, self.script.parent, binary, sdk):
            directory.mkdir(parents=True)
        pin = hashlib.sha256(b"fixture").hexdigest()
        source = Path(__file__).with_name("release.sh").read_text()
        self.script.write_text(re.sub(r"(?m)^V1_SIGNER=.*$", "V1_SIGNER=" + pin, source))
        for name in "awk basename cat cp cut dirname du env grep mkdir mv sed tr".split():
            (binary / name).symlink_to(shutil.which(name))
        checksum = shutil.which("shasum") or shutil.which("sha256sum")
        tools = [binary / name for name in ("gh", "git", "keytool", "java", Path(checksum).name)]
        tools += [sdk / name for name in ("apksigner", "zipalign", "aapt")]
        tools += [self.root / name / "gradlew" for name in (*GAMES, "IPhoneDuo", "HelloPico")]
        for tool in tools:
            tool.parent.mkdir(exist_ok=True)
            tool.write_text(TOOLS)
            tool.chmod(0o700)
        self.env = dict(HOME=str(base), PATH=str(binary), JAVA_HOME=str(base),
                        ANDROID_HOME=str(base / "sdk"), PICO_KEYSTORE=str(binary / "java"),
                        PICO_KEY_ALIAS="fixture", LOG=str(self.log), OID="a" * 40, PIN=pin,
                        CHECKSUM=checksum)

    def invoke(self, *args, fail="", ok=False, uploads=0):
        self.log.write_text("")
        proc = subprocess.run(["/bin/bash", self.script, *args], cwd=self.cwd,
                              env=dict(self.env, FAIL=fail), input="stdin_probe\n",
                              capture_output=True, text=True, timeout=30)
        calls = self.log.read_text().splitlines()
        self.assertNotIn("leaked", calls)
        self.assertNotIn("stdin_probe", proc.stdout + proc.stderr)
        self.assertEqual(calls.count("gh"), uploads)
        self.assertEqual(proc.returncode == 0, ok, proc.stderr.replace(self.env["HOME"], "<fixture>"))
        return calls

    def test_missing_values_have_no_side_effects(self):
        for opt in [("--games",), ("--all",), ("--app",), ("--app", "StarDrift"),
                    (*COLLECTION, "--publish", "--out-dir"),
                    (*COLLECTION, "--publish", "--notes-file")]:
            for tail in [(), ("",), ("  ",), ("--dry-run",), ("--release",), ("--prerelease",), ("-h",)]:
                with self.subTest(option=opt[-1], value=tail):
                    if opt[-1] == "--notes-file" and tail and tail[0].startswith("-"):
                        (self.cwd / tail[0]).touch()
                    before = set(self.cwd.iterdir())
                    self.assertEqual(self.invoke(*opt, *tail), [])
                    self.assertEqual(set(self.cwd.iterdir()), before)
                    self.assertFalse((self.root / "dist").exists())

    def test_publish_requires_release(self):
        for args in [(*SINGLE, "--publish", "--out-dir", "--release"),
                     (*SINGLE, "--publish", "--out-dir", "--prerelease"),
                     (*SINGLE, "--publish"), ("--all", "v2.0.0", "--publish"),
                     (*COLLECTION, "--publish", "--dry-run"),
                     (*COLLECTION, "--publish", "--skip-tests"),
                     (*COLLECTION, "--publish", "--skip-build")]:
            with self.subTest(args=args):
                self.assertEqual(self.invoke(*args), [])
        self.assertEqual(list(self.cwd.iterdir()), [])

    def test_single_publication_preserves_path_arguments(self):
        (self.cwd / "release notes.md").touch()
        self.invoke(*SINGLE, "--publish", "--release", "--prerelease", "--out-dir", "two words",
                    "--notes-file", "release notes.md", ok=True, uploads=1)
        args = self.args.read_text().splitlines()
        self.assertEqual(args[:3], ["release", "create", "star-drift-v2.0.0"])
        self.assertIn(str(self.cwd / "two words/StarDrift-v2.0.0-release.apk"), args)
        self.assertEqual(args[args.index("--notes-file") + 1], "release notes.md")
        self.assertIn("--prerelease", args)
        (self.cwd / "--notes").touch()
        self.invoke(*SINGLE, "--release", "--dry-run", "--notes-file", "./--notes",
                    "--out-dir", "./--release", ok=True)

    def test_debug_checks_actual_apk_even_when_reusing(self):
        self.invoke(*SINGLE, "--skip-tests", "--out-dir", "first", ok=True)
        self.env.pop("JAVA_HOME")
        calls = self.invoke(*SINGLE, "--skip-build", "--out-dir", "copy", ok=True)
        self.assertNotIn("gradlew", calls)
        for version, failure in [("v1.0.0", ""), ("v2.0.0", "code")]:
            out = "bad-" + version
            self.invoke("--app", "StarDrift", version, "--skip-build", "--out-dir", out, fail=failure)
            self.assertEqual(list((self.cwd / out).iterdir()), [])

    def test_legacy_requires_one_version(self):
        self.invoke("--all", "v2.0.0", "--dry-run", "--out-dir", "mixed")
        self.assertFalse((self.cwd / "mixed/SHA256SUMS.txt").exists())
        self.assertFalse(list((self.cwd / "mixed").glob("IPhoneDuo*")))
        self.invoke("--all", "v1.0.0", "--out-dir", "first", fail="legacy", ok=True)
        self.assertEqual(len((self.cwd / "first/SHA256SUMS.txt").read_text().splitlines()), 6)

    def test_bad_release_never_uploads(self):
        for failure in ("debug", "signedDebug", "testOnly", "signer", "alignment", "code", "tag", "checksum"):
            with self.subTest(failure=failure):
                self.invoke(*SINGLE, "--publish", "--release", "--out-dir", failure, fail=failure)
                self.assertFalse((self.cwd / failure / "SHA256SUMS.txt").exists())

    def test_gradle_output_cannot_be_the_staging_directory(self):
        for args, app in [((*SINGLE, "--release"), "StarDrift"), (COLLECTION, "AbyssalGarden")]:
            with self.subTest(app=app):
                out = self.root / app / "app/build/outputs/apk/release"
                # Each invocation uses an output directory absent before Gradle runs.
                self.assertFalse(out.exists())
                self.invoke(*args, "--publish", "--out-dir", out)
                self.assertEqual((out / "app-release-unsigned.apk").read_text(), f"{app} release\n")
                self.assertFalse((out / "SHA256SUMS.txt").exists())
                self.assertFalse((out / ".SHA256SUMS.tmp").exists())
                self.assertEqual(self.invoke(*args, "--publish", "--out-dir", out), [])

    def test_staged_files_must_match_verified_apks(self):
        same = self.cwd / "same"
        same.write_text("AbyssalGarden release\n")
        (self.cwd.parent / "link").symlink_to(same)
        for fault in ("extra", "missing", "renamed", "changed", "link", "collision", "manifest"):
            with self.subTest(fault=fault):
                out = self.cwd / fault
                self.env["STAGE"] = str(out)
                self.invoke(*COLLECTION, "--publish", "--out-dir", out, fail=fault)
                manifest = out / "SHA256SUMS.txt"
                if fault == "manifest":
                    self.assertEqual(manifest.read_text(), "existing\n")
                else:
                    self.assertFalse(manifest.exists())
                if fault == "collision":
                    self.assertEqual((out / "SkyCoaster-v2.0.0-release.apk").read_text(), "existing\n")

    def test_manifest_contains_only_staged_files_in_filename_order(self):
        for args, apps in [(COLLECTION, GAMES), ((*SINGLE, "--release"), ("StarDrift",))]:
            with self.subTest(mode=args[0]):
                out = self.cwd / ("release " + args[0])
                self.invoke(*args, "--publish", "--out-dir", out, ok=True, uploads=1)
                apks = sorted(out / f"{name}-v2.0.0-release.apk" for name in apps)
                expected = "".join(f"{hashlib.sha256(p.read_bytes()).hexdigest()}  {p.name}\n" for p in apks)
                manifest = out / "SHA256SUMS.txt"
                self.assertEqual(manifest.read_text(), expected)
                self.assertCountEqual(self.args.read_text().splitlines()[3:4+len(apks)],
                                      [str(p) for p in (*apks, manifest)])

    def test_collection_failure_and_retry(self):
        args = (*COLLECTION, "--publish", "--out-dir")
        self.invoke(*args, "partial", fail="OilPaint3D")
        self.assertFalse((self.cwd / "partial/SHA256SUMS.txt").exists())
        self.invoke(*args, "interrupted", fail="upload", uploads=1)
        for name in ("partial", "interrupted"):
            self.assertEqual(self.invoke(*args, name), [])
        self.invoke(*COLLECTION, ok=True)
        out = self.root / "dist/v2.0.0"
        names = {app + "-v2.0.0-release.apk" for app in GAMES}
        self.assertEqual({p.name for p in out.iterdir()}, names | {"SHA256SUMS.txt"})
        self.invoke(*args, "retry", ok=True, uploads=1)
        files = [Path(a).name for a in self.args.read_text().splitlines() if a.endswith(".apk")]
        self.assertCountEqual(files, names)
        self.assertEqual((out / "SHA256SUMS.txt").read_bytes(),
                         (self.cwd / "retry/SHA256SUMS.txt").read_bytes())


if __name__ == "__main__":
    unittest.main()
