#!/usr/bin/env bash
set -euo pipefail

# Build locally by default. GitHub publication always requires --publish.
set +x
umask 077
shopt -u nocasematch
unset CDPATH

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
ALL_APPS=("AbyssalGarden" "CrimsonLoong" "OilPaint3D" "IPhoneDuo" "StarDrift" "HelloPico")
GAMES=("AbyssalGarden" "CrimsonLoong" "OilPaint3D" "StarDrift" "SkyCoaster")
DAILY=("TidePong" "LanternLanes" "PulseFoundry" "ClockworkIsles")
# Public signer fingerprint from the six v1.0.0 APKs (Android Debug, sideload only).
V1_SIGNER=783b25241454617eb356e3c61c753bb1b8f1d8426b8d8a1d3275298e89ec16c8

die() { echo "Error: $*" >&2; exit 1; }

require_absent() {
  [[ ! -e "$1" && ! -L "$1" ]] || die "Output already exists: $1"
}

require_value() {
  [[ "$2" != -* && "$2" == *[![:space:]]* ]] ||
    die "$1 needs a value, not an option. Prefix paths starting with '-' with ./"
}

app_slug() {
  case "$1" in
    AbyssalGarden) echo "abyssal-garden" ;;
    CrimsonLoong)  echo "crimson-loong" ;;
    OilPaint3D)    echo "oil-paint-3d" ;;
    IPhoneDuo)     echo "iphone-duo" ;;
    StarDrift)     echo "star-drift" ;;
    SkyCoaster)    echo "sky-coaster" ;;
    NeonHarbor)    echo "neon-harbor" ;;
    HelloPico)     echo "hello-pico" ;;
    *) echo "Unknown app: $1" >&2; return 1 ;;
  esac
}

usage() {
  cat <<'EOF'
Usage:
  scripts/release.sh --daily v2.2.0 --release [options]  (four signed Release APKs, stable)
  scripts/release.sh --games v2.0.0 [options]    (five signed Release APKs)
  scripts/release.sh --all v1.0.0 [options]      (legacy six Debug APKs, same version, local only)
  scripts/release.sh --app <AppName> <vX.Y.Z> [--release] [options]
  scripts/release.sh --app NeonHarbor v2.1.0 --release [options]  (stable, non-latest only)

Daily only:
  TidePong | LanternLanes | PulseFoundry | ClockworkIsles

Individual apps:
  AbyssalGarden | CrimsonLoong | OilPaint3D | StarDrift | SkyCoaster | IPhoneDuo | HelloPico | NeonHarbor

Release signing:
  Set PICO_KEYSTORE and PICO_KEY_ALIAS for the existing v1.0.0 sideload identity.
  Supply its password once on stdin. No keystore is generated or modified.

Options:
  --notes-file <path>   Markdown file for GitHub Release notes
  --out-dir <path>      New directory for packaged APKs (default: dist/<tag>)
  --release             Required for --daily and for --app --publish
  --skip-build          Reuse local app-debug.apk (local Debug only)
  --skip-tests          Skip unit tests (local Debug only)
  --latest              Mark release as Latest (default for collections)
  --prerelease          Mark release as Pre-release
  --dry-run             Stage locally without publishing (default)
  --publish             Publish signed Release APKs only, from the clean origin/main commit
  -h, --help            Show this help message
EOF
}

detect_jdk() {
  if [[ -z "${JAVA_HOME:-}" ]]; then
    local pico_jdk
    pico_jdk="$(find "$HOME/.pico/primer-cli/jdk" -maxdepth 3 -type d -path '*/jdk-21*/Contents/Home' 2>/dev/null | sort -r | head -n 1 || true)"
    if [[ -n "$pico_jdk" ]]; then
      export JAVA_HOME="$pico_jdk"
    elif [[ -x /usr/libexec/java_home ]]; then
      JAVA_HOME="$(/usr/libexec/java_home -v 21 2>/dev/null || true)"
      export JAVA_HOME
    fi
  fi

  if [[ -z "${JAVA_HOME:-}" || ! -x "$JAVA_HOME/bin/java" ]]; then
    die "JDK 21 not found. Set JAVA_HOME before running."
  fi
  export PATH="$JAVA_HOME/bin:$PATH"
}

detect_sdk() {
  if [[ -z "${ANDROID_HOME:-}" ]]; then
    if [[ -n "${ANDROID_SDK_ROOT:-}" ]]; then
      export ANDROID_HOME="$ANDROID_SDK_ROOT"
    elif [[ -d "$HOME/Library/Android/sdk" ]]; then
      export ANDROID_HOME="$HOME/Library/Android/sdk"
    elif [[ -d "$HOME/Android/Sdk" ]]; then
      export ANDROID_HOME="$HOME/Android/Sdk"
    fi
  fi

  if [[ -z "${ANDROID_HOME:-}" || ! -d "$ANDROID_HOME" ]]; then
    die "Android SDK not found. Set ANDROID_HOME before running."
  fi
  TOOLS="$ANDROID_HOME/build-tools/35.0.0"
  [[ -x "$TOOLS/aapt" ]] || die "Install Android SDK Build Tools 35.0.0 to verify APK metadata"
}

sha256_file() {
  if command -v shasum >/dev/null 2>&1; then
    shasum -a 256 "$@"
  else
    sha256sum "$@"
  fi
}

# Check the compiled manifest itself. The file name and Gradle DSL are insufficient.
check_apk() {
  local apk="$1" app="$2" package badging manifest
  package="com.riba2534.$(echo "$app" | LC_ALL=C tr '[:upper:]' '[:lower:]')"
  badging="$("$TOOLS/aapt" dump badging "$apk")"
  [[ "$badging" == "package: name='$package' versionCode='$VERSION_CODE' versionName='${VERSION#v}' "* ]] ||
    die "$app: package or version mismatch (expected $package $VERSION/$VERSION_CODE)"
  [[ "$badging" == *"native-code: 'arm64-v8a'"* && "$badging" == *"launchable-activity: name="* ]] ||
    die "$app: missing arm64-v8a or launch activity"
  if [[ "$VARIANT" == release ]]; then
    manifest="$("$TOOLS/aapt" dump xmltree "$apk" AndroidManifest.xml)"
    if [[ "$badging" == *application-debuggable* ]] ||
       grep -E 'android:(debuggable|testOnly)\(' <<<"$manifest" | grep -Evq '=\(type 0x12\)0x0$'; then
      die "$app: debuggable or test-only APK"
    fi
    if [[ "$MODE" == daily && "$manifest" =~ (LanternCheckReceiver|ReviewReceiver|PreviewReceiver) ]]; then
      die "$app: debug receiver in Release"
    fi
    if [[ "$app" == NeonHarbor && ( "$manifest" == *"$package.Replay"* || "$manifest" == *"$package.DEBUG_REPLAY"* ) ]]; then
      die "$app: debug replay in Release"
    fi
    "$TOOLS/zipalign" -c -P 16 4 "$apk"
  elif [[ "$badging" != *application-debuggable* ]]; then
    die "$app: expected a Debug APK"
  fi
}

sign_apk() {
  local src="$1" dst="$2"
  printf '%s\n' "$signing_password" | "$TOOLS/apksigner" sign \
    --ks "$PICO_KEYSTORE" --ks-key-alias "$PICO_KEY_ALIAS" --ks-pass stdin \
    --v4-signing-enabled false --out "$dst" "$src"
}

check_signer() {
  local dst="$1" signature
  signature="$("$TOOLS/apksigner" verify --verbose --print-certs "$dst")"
  if ! grep -Fxq 'Number of signers: 1' <<<"$signature" ||
     ! grep -Fxq "Signer #1 certificate SHA-256 digest: $V1_SIGNER" <<<"$signature"; then
    die "Unexpected signer for $dst"
  fi
  echo "    Verified v1.0.0 sideload signer (Android Debug): $V1_SIGNER"
}

# Resolve the existing parent, including symlinks, without creating the requested directory.
physical_path() (
  local path="${1%/}" tail="" part
  while [[ ! -d "$path" ]]; do
    part="${path##*/}"
    [[ "$part" != .. && ! -L "$path" ]] || die "Unresolved output path: $1"
    [[ -z "$part" || "$part" == . ]] || tail="/$part$tail"
    path="${path%/*}"
    path="${path:-/}"
  done
  cd -P -- "$path"
  printf '%s\n' "${PWD%/}$tail"
)

check_output() (
  local out build app
  out="$(physical_path "$OUT_DIR")"
  shopt -s nocasematch
  for app in "${APPS[@]}"; do
    build="$(physical_path "$ROOT_DIR/$app/app/build")"
    [[ "$out/" != "$build/"* && "$build/" != "$out/"* ]] ||
      die "$app output overlaps the Gradle build"
  done
)

# Match exact names (including case), the manifest in filename order and every pinned APK.
check_staging() (
  local name i
  [[ ! -L "$OUT_DIR" ]] || die "Unexpected staging symlink"
  cd "$OUT_DIR"
  unset GLOBIGNORE
  shopt -s dotglob nullglob
  local files=(*) expected=()
  [[ ${#files[@]} -eq $((${#APPS[@]} + 1)) && -f "$1" && ! -L "$1" ]] ||
    die "Unexpected $STRICT_STAGE staging contents"
  for name in "${files[@]}"; do
    [[ -f "$name" && ! -L "$name" ]] || die "Unexpected $STRICT_STAGE staging contents"
    [[ "$name" != "$1" ]] || continue
    for i in "${!CHECKSUMS[@]}"; do
      if [[ "$name" == "${ASSETS[i]##*/}" ]]; then
        expected+=("${CHECKSUMS[i]}")
        continue 2
      fi
    done
    die "Unexpected filename: $name"
  done
  [[ ${#expected[@]} -eq ${#APPS[@]} ]] || die "Unexpected manifest name"
  printf '%s\n' "${expected[@]}" | cmp -s - "$1" || die "$STRICT_STAGE checksum list changed"
  for i in "${!CHECKSUMS[@]}"; do
    [[ "$(sha256_file "${ASSETS[i]##*/}")" == "${CHECKSUMS[i]}" ]] || die "$STRICT_STAGE APK changed"
  done
)

check_publish_target() {
  local changes refs
  changes="$(git -C "$ROOT_DIR" status --porcelain)"
  [[ -z "$changes" && "$(git -C "$ROOT_DIR" rev-parse HEAD)" == "$COMMIT_SHA" ]] ||
    die "Publishing requires an unchanged, clean checkout"
  refs="$(git -C "$ROOT_DIR" ls-remote origin refs/heads/main "refs/tags/$TAG")"
  [[ "$refs" == "$COMMIT_SHA"$'\t'refs/heads/main ]] ||
    die "HEAD must match origin/main and remote tag $TAG must not exist"
}

MODE=""
TARGET_APP=""
VERSION=""
NOTES_FILE=""
OUT_DIR=""
SKIP_BUILD=0
SKIP_TESTS=0
DRY_RUN=0
PUBLISH=0
VARIANT=debug
MARK_LATEST=""
PRERELEASE=0
STRICT_STAGE=""
seen=" "
repeated=""

while [[ $# -gt 0 ]]; do
  if [[ "$seen" == *" $1 "* ]]; then repeated="$1"; fi
  seen+="$1 "
  case "$1" in
    --all|--games|--daily)
      [[ -z "$MODE" ]] || die "Select one mode"
      require_value "$1" "${2-}"
      MODE="${1#--}"
      VERSION="$2"
      shift 2
      ;;
    --app)
      [[ -z "$MODE" ]] || die "Select one mode"
      require_value "--app name" "${2-}"
      require_value "--app version" "${3-}"
      MODE="app"
      TARGET_APP="$2"
      VERSION="$3"
      shift 3
      ;;
    --notes-file)
      require_value "$1" "${2-}"
      [[ -f "$2" ]] || die "Missing notes file"
      NOTES_FILE="$2"
      shift 2
      ;;
    --out-dir)
      require_value "$1" "${2-}"
      OUT_DIR="$2"
      shift 2
      ;;
    --release)
      VARIANT=release
      shift
      ;;
    --publish)
      PUBLISH=1
      shift
      ;;
    --skip-build)
      SKIP_BUILD=1
      shift
      ;;
    --skip-tests)
      SKIP_TESTS=1
      shift
      ;;
    --latest)
      MARK_LATEST="true"
      shift
      ;;
    --prerelease)
      PRERELEASE=1
      shift
      ;;
    --dry-run)
      DRY_RUN=1
      shift
      ;;
    -h|--help)
      usage
      exit 0
      ;;
    *)
      echo "Unknown argument: $1" >&2
      usage
      exit 1
      ;;
  esac
done

if [[ -z "$MODE" || -z "$VERSION" ]]; then
  usage
  exit 1
fi

[[ "$VERSION" =~ ^v([1-9][0-9]{0,4}|0)\.([1-9][0-9]?|0)\.([1-9][0-9]?|0)(-[0-9A-Za-z.]+)?$ ]] ||
  die "Expected vX.Y.Z with minor and patch in 0..99"
VERSION_CODE=$(( BASH_REMATCH[1] * 10000 + BASH_REMATCH[2] * 100 + BASH_REMATCH[3] ))
(( VERSION_CODE >= 10000 )) || die "Version predates the v1.0.0 baseline"

APPS=()
if [[ "$MODE" != "app" ]]; then
  if [[ "$MODE" == daily ]]; then
    [[ "$VERSION" == v2.2.0 && "$VARIANT" == release ]] || die "Use --daily v2.2.0 --release"
    [[ -z "$repeated" ]] || die "Repeated option: $repeated"
    (( !PRERELEASE )) || die "Daily is a stable release"
    APPS=("${DAILY[@]}")
    STRICT_STAGE=daily
  elif [[ "$MODE" == games ]]; then
    [[ "$VERSION" == v2.0.0 ]] || die "Use --games v2.0.0"
    APPS=("${GAMES[@]}")
    VARIANT=release
  else
    [[ "$VERSION" == v1.0.0 ]] || die "Use --all v1.0.0"
    [[ "$VARIANT" == debug ]] || die "Use --games or --app for Release builds"
    APPS=("${ALL_APPS[@]}")
  fi
  TAG="$VERSION"
  TITLE="pico-apps $VERSION"
  [[ -z "$MARK_LATEST" ]] && MARK_LATEST="true"
else
  (( VERSION_CODE != 20200 )) || die "Use --daily v2.2.0 --release"
  SLUG="$(app_slug "$TARGET_APP")"
  if [[ "$TARGET_APP" == NeonHarbor || "$VERSION_CODE" == 20100 ]]; then
    [[ "$TARGET_APP" == NeonHarbor && "$VERSION" == v2.1.0 && "$VARIANT" == release ]] ||
      die "Use --app NeonHarbor v2.1.0 --release"
    [[ -z "$MARK_LATEST" && "$PRERELEASE" == 0 ]] || die "NeonHarbor is stable and non-latest"
    APPS=(NeonHarbor)
    STRICT_STAGE=NeonHarbor
  else
    APPS=("$TARGET_APP")
  fi
  TAG="${SLUG}-${VERSION}"
  TITLE="${TARGET_APP} ${VERSION}"
  [[ -z "$MARK_LATEST" ]] && MARK_LATEST="false"
fi

if (( PUBLISH && DRY_RUN )); then
  die "--publish conflicts with --dry-run"
fi
if (( PUBLISH )) && [[ "$VARIANT" != release ]]; then
  die "Debug is local only. Publish with --games or --app ... --release"
fi
if [[ "$VARIANT" == release ]]; then
  (( !SKIP_BUILD && !SKIP_TESTS )) || die "Cannot skip builds or tests for Release"
fi

if [[ -z "$OUT_DIR" ]]; then
  OUT_DIR="$ROOT_DIR/dist/$TAG"
fi
[[ "$OUT_DIR" == /* ]] || OUT_DIR="$PWD/$OUT_DIR"
require_absent "$OUT_DIR"
if [[ "$MODE" == daily ]]; then
  [[ "$OUT_DIR" != *$'\n'* ]] || die "Use a single-line output path"
  OUT_DIR="$(physical_path "$OUT_DIR")"
  # gh interprets '#' as an asset label and expands glob metacharacters.
  [[ "$OUT_DIR" != *['#*?[]']* && "$OUT_DIR" != *$'\n'* && "$OUT_DIR" != *$'\r'* ]] ||
    die "Use a literal output path"
  require_absent "$OUT_DIR"
fi
if [[ -n "$STRICT_STAGE" ]]; then check_output; fi
for app in "${APPS[@]}"; do
  if [[ "$MODE" == daily ]]; then
    [[ ! -L "$ROOT_DIR/$app" && ! -L "$ROOT_DIR/$app/gradlew" ]] || die "Unexpected project alias: $app"
    output="$ROOT_DIR/$app/app/build/outputs/apk/release"
    [[ "$(physical_path "$output")" == "$(cd -P "$ROOT_DIR" && pwd)/$app/app/build/outputs/apk/release" ]] ||
      die "Unexpected Gradle output alias: $app"
  fi
  [[ -x "$ROOT_DIR/$app/gradlew" ]] || die "Missing Gradle project: $app"
done

if (( PUBLISH )); then
  command -v gh >/dev/null || die "gh CLI is required to publish"
  origin="$(git -C "$ROOT_DIR" remote get-url origin)"
  [[ "${origin%.git}" =~ ^(https://github\.com/|git@github\.com:)([a-zA-Z0-9_.-]+/[a-zA-Z0-9_.-]+)$ ]] ||
    die "Expected a GitHub origin"
  REPO="${BASH_REMATCH[2]}"
  [[ "${GH_REPO:-$REPO}" == "$REPO" ]] || die "GH_REPO must match origin"
  COMMIT_SHA="$(git -C "$ROOT_DIR" rev-parse HEAD)"
  check_publish_target
fi

if (( !SKIP_BUILD )); then detect_jdk; fi
detect_sdk
if [[ "$VARIANT" == release ]]; then
  for tool in apksigner zipalign; do
    [[ -x "$TOOLS/$tool" ]] || die "Install Android SDK Build Tools 35.0.0"
  done
fi

tasks=(":app:assembleDebug")
apk_name="app-debug.apk"
if [[ "$VARIANT" == release ]]; then
  tasks=(":app:testReleaseUnitTest" ":app:lintRelease" ":app:assembleRelease")
  apk_name="app-release-unsigned.apk"
  [[ -f "${PICO_KEYSTORE:-}" && -n "${PICO_KEY_ALIAS:-}" ]] ||
    die "Set PICO_KEYSTORE and PICO_KEY_ALIAS to the existing v1.0.0 keystore and alias"
  # Read once, never pass a password in argv, Gradle properties or the environment.
  unset signing_password
  IFS= read -rs -p 'Sideload keystore password: ' signing_password || die "Missing password on stdin"
  echo >&2
  fingerprint="$(printf '%s\n' "$signing_password" |
    keytool -exportcert -keystore "$PICO_KEYSTORE" -alias "$PICO_KEY_ALIAS" 2>/dev/null |
    sha256_file | awk '{print $1}')" || die "Cannot read signing certificate"
  [[ "$fingerprint" == "$V1_SIGNER" ]] || die "Signer does not match v1.0.0"
elif (( !SKIP_TESTS )); then
  tasks=(":app:testDebugUnitTest" ":app:assembleDebug")
fi

mkdir -p "$(dirname "$OUT_DIR")"
mkdir "$OUT_DIR"

ASSETS=()
CHECKSUMS=()
for app in "${APPS[@]}"; do
  app_dir="$ROOT_DIR/$app"
  apk_dir="$app_dir/app/build/outputs/apk/$VARIANT"
  apk_src="$apk_dir/$apk_name"
  apk_dst="$OUT_DIR/${app}-${VERSION}-$VARIANT.apk"

  if [[ "$SKIP_BUILD" -eq 0 ]]; then
    echo "==> Building $app ($VARIANT) ..."
    (cd "$app_dir" && ./gradlew "${tasks[@]}" --no-daemon --max-workers=1 </dev/null)
  fi

  if [[ "$MODE" == daily && -L "$apk_dir/output-metadata.json" ]]; then
    die "Unexpected Gradle metadata alias: $app"
  fi
  if [[ ! -f "$apk_src" ]]; then
    echo "Error: built APK not found: $apk_src" >&2
    exit 1
  fi

  if [[ -n "$STRICT_STAGE" ]]; then
    [[ ! -L "$apk_src" ]] || die "Unexpected APK symlink"
    source_digest="$(sha256_file < "$apk_src")"
  fi
  check_apk "$apk_src" "$app"
  require_absent "$apk_dst"
  if [[ "$VARIANT" == release ]]; then
    grep -Fq '"outputFile": "app-release-unsigned.apk"' "$apk_dir/output-metadata.json" ||
      die "$app: unexpected Gradle release output"
    if [[ -n "$STRICT_STAGE" ]]; then
      [[ ! -L "$apk_src" && "$(sha256_file < "$apk_src")" == "$source_digest" ]] ||
        die "$app build changed during verification"
    fi
    sign_apk "$apk_src" "$apk_dst"
    if [[ "$MODE" == daily ]]; then
      [[ ! -L "$apk_src" && "$(sha256_file < "$apk_src")" == "$source_digest" ]] ||
        die "$app build changed during signing"
    fi
  else
    cp "$apk_src" "$apk_dst"
  fi
  # Pin the bytes before the verifiers open the signed APK.
  [[ -f "$apk_dst" && ! -L "$apk_dst" ]] || die "Expected a regular APK"
  checksum="$(cd "$OUT_DIR" && sha256_file "${apk_dst##*/}")"
  if [[ "$VARIANT" == release ]]; then
    check_signer "$apk_dst"
    check_apk "$apk_dst" "$app"
  fi
  CHECKSUMS+=("$checksum")
  ASSETS+=("$apk_dst")
  echo "    Staged: $(basename "$apk_dst") ($(du -h "$apk_dst" | awk '{print $1}'))"
done
unset signing_password

echo "==> Generating SHA256SUMS.txt ..."
(
  cd "$OUT_DIR"
  # Use the directory only to check membership and retain the old filename order.
  unset GLOBIGNORE
  shopt -s dotglob nullglob nocaseglob
  apks=(*.apk)
  [[ ${#apks[@]} -eq ${#ASSETS[@]} ]] || die "Unexpected APK count in output directory"
  ordered=()
  for name in "${apks[@]}"; do
    [[ -f "$name" && ! -L "$name" ]] || die "Expected a regular APK: $name"
    for i in "${!ASSETS[@]}"; do
      if [[ "$name" == "${ASSETS[i]##*/}" ]]; then
        ordered+=("${CHECKSUMS[i]}")
        continue 2
      fi
    done
    die "Unexpected APK in output directory: $name"
  done
  require_absent .SHA256SUMS.tmp
  require_absent SHA256SUMS.txt
  set -C
  printf '%s\n' "${ordered[@]}" > .SHA256SUMS.tmp
  sha256_file -c .SHA256SUMS.tmp
  if [[ -n "$STRICT_STAGE" ]]; then
    # Leave the manifest temporary until both the target and staged files are reconfirmed.
    if (( PUBLISH )); then check_publish_target; fi
    check_staging .SHA256SUMS.tmp
  fi
  mv .SHA256SUMS.tmp SHA256SUMS.txt
)
ASSETS+=("$OUT_DIR/SHA256SUMS.txt")
if [[ -n "$STRICT_STAGE" ]]; then
  check_staging SHA256SUMS.txt
fi
cat "$OUT_DIR/SHA256SUMS.txt"

if [[ "$PUBLISH" -eq 0 ]]; then
  echo "==> Dry run complete. Artifacts staged in: $OUT_DIR"
  exit 0
fi

if [[ -z "$STRICT_STAGE" ]]; then check_publish_target; fi
echo "==> Publishing GitHub Release $TAG (commit ${COMMIT_SHA:0:7}) ..."

GH_ARGS=(release create "$TAG" "${ASSETS[@]}" --title "$TITLE" --target "$COMMIT_SHA" --repo "github.com/$REPO")
if [[ -n "$NOTES_FILE" ]]; then
  GH_ARGS+=(--notes-file "$NOTES_FILE")
else
  GH_ARGS+=(--generate-notes)
fi
if [[ "$PRERELEASE" -eq 1 ]]; then
  GH_ARGS+=(--prerelease)
elif [[ "$MARK_LATEST" == "true" ]]; then
  GH_ARGS+=(--latest)
else
  GH_ARGS+=(--latest=false)
fi

if [[ -n "$STRICT_STAGE" ]]; then check_staging SHA256SUMS.txt; fi
gh "${GH_ARGS[@]}"
echo "==> Release $TAG published successfully."
