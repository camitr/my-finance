#!/usr/bin/env bash
# Gives the changes listed under "Unreleased" in CHANGELOG.md a version number.
#   scripts/release.sh patch|minor|major
# Tests the app, builds the signed APK into releases/, then commits the new version
# and tags it vX.Y.Z. It does not push.
set -euo pipefail
cd "$(dirname "${BASH_SOURCE[0]}")/.."
fail() { echo "$*" >&2; exit 1; }

IFS=. read -r major minor patch < <(sed -n 's/^version=//p' version.properties)
case ${1:-} in
  major) next=$((major + 1)).0.0 ;;
  minor) next=$major.$((minor + 1)).0 ;;
  patch) next=$major.$minor.$((patch + 1)) ;;
  *) fail "Usage: $0 patch|minor|major   (now $major.$minor.$patch)" ;;
esac

[[ $(git branch --show-current) == main ]] || fail "Switch to main first."
[[ -z $(git status --porcelain) ]] || fail "Commit your changes first."
[[ -z $(git tag --list "v$next") ]] || fail "Tag v$next already exists."
awk '/^## /{on = ($0 == "## Unreleased"); next} on && /^- /{found = 1} END{exit !found}' CHANGELOG.md ||
  fail 'List the changes under "Unreleased" in CHANGELOG.md first.'

[[ -f ${MY_FINANCE_SIGNING:-$HOME/my-finance-signing/signing.properties} ]] || fail "Release key not found. See README.md."

if [[ -z ${JAVA_HOME:-} && -d $HOME/dev/jdk17 ]]; then export JAVA_HOME=$HOME/dev/jdk17; fi
# The background phone updater builds in the same folder; two builds at once can spoil each other.
UPDATER=my-finance-phone.service
if systemctl --user --quiet is-active "$UPDATER" 2>/dev/null; then
  trap 'systemctl --user start "$UPDATER"' EXIT
  systemctl --user stop "$UPDATER"
fi
trap 'git checkout --quiet HEAD -- version.properties CHANGELOG.md; echo "Not released." >&2' ERR
sed -i "s/^version=.*/version=$next/" version.properties
sed -i "s/^## Unreleased$/## Unreleased\n\n## $next - $(date +%F)/" CHANGELOG.md
./gradlew --console=plain --quiet testDebugUnitTest assembleDebug assembleRelease
mkdir -p releases
cp app/build/outputs/apk/release/app-release.apk "releases/my-finance-$next.apk"
git commit --quiet -m "Release $next" version.properties CHANGELOG.md
trap - ERR
git tag -a "v$next" -m "Version $next"
echo "Released $next. To publish it: git push --atomic origin main v$next"
echo "APK to share: releases/my-finance-$next.apk"
