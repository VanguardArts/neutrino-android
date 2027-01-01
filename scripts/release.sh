#!/usr/bin/env bash
# Builds and signs a release into dist/: the app, and the latest.json that
# installed copies read to find the update. Publishes nothing.
#
# The key stays on this computer. Android accepts an update only if it is signed
# with the same key as the installed app, so never replace it.
set -euo pipefail
cd "$(dirname "$(readlink -f "$0")")/.."

keystore=${NEUTRINO_KEYSTORE:-$HOME/Vanguard-Signing-Keys/neutrino-android/neutrino-android.keystore}
password=${NEUTRINO_KEYSTORE_PASSWORD_FILE:-$HOME/.config/neutrino-android/keystore-password}
certificate=$(cat scripts/certificate.sha256)
sdk=${ANDROID_HOME:-$HOME/Android/Sdk}
tools=$(find "$sdk/build-tools" -mindepth 1 -maxdepth 1 | sort -V | tail -1)

version=$(sed -n 's/^val appVersion = "\(.*\)"$/\1/p' app/build.gradle.kts)
apk=dist/Neutrino-$version.apk
rm -rf dist && mkdir dist

./gradlew --quiet assembleRelease
"$tools/zipalign" -P 16 -f 4 app/build/outputs/apk/release/app-release-unsigned.apk "$apk"
"$tools/apksigner" sign --ks "$keystore" --ks-pass "file:$password" --v4-signing-enabled false "$apk"

signed=$("$tools/apksigner" verify --print-certs "$apk" | sed -n 's/^.*certificate SHA-256 digest: //p')
[ "$signed" = "$certificate" ] || { echo "Signed with the wrong key." >&2; rm -rf dist; exit 1; }

python3 - "$version" "$apk" <<'PY'
import hashlib, json, re, sys
version, apk = sys.argv[1:]
log = open("CHANGELOG.md", encoding="utf-8").read()
entry = re.search(rf"^## \[{re.escape(version)}\][^\n]*\n(.*?)(?=^## \[|\Z)", log, re.S | re.M)
if not entry:
    sys.exit(f"CHANGELOG.md has no entry for {version}.")
notes = entry[1].strip()
open("dist/notes.md", "w", encoding="utf-8").write(notes + "\n")
# The app shows plain text: one line per paragraph or point, without Markdown.
plain = re.sub(r"\n(?!\n|[-#])[ ]*", " ", notes)
plain = re.sub(r"^#+ ", "", plain, flags=re.M)
plain = re.sub(r"^- ", "• ", plain, flags=re.M).replace("**", "").replace("`", "")
data = open(apk, "rb").read()
json.dump(
    {"version": version, "size": len(data), "sha256": hashlib.sha256(data).hexdigest(), "notes": plain},
    open("dist/latest.json", "w", encoding="utf-8"), ensure_ascii=False, indent=2)
PY
ls -l dist
