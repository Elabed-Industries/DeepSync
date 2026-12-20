#!/bin/bash
set -euo pipefail
cd "$(dirname "$0")"
sdk=${ANDROID_HOME:-../sdk}
bt="${BUILD_TOOLS:-$sdk/build-tools/35.0.0}"
[ -d "$bt" ] || bt="$sdk/android-15"
jar="$sdk/platforms/android-35/android.jar"
[ -f "$jar" ] || jar="$sdk/android-35/android.jar"
dir=$(mktemp -d "$PWD/build.XXXXXX")
trap 'rm -rf "$dir"' EXIT
mkdir "$dir/classes" "$dir/web"
python3 pack.py "$dir/web/index.html"
"$bt/aapt2" compile --dir res -o "$dir/res.zip"
sed 's/<manifest /<manifest package="app.stark.alfred" /' AndroidManifest.xml > "$dir/AndroidManifest.xml"
"$bt/aapt2" link -I "$jar" --manifest "$dir/AndroidManifest.xml" --min-sdk-version 28 --target-sdk-version 35 --version-code 4 --version-name 0.4.0 -A "$dir/web" -o "$dir/app.apk" "$dir/res.zip"
if [ -f "$sdk/ecj.jar" ]; then
 java -jar "$sdk/ecj.jar" -proc:none -1.8 -bootclasspath "$jar:$bt/core-lambda-stubs.jar" -d "$dir/classes" java/*.java
else
 javac -source 8 -target 8 -bootclasspath "$jar:$bt/core-lambda-stubs.jar" -d "$dir/classes" java/*.java
fi
"$bt/d8" --release --min-api 28 --lib "$jar" --output "$dir" "$dir"/classes/app/stark/alfred/*.class
python3 - "$dir" <<'PY'
import sys,zipfile
d=sys.argv[1]
with zipfile.ZipFile(d+'/app.apk','a') as z:z.write(d+'/classes.dex','classes.dex',zipfile.ZIP_DEFLATED)
PY
"$bt/zipalign" -f 4 "$dir/app.apk" "$dir/aligned.apk"
if [ -z "${KEYSTORE:-}" ]; then
 KEYSTORE=debug.jks
 export STOREPASS=android
 [ -f "$KEYSTORE" ] || keytool -genkeypair -keystore "$KEYSTORE" -alias test -keyalg RSA -keysize 3072 -validity 3650 -dname "CN=DeepSync Test" -storepass:env STOREPASS
fi
"$bt/apksigner" sign --ks "$KEYSTORE" --ks-pass env:STOREPASS --out DeepSync.apk "$dir/aligned.apk"
"$bt/apksigner" verify --verbose DeepSync.apk
