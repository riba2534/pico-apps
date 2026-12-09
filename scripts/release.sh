#!/usr/bin/env bash
set -euo pipefail

# Build, verify, package and publish PICO Space Pro app APKs to GitHub Releases.
#
# Usage:
#   ./scripts/release.sh --all v1.0.0 [--notes-file path/to/notes.md] [--dry-run] [--skip-tests]
#   ./scripts/release.sh --app AbyssalGarden v1.1.0 [--notes-file path/to/notes.md] [--latest] [--dry-run]
#
# Environment variables (optional, auto-detected if unset):
#   JAVA_HOME     Path to JDK 21 (auto-detects portable JDK installed by pico-cli)
#   ANDROID_HOME  Path to Android SDK (defaults to ~/Library/Android/sdk or ~/Android/Sdk)
#   GH_REPO       GitHub repo slug (defaults to current git origin)

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
ALL_APPS=("AbyssalGarden" "CrimsonLoong" "OilPaint3D" "IPhoneDuo" "StarDrift" "HelloPico")

app_slug() {
  case "$1" in
    AbyssalGarden) echo "abyssal-garden" ;;
    CrimsonLoong)  echo "crimson-loong" ;;
    OilPaint3D)    echo "oil-paint-3d" ;;
    IPhoneDuo)     echo "iphone-duo" ;;
    StarDrift)     echo "star-drift" ;;
    HelloPico)     echo "hello-pico" ;;
    *) echo "Unknown app: $1" >&2; return 1 ;;
  esac
}

usage() {
  cat <<'EOF'
Usage:
  scripts/release.sh --all <vX.Y.Z> [options]
  scripts/release.sh --app <AppName> <vX.Y.Z> [options]

Apps:
  AbyssalGarden | CrimsonLoong | OilPaint3D | IPhoneDuo | StarDrift | HelloPico

Options:
  --notes-file <path>   Markdown file for GitHub Release notes
  --out-dir <path>      Staging directory for packaged APKs (default: dist/<tag>)
  --skip-build          Reuse existing app/build/outputs/apk/debug/app-debug.apk
  --skip-tests          Skip :app:testDebugUnitTest during build
  --latest              Mark release as Latest (default for --all, opt-in for --app)
  --prerelease          Mark release as Pre-release
  --dry-run             Build, verify and stage artifacts locally without publishing to GitHub
  -h, --help            Show this help message
EOF
}

detect_env() {
  if [[ -z "${JAVA_HOME:-}" ]]; then
    local pico_jdk
    pico_jdk="$(find "$HOME/.pico/primer-cli/jdk" -maxdepth 3 -type d -name "Home" 2>/dev/null | sort -r | head -n 1 || true)"
    if [[ -n "$pico_jdk" ]]; then
      export JAVA_HOME="$pico_jdk"
    elif [[ -x /usr/libexec/java_home ]]; then
      export JAVA_HOME="$(/usr/libexec/java_home -v 21 2>/dev/null || true)"
    fi
  fi

  if [[ -z "${ANDROID_HOME:-}" ]]; then
    if [[ -n "${ANDROID_SDK_ROOT:-}" ]]; then
      export ANDROID_HOME="$ANDROID_SDK_ROOT"
    elif [[ -d "$HOME/Library/Android/sdk" ]]; then
      export ANDROID_HOME="$HOME/Library/Android/sdk"
    elif [[ -d "$HOME/Android/Sdk" ]]; then
      export ANDROID_HOME="$HOME/Android/Sdk"
    fi
  fi

  if [[ -z "${JAVA_HOME:-}" || ! -x "$JAVA_HOME/bin/java" ]]; then
    echo "Error: JDK 21 not found. Set JAVA_HOME before running." >&2
    exit 1
  fi
  if [[ -z "${ANDROID_HOME:-}" || ! -d "$ANDROID_HOME" ]]; then
    echo "Error: Android SDK not found. Set ANDROID_HOME before running." >&2
    exit 1
  fi
}

sha256_file() {
  if command -v shasum >/dev/null 2>&1; then
    shasum -a 256 "$@"
  else
    sha256sum "$@"
  fi
}

MODE=""
TARGET_APP=""
VERSION=""
NOTES_FILE=""
OUT_DIR=""
SKIP_BUILD=0
SKIP_TESTS=0
DRY_RUN=0
MARK_LATEST=""
PRERELEASE=0

while [[ $# -gt 0 ]]; do
  case "$1" in
    --all)
      MODE="all"
      VERSION="${2:-}"
      shift 2
      ;;
    --app)
      MODE="app"
      TARGET_APP="${2:-}"
      VERSION="${3:-}"
      shift 3
      ;;
    --notes-file)
      NOTES_FILE="${2:-}"
      shift 2
      ;;
    --out-dir)
      OUT_DIR="${2:-}"
      shift 2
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

if [[ ! "$VERSION" =~ ^v[0-9]+\.[0-9]+\.[0-9]+([-.][0-9A-Za-z.]+)?$ ]]; then
  echo "Error: version must follow semver starting with 'v' (e.g. v1.0.0), got: $VERSION" >&2
  exit 1
fi

APPS=()
if [[ "$MODE" == "all" ]]; then
  APPS=("${ALL_APPS[@]}")
  TAG="$VERSION"
  TITLE="pico-apps $VERSION"
  [[ -z "$MARK_LATEST" ]] && MARK_LATEST="true"
else
  SLUG="$(app_slug "$TARGET_APP")"
  APPS=("$TARGET_APP")
  TAG="${SLUG}-${VERSION}"
  TITLE="${TARGET_APP} ${VERSION}"
  [[ -z "$MARK_LATEST" ]] && MARK_LATEST="false"
fi

if [[ -z "$OUT_DIR" ]]; then
  OUT_DIR="$ROOT_DIR/dist/$TAG"
fi

if [[ "$SKIP_BUILD" -eq 0 ]]; then
  detect_env
  echo "==> JAVA_HOME=$JAVA_HOME"
  echo "==> ANDROID_HOME=$ANDROID_HOME"
fi

rm -rf "$OUT_DIR"
mkdir -p "$OUT_DIR"

ASSETS=()
for app in "${APPS[@]}"; do
  app_dir="$ROOT_DIR/$app"
  if [[ ! -d "$app_dir" ]]; then
    echo "Error: app directory not found: $app_dir" >&2
    exit 1
  fi

  if [[ "$SKIP_BUILD" -eq 0 ]]; then
    echo "==> Building $app ..."
    tasks=(":app:assembleDebug")
    if [[ "$SKIP_TESTS" -eq 0 ]]; then
      tasks=(":app:testDebugUnitTest" ":app:assembleDebug")
    fi
    (cd "$app_dir" && ./gradlew "${tasks[@]}" --no-daemon)
  fi

  apk_src="$app_dir/app/build/outputs/apk/debug/app-debug.apk"
  if [[ ! -f "$apk_src" ]]; then
    echo "Error: built APK not found: $apk_src" >&2
    exit 1
  fi

  apk_dst="$OUT_DIR/${app}-${VERSION}-debug.apk"
  cp "$apk_src" "$apk_dst"
  ASSETS+=("$apk_dst")
  echo "    Staged: $(basename "$apk_dst") ($(du -h "$apk_dst" | awk '{print $1}'))"
done

echo "==> Generating SHA256SUMS.txt ..."
(cd "$OUT_DIR" && sha256_file ./*.apk | sed 's| \./| |' > SHA256SUMS.txt)
ASSETS+=("$OUT_DIR/SHA256SUMS.txt")
cat "$OUT_DIR/SHA256SUMS.txt"

if [[ "$DRY_RUN" -eq 1 ]]; then
  echo "==> Dry run complete. Artifacts staged in: $OUT_DIR"
  exit 0
fi

if ! command -v gh >/dev/null 2>&1; then
  echo "Error: gh CLI is required to publish GitHub Releases." >&2
  exit 1
fi

COMMIT_SHA="$(git -C "$ROOT_DIR" rev-parse HEAD)"
echo "==> Publishing GitHub Release $TAG (commit ${COMMIT_SHA:0:7}) ..."

GH_ARGS=(release create "$TAG" "${ASSETS[@]}" --title "$TITLE" --target "$COMMIT_SHA")
if [[ -n "${GH_REPO:-}" ]]; then
  GH_ARGS+=(--repo "$GH_REPO")
fi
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

gh "${GH_ARGS[@]}"
echo "==> Release $TAG published successfully."
