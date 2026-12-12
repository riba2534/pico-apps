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
HARBOR = ("--app", "NeonHarbor", "v2.1.0", "--release")
DAILY = ("--daily", "v2.2.0", "--release")
DAILY_APPS = ("TidePong", "LanternLanes", "PulseFoundry", "ClockworkIsles")
DAILY_FILES = tuple(f"{app}-v2.2.0-release.apk" for app in DAILY_APPS)
HARBOR_TAG = "neon-harbor-v2.1.0"
HARBOR_APK = "NeonHarbor-v2.1.0-release.apk"

# The test PATH contains only the tools below and explicitly selected utilities.
# APK doubles contain the app and variant so renaming a file cannot change its manifest.
TOOLS = r"""#!/bin/bash
set -eu
tool=${0##*/}
harbor="${STAGE:-$HOME}/NeonHarbor-v2.1.0-release.apk"
first="${STAGE:-$HOME}/TidePong-v2.2.0-release.apk"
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
      status) if [[ "$FAIL" == dirty ]]; then echo changed; fi ;;
      ls-remote)
        if [[ "$FAIL" == stale ]]; then OID=outdated; fi
        printf '%s\trefs/heads/main\n' "$OID"
        if [[ -f "$first" ]]; then
          case "$FAIL" in
            late-swap) echo changed >> "$first" ;;
            late-link) mv "$HOME/link" "$first" ;;
            late-extra) echo old > "$STAGE/NeonHarbor-v2.1.0-release.apk" ;;
            late-list) echo extra >> "$STAGE/.SHA256SUMS.tmp" ;;
            late-tag) echo existing ;;
            late-empty) mv "$STAGE" "$HOME/all"; mkdir "$STAGE" ;;
            late-dir) mv "$STAGE" "$HOME/moved"; ln -s "$HOME/moved" "$STAGE" ;;
          esac
        fi
        if [[ -f "$harbor" ]]; then
          case "$FAIL" in
            late-swap) echo changed >> "$harbor" ;;
            late-link) mv "$HOME/link" "$harbor" ;;
            late-extra) echo other > "$STAGE/.extra.APK" ;;
            late-list) echo extra >> "$STAGE/.SHA256SUMS.tmp" ;;
            late-tag) echo existing ;;
          esac
        fi
        if [[ "$FAIL" == tag ]]; then echo existing; fi ;;
      *) exit 90 ;;
    esac ;;
  gh)
    printf '%s\n' "$@" > "$LOG.args"
    [[ "$FAIL" != upload ]] || exit 32 ;;
  shasum|sha256sum)
    if [[ "$FAIL" == checksum && "$*" == *"-c "* ]]; then exit 33; fi
    if [[ "$*" == *"-c "* && "$FAIL" == changed-list ]]; then
      "$CHECKSUM" "$@"
      echo extra >> .SHA256SUMS.tmp
      exit 0
    fi
    if [[ "$FAIL" == post-list && "$PWD" == "$STAGE" && -f SHA256SUMS.txt ]]; then
      echo changed >> SHA256SUMS.txt
    fi
    exec "$CHECKSUM" "$@" ;;
  keytool)
    read -r probe
    [[ "$probe" == stdin_probe ]]
    printf fixture ;;
  gradlew)
    app=${PWD##*/}
    [[ "$*" == *"--no-daemon --max-workers=1" ]] || exit 92
    [[ "$app" != "$FAIL" ]] || exit 31
    variant=debug file=app-debug.apk
    if [[ "$*" == *assembleRelease* ]]; then
      variant=release file=app-release-unsigned.apk
    fi
    dir=app/build/outputs/apk/$variant
    mkdir -p "$dir"
    echo "$app $variant" > "$dir/$file"
    if [[ "$app" == TidePong ]]; then
      [[ "$*" == ":app:testReleaseUnitTest :app:lintRelease :app:assembleRelease "* ]] || exit 93
      case "$FAIL" in
        source-link) mv "$dir/$file" "$HOME/raw"; ln -s "$HOME/raw" "$dir/$file" ;;
        no-source) mv "$dir/$file" "$HOME/raw" ;;
        metadata) echo '{}' > "$dir/output-metadata.json"; exit 0 ;;
      esac
    fi
    if [[ "$app" == ClockworkIsles && -n "${STAGE:-}" ]]; then
      case "$FAIL" in
        old) echo old > "$STAGE/StarDrift-v2.0.0-release.apk" ;;
        unsigned-extra) cp "$dir/$file" "$STAGE/app-release-unsigned.apk" ;;
        unsigned-replace) cp "$dir/$file" "$first" ;;
        extra) echo other > "$STAGE/.extra.APK" ;;
        stray) mkdir "$STAGE/empty" ;;
        missing) mv "$first" "$HOME/missing" ;;
        renamed) mv "$first" "$HOME/missing"; mv "$HOME/missing" "$STAGE/tidepong-v2.2.0-release.apk" ;;
        changed) echo changed >> "$first" ;;
        duplicate) cp "$first" "$STAGE/PulseFoundry-v2.2.0-release.apk" ;;
        link) mv "$HOME/link" "$first" ;;
        collision) echo existing > "$STAGE/ClockworkIsles-v2.2.0-release.apk" ;;
        manifest) echo existing > "$STAGE/SHA256SUMS.txt" ;;
        temporary) echo existing > "$STAGE/.SHA256SUMS.tmp" ;;
      esac
    fi
    if [[ "$app" == NeonHarbor && -n "${STAGE:-}" ]]; then
      case "$FAIL" in
        extra) cp "$dir/$file" "$STAGE/.old.APK" ;;
        stray) echo old > "$STAGE/.old.txt" ;;
        collision) echo existing > "$harbor" ;;
        manifest) echo existing > "$STAGE/SHA256SUMS.txt" ;;
      esac
    fi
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
    echo '{"outputFile": "app-release-unsigned.apk"}' > "$dir/output-metadata.json"
    if [[ "$FAIL" == metadata-link ]]; then
      mv "$dir/output-metadata.json" "$HOME/meta"
      ln -s "$HOME/meta" "$dir/output-metadata.json"
    fi ;;
  aapt)
    read -r app variant < "$3"
    if [[ "$2" == xmltree ]]; then
      if [[ "$FAIL" == receiver ]]; then echo 'android:name="com.riba2534.pulsefoundry.ReviewReceiver"'; fi
      if [[ "$FAIL" == testOnly ]]; then echo 'android:testOnly(0x01010272)=(type 0x12)0xffffffff'; fi
      if [[ "$FAIL" == replay ]]; then echo 'android:name="com.riba2534.neonharbor.Replay"'; fi
      if [[ "$FAIL" == replay-action ]]; then echo 'android:name="com.riba2534.neonharbor.DEBUG_REPLAY"'; fi
      if [[ "$FAIL" == source-swap && "$3" == *-unsigned.apk ]]; then echo changed >> "$3"; fi
      if [[ "$3" == "$harbor" ]]; then
        case "$FAIL" in
          swap) echo changed >> "$3" ;;
          link) mv "$HOME/link" "$3" ;;
          renamed) mv "$3" "$STAGE/other.apk" ;;
          missing) mv "$3" "$HOME/missing" ;;
        esac
      fi
      exit 0
    fi
    [[ "$2" == badging ]]
    major=2
    if [[ "$app" == HelloPico || "$app" == IPhoneDuo || "$FAIL" == legacy ]]; then major=1; fi
    code=${major}0000 version=$major.0.0
    case "$app" in
      TidePong|LanternLanes|PulseFoundry|ClockworkIsles) code=20200 version=2.2.0 ;;
    esac
    if [[ "$app" == NeonHarbor ]]; then code=20100 version=2.1.0; fi
    if [[ "$FAIL" == version ]]; then version=2.0.0; fi
    if [[ "$FAIL" == code ]]; then code=1; fi
    pkg=$(echo "$app" | tr '[:upper:]' '[:lower:]')
    if [[ "$FAIL" == package ]]; then pkg=stardrift; fi
    echo "package: name='com.riba2534.$pkg' versionCode='$code' versionName='$version' sdk"
    echo "native-code: 'arm64-v8a'"
    echo "launchable-activity: name='main'"
    if [[ "$variant" == debug || "$FAIL" == debug ]]; then echo application-debuggable; fi ;;
  apksigner)
    if [[ "$1" == sign ]]; then
      read -r probe
      [[ "$probe" == stdin_probe ]]
      while [[ "$1" != --out ]]; do shift; done
      cp "$3" "$2"
      if [[ "$2" == *-v2.2.0-release.apk && "$FAIL" != unsigned ]]; then
        echo "signed $PIN" >> "$2"
        if [[ "$FAIL" == signing-swap ]]; then echo changed >> "$3"; fi
        if [[ "$FAIL" == signedDebug ]]; then printf 'TidePong debug\nsigned %s\n' "$PIN" > "$2"; fi
      elif [[ "$FAIL" == signedDebug ]]; then
        echo 'StarDrift debug' > "$2"
      fi
    else
      if [[ "$4" == *-v2.2.0-release.apk ]]; then
        grep -Fxq "signed $PIN" "$4" || exit 94
        if [[ "$FAIL" == second && "$4" == */LanternLanes-* ]]; then echo "Number of signers: 2"; exit 0; fi
        if [[ "$FAIL" == wrong-last && "$4" == */ClockworkIsles-* ]]; then PIN=wrong; fi
      fi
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
        for name in "awk basename cat cmp cp cut dirname du env grep ln mkdir mv sed tr".split():
            (binary / name).symlink_to(shutil.which(name))
        checksum = shutil.which("shasum") or shutil.which("sha256sum")
        tools = [binary / name for name in ("gh", "git", "keytool", "java", Path(checksum).name)]
        tools += [sdk / name for name in ("apksigner", "zipalign", "aapt")]
        tools += [self.root / name / "gradlew" for name in (*GAMES, "IPhoneDuo", "HelloPico", "NeonHarbor", *DAILY_APPS)]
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

    def test_harbor_single_non_latest(self):
        calls = self.invoke(*HARBOR, "--dry-run", ok=True)
        self.assertNotIn("git", calls)
        self.assertEqual(calls.count("gradlew"), 1)
        local = self.root / "dist" / HARBOR_TAG
        out = self.cwd / "separate stage"
        self.invoke(*HARBOR, "--publish", "--out-dir", out, ok=True, uploads=1)
        expected = hashlib.sha256(b"NeonHarbor release\n").hexdigest() + "  " + HARBOR_APK + "\n"
        for folder in (local, out):
            self.assertEqual({p.name for p in folder.iterdir()}, {HARBOR_APK, "SHA256SUMS.txt"})
            self.assertEqual((folder / "SHA256SUMS.txt").read_text(), expected)
        self.assertEqual(self.args.read_text().splitlines(), [
            "release", "create", HARBOR_TAG, str(out / HARBOR_APK), str(out / "SHA256SUMS.txt"),
            "--title", "NeonHarbor v2.1.0", "--target", self.env["OID"], "--repo",
            "github.com/example/fixture", "--generate-notes", "--latest=false"])
        self.assertEqual(self.invoke(*HARBOR, "--publish", "--out-dir", out), [])

    def test_harbor_invalid_arguments_never_reach_tools(self):
        invalid = [HARBOR[:2], HARBOR[:-1], ("--ap", *HARBOR[1:]),
                   (*HARBOR[:-1], "--rel"), ("--app", "StarDrift", "v2.1.0-rc", "--release"),
                   ("--games", "v2.0.0-rc"), ("--all", "v1.0.0-rc"),
                   ("--games", "v2.1.0"), ("--all", "v2.1.0"), ("--games", "v1.0.0"),
                   ("--all", "v2.0.0"), (*HARBOR, *COLLECTION), (*COLLECTION, *HARBOR),
                   (*HARBOR, *SINGLE), (*HARBOR, "--all", "v1.0.0")]
        invalid += [("--app", name, "v2.1.0", "--release") for name in
                    ("", "Neon", "neonharbor", "Neonharbor", "NeonHarbor ", "neon-harbor",
                     "../NeonHarbor", *GAMES, "HelloPico", "IPhoneDuo")]
        invalid += [(*HARBOR[:2], version, "--release") for version in
                    ("", "v2.1", "2.1.0", "v2.01.0", "v2.1.00", "v2.1.0-rc", "v2.1.0+build",
                     "v1.0.0", "v2.0.0", "v2.1.1")]
        invalid += [(*HARBOR, flag) for flag in
                    ("--latest", "--prerelease", "--skip-build", "--skip-tests", "--dry-run",
                     "--out-dir", "--notes-file")]
        for args in invalid:
            with self.subTest(args=args):
                self.assertEqual(self.invoke(*args, "--publish"), [])
                if "--dry-run" not in args:
                    self.assertEqual(self.invoke(*args, "--dry-run"), [])
        self.assertFalse((self.root / "dist").exists())
        self.assertFalse(list(self.cwd.iterdir()))

    def test_harbor_gradle_overlap(self):
        project = self.root / "NeonHarbor"
        build = project / "app/build"
        alias = self.cwd / "alias"
        alias.symlink_to(project, target_is_directory=True)
        for path in (build, build / "outputs", build / "outputs/apk/release",
                     build / "outputs/apk/release/sub", alias / "app/build/out",
                     project / "../NeonHarbor/app/build/out"):
            with self.subTest(path=path):
                self.assertEqual(self.invoke(*HARBOR, "--publish", "--out-dir", path), [])
                self.assertFalse(build.exists())

    def test_harbor_bad_artifacts_never_upload(self):
        for failure in ("package", "version", "code", "debug", "testOnly", "replay", "replay-action",
                        "signedDebug", "alignment", "signer", "checksum", "source-swap", "swap", "link",
                        "extra", "stray", "missing", "renamed", "collision", "manifest", "changed-list",
                        "late-swap", "late-list", "late-extra", "late-link", "late-tag", "tag", "dirty", "stale"):
            with self.subTest(failure=failure):
                out = self.cwd / failure
                self.env["STAGE"] = str(out)
                if failure in ("link", "late-link"):
                    same = self.cwd / (failure + ".payload")
                    same.write_text("NeonHarbor release\n")
                    (self.cwd.parent / "link").symlink_to(same)
                self.invoke(*HARBOR, "--publish", "--out-dir", out, fail=failure)
                manifest = out / "SHA256SUMS.txt"
                if failure == "manifest":
                    self.assertEqual(manifest.read_text(), "existing\n")
                else:
                    self.assertFalse(manifest.exists())
                if failure == "collision":
                    self.assertEqual((out / HARBOR_APK).read_text(), "existing\n")

    def test_daily_exact_assets_and_target(self):
        (self.cwd / "notes file.md").touch()
        local = self.root / "dist/v2.2.0"
        out = self.cwd / "four games"
        calls = self.invoke(*DAILY, "--dry-run", ok=True)
        self.assertNotIn("git", calls)
        self.assertNotIn("gh", calls)
        calls = self.invoke(*DAILY, "--publish", "--out-dir", out.name,
                            "--notes-file", "notes file.md", ok=True, uploads=1)
        for tool, count in {"keytool": 1, "gradlew": 4, "apksigner": 8, "zipalign": 8, "aapt": 16}.items():
            self.assertEqual(calls.count(tool), count)
        files = (*DAILY_FILES, "SHA256SUMS.txt")
        expected = {n: f"{app} release\nsigned {self.env['PIN']}\n".encode()
                    for app, n in zip(DAILY_APPS, DAILY_FILES)}
        manifest = "".join(f"{hashlib.sha256(expected[n]).hexdigest()}  {n}\n" for n in sorted(expected))
        for folder in (local, out):
            self.assertEqual({p.name for p in folder.iterdir()}, set(files))
            for name, data in expected.items():
                self.assertEqual((folder / name).read_bytes(), data)
            self.assertEqual((folder / files[-1]).read_text(), manifest)
        self.assertEqual(self.args.read_text().splitlines(), [
            "release", "create", "v2.2.0", *(str(out / n) for n in files),
            "--title", "pico-apps v2.2.0", "--target", self.env["OID"], "--repo",
            "github.com/example/fixture", "--notes-file", "notes file.md", "--latest"])
        self.assertEqual(self.invoke(*DAILY, "--publish", "--out-dir", out), [])
        self.assertEqual(self.invoke(*DAILY), [])

    def test_daily_invalid_arguments_never_reach_tools(self):
        invalid = [("--daily",), DAILY[:-1], ("--Daily", *DAILY[1:]), ("--dail", *DAILY[1:]),
                   (*DAILY, "TidePong"), (*DAILY, "--release"), (*DAILY, "--prerelease"),
                   (*DAILY, "--skip-build"), (*DAILY, "--skip-tests"), (*DAILY, "--out-dir", ""),
                   (*DAILY, "--out-dir", "   "), (*DAILY, "--out-dir", "a", "--out-dir", "b"),
                   (*DAILY, "--dry-run", "--publish"), (*DAILY, "--publish", "--publish"),
                   ("--release", *DAILY), ("--games", "v2.2.0"), ("--all", "v2.2.0"),
                   ("--app", "StarDrift", "v2.2.0-rc", "--release")]
        for selector in (HARBOR, SINGLE, COLLECTION, ("--all", "v1.0.0"), DAILY):
            invalid.extend([(*DAILY, *selector), (*selector, *DAILY)])
        invalid += [("--daily", version, "--release") for version in
                    ("", "2.2.0", "v2.2", "v2.2.00", "v02.2.0", "v2.2.0-rc", "v2.2.0+test",
                     "v1.0.0", "v2.0.0", "v2.1.0", "v2.2.1", "v2.3.0")]
        invalid += [("--app", name, "v2.2.0", "--release") for name in
                    (*DAILY_APPS, *GAMES, "NeonHarbor", "HelloPico", "IPhoneDuo", "tidepong", "../TidePong")]
        invalid += [("--app", name, "v2.0.0", "--release") for name in DAILY_APPS]
        for args in dict.fromkeys(invalid):
            with self.subTest(args=args):
                self.assertEqual(self.invoke(*args), [])
        self.assertFalse((self.root / "dist").exists())
        self.assertFalse(list(self.cwd.iterdir()))

    def test_daily_paths_never_reach_tools(self):
        empty = self.cwd / "empty"
        empty.mkdir()
        (self.cwd / "alias").symlink_to(self.root, target_is_directory=True)
        (self.cwd / "broken").symlink_to(self.cwd / "missing")
        (self.cwd / "with#label").mkdir()
        (self.cwd / "mask").symlink_to(self.cwd / "with#label", target_is_directory=True)
        paths = [empty, "mask/out", "alias/TidePong/app/build/out", "broken", "broken/child", "new/../out",
                 "alias/LanternLanes/app/BUILD", self.root / "PulseFoundry/app/../app/build/out",
                 "label#alias", "game*", "game?", "game[123]", "row\nbreak"]
        for name in DAILY_APPS:
            build = self.root / name / "app/build"
            paths.extend([build, build / "outputs/apk/release", build / "outputs/apk/release/sub"])
        for out in paths:
            with self.subTest(out=out):
                self.assertEqual(self.invoke(*DAILY, "--publish", "--out-dir", out), [])
        self.assertFalse(list(empty.iterdir()))
        self.assertFalse(list(self.root.glob("*/app/build")))
        (self.root / "TidePong").rename(self.root / "other")
        (self.root / "TidePong").symlink_to(self.root / "other", target_is_directory=True)
        self.assertEqual(self.invoke(*DAILY, "--publish"), [])

    def test_daily_rejects_build_alias(self):
        (self.root / "LanternLanes/app").symlink_to(self.cwd, target_is_directory=True)
        self.assertEqual(self.invoke(*DAILY, "--publish"), [])
        self.assertFalse((self.root / "dist").exists())

    def test_daily_faults_never_upload(self):
        for failure in ("package", "code", "version", "debug", "testOnly", "receiver", "metadata",
                        "metadata-link", "source-link", "no-source", "source-swap", "signing-swap", "signedDebug",
                        "signer", "wrong-last", "second", "unsigned", "alignment", "checksum", "changed-list",
                        "old", "unsigned-extra", "unsigned-replace", "extra", "stray", "missing", "renamed",
                        "duplicate", "changed", "link", "collision", "manifest", "temporary", "late-link",
                        "late-swap", "late-list", "late-empty", "late-dir", "late-extra", "post-list", "late-tag",
                        "tag", "dirty", "stale"):
            with self.subTest(failure=failure):
                out = self.cwd / failure
                self.env["STAGE"] = str(out)
                if failure in ("link", "late-link"):
                    same = self.cwd / (failure + ".payload")
                    same.write_text(f"TidePong release\nsigned {self.env['PIN']}\n")
                    (self.cwd.parent / "link").symlink_to(same)
                # Isolate the mock Gradle outputs, including deliberately injected links.
                for name in DAILY_APPS:
                    build = self.root / name / "app/build"
                    if build.exists():
                        build.rename(build.with_name("prior-" + failure))
                calls = self.invoke(*DAILY, "--publish", "--out-dir", out, fail=failure)
                if failure in ("tag", "dirty", "stale"):
                    self.assertNotIn("gradlew", calls)
                elif failure in ("old", "unsigned-extra", "unsigned-replace", "extra", "stray",
                                 "missing", "renamed", "duplicate", "changed", "link", "checksum",
                                 "changed-list", "post-list", "wrong-last") or failure.startswith("late-"):
                    self.assertEqual(calls.count("apksigner"), 8)
                else:
                    self.assertIn("gradlew", calls)
                manifest = out / "SHA256SUMS.txt"
                if failure == "manifest":
                    self.assertEqual(manifest.read_text(), "existing\n")
                elif failure == "post-list":
                    self.assertTrue(manifest.read_text().endswith("changed\n"))
                else:
                    self.assertFalse(manifest.exists())
                if failure == "collision":
                    self.assertEqual((out / DAILY_FILES[-1]).read_text(), "existing\n")
                if failure == "temporary":
                    self.assertEqual((out / ".SHA256SUMS.tmp").read_text(), "existing\n")

    def test_daily_failure_and_fresh_retry(self):
        args = (*DAILY, "--publish", "--out-dir")
        self.invoke(*args, "partial", fail="PulseFoundry")
        self.assertFalse((self.cwd / "partial/SHA256SUMS.txt").exists())
        self.invoke(*args, "interrupted", fail="upload", uploads=1)
        for name in ("partial", "interrupted"):
            self.assertEqual(self.invoke(*args, name), [])
        self.invoke(*args, "retry", ok=True, uploads=1)
        self.assertEqual(self.args.read_text().splitlines()[3:8],
                         [str(self.cwd / "retry" / n) for n in (*DAILY_FILES, "SHA256SUMS.txt")])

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
