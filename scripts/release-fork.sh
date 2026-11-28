#!/bin/sh
# Builds the family build of the on-TV app, signs it with the family release key, and publishes it as a
# GitHub release on KasperHonore/couch-tv, where the TV's Update looks (UpdateRules.REPO).
#
#   sh scripts/release-fork.sh            build, check, and publish v<versionName>
#   DRY_RUN=1 sh scripts/release-fork.sh  build and check only; prints what it would publish
#
# Before a release: raise versionCode and versionName in on-tv/android/app/build.gradle.kts (the fourth
# number of versionName, and versionCode = 100 x upstream's code + that number), commit, and push the
# branch to the fork. The TV only takes a release with a higher versionCode, signed with the same key.
#
# The key lives outside the repo: $COUCHTV_KEY_DIR (default ~/.couchtv) holds release.keystore and
# release-keystore-password.txt. Back both up: without them no update can reach the TV again, short of
# uninstalling Couch TV there (which loses its settings).
set -e
ROOT=$(cd "$(dirname "$0")/.." && pwd)
REPO=KasperHonore/couch-tv
KEY_DIR=${COUCHTV_KEY_DIR:-$HOME/.couchtv}
[ -n "${USERPROFILE:-}" ] && [ ! -d "$KEY_DIR" ] && KEY_DIR="$USERPROFILE/.couchtv"
KEY="$KEY_DIR/release.keystore"
[ -f "$KEY" ] || { echo "No release key at $KEY"; exit 1; }
[ -f "$KEY_DIR/release-keystore-password.txt" ] || { echo "No password file next to $KEY"; exit 1; }

export JAVA_HOME=${JAVA_HOME:-$(ls -d "$ROOT"/build/jdk/jdk-21* 2>/dev/null | head -1)}
export ANDROID_HOME=${ANDROID_HOME:-$ROOT/build/android-sdk}
[ -d "$JAVA_HOME" ] || { echo "Set JAVA_HOME to a JDK 21"; exit 1; }
[ -d "$ANDROID_HOME/platforms/android-34" ] || { echo "Set ANDROID_HOME to an Android SDK with platform 34"; exit 1; }

GRADLE="$ROOT/on-tv/android/app/build.gradle.kts"
VERSION=$(sed -n 's/^ *versionName = "\([0-9.]*\)".*/\1/p' "$GRADLE" | head -1)
CODE=$(sed -n 's/^ *versionCode = \([0-9]*\).*/\1/p' "$GRADLE" | head -1)
TAG="v$VERSION"
echo "Family build $VERSION (versionCode $CODE), release $TAG on $REPO"

cd "$ROOT"
if [ -z "${DRY_RUN:-}" ]; then
  [ -z "$(git status --porcelain --untracked-files=no)" ] || { echo "Commit your changes first (the release points at a commit)."; exit 1; }
  HEAD=$(git rev-parse HEAD)
  git fetch -q fork 2>/dev/null || true
  git branch -r --contains "$HEAD" | grep -q "fork/" || { echo "Push this commit to the fork first: git push fork $(git rev-parse --abbrev-ref HEAD)"; exit 1; }
  if gh release view "$TAG" -R "$REPO" > /dev/null 2>&1; then echo "$TAG is already released: raise the version first."; exit 1; fi
fi

echo "Checking nothing private is in the repo"
PATH="$ROOT/build/gitleaks:$PATH" sh scripts/privacy-scan.sh --no-history   # upstream history is already public; this checks what we add

if [ ! -f remote/dist/index.html ]; then (cd remote && npm ci --no-audit --no-fund --loglevel=error && npm run build --silent); fi

echo "Building and signing"
COUCHTV_RELEASE_KEYSTORE="$KEY" COUCHTV_RELEASE_PASSWORD=$(cat "$KEY_DIR/release-keystore-password.txt") \
  sh tv-home/android/gradlew -p on-tv/android --no-daemon -q clean assembleGithubRelease assembleGithubWatch
OUT="$ROOT/dist/fork-$VERSION"
mkdir -p "$OUT"
cp on-tv/android/app/build/outputs/apk/github/release/app-github-release.apk "$OUT/couch-tv-ontv.apk"
cp on-tv/android/app/build/outputs/apk/github/watch/app-github-watch.apk "$OUT/couch-tv-ontv-watch.apk"

# The APKs must carry the family key, never the debug key (the TV would refuse every later update).
APKSIGNER=$(ls "$ANDROID_HOME"/build-tools/*/lib/apksigner.jar | tail -1)
WANT=$("$JAVA_HOME/bin/keytool" -list -keystore "$KEY" -storepass "$(cat "$KEY_DIR/release-keystore-password.txt")" -alias couchtv \
  | sed -n 's/.*SHA-256): //p' | tr -d ':' | tr 'A-F' 'a-f')
for f in "$OUT"/*.apk; do
  GOT=$("$JAVA_HOME/bin/java" -jar "$APKSIGNER" verify --print-certs "$f" | sed -n 's/.*certificate SHA-256 digest: //p' | head -1)
  [ "$GOT" = "$WANT" ] || { echo "$f is not signed with the family key ($GOT)"; exit 1; }
done
echo "Signed with the family key: $WANT"
ls -la "$OUT"

if [ -n "${DRY_RUN:-}" ]; then echo "DRY_RUN: not publishing $TAG"; exit 0; fi
gh release create "$TAG" -R "$REPO" --target "$HEAD" --title "Couch TV family build $VERSION" \
  --notes "Family build of couch-tv $VERSION with Immich backgrounds. Install couch-tv-ontv-watch.apk (the TV's Update does this by itself)." \
  "$OUT/couch-tv-ontv.apk" "$OUT/couch-tv-ontv-watch.apk"
echo "Published: https://github.com/$REPO/releases/tag/$TAG"
