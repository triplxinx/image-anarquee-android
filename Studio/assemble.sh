#!/usr/bin/env bash
set -euo pipefail

studio="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
out="${1:-$studio/../studio-build}"
archive="$studio/../IA-Next-Android-Codebase.zip"
archive_sha=b24537072963abca9f34a4e355ac6b46fde29d0c2fba818af42aca427d8c4cb5

printf '%s  %s\n' "$archive_sha" "$archive" | sha256sum --check --status
mkdir -- "$out"
out="$(cd "$out" && pwd)"
mkdir "$out/android-source" "$out/web"
cp -R "$studio/android" "$out/android-source/android"
cp -R "$studio/dashboard" "$out/android-source/dist"
cp "$studio/ANDROID.md" "$out/android-source/README.md"
unzip -q "$archive" 'dist/brand/*' 'dist/ocr/*' 'android/assets/raster-srgb.icc' 'android/src/fi/iki/elonen/NanoHTTPD.java' -d "$out/android-source"


# Integrate pinned Bookloom sources into the same APK (no external app required).
book="$(mktemp -d)"
trap 'rm -rf "$book"' EXIT
git init -q "$book"
git -C "$book" fetch -q --depth=1 https://github.com/triplxinx/bookloom-android.git e4f61b1fd3c94ff534d7df4b5c152d7b8b79445a
git -C "$book" checkout -q --detach FETCH_HEAD
test "$(git -C "$book" rev-parse HEAD)" = e4f61b1fd3c94ff534d7df4b5c152d7b8b79445a
cp -R "$book/app/src/main/java/studio/bookloom" "$out/android-source/android/src/studio/"
bridge="$book/bridge"
git init -q "$bridge"
git -C "$bridge" fetch -q --depth=1 https://github.com/triplxinx/pocket-archive-bridge.git 4c2196895eaacc9e18649cec3b58a773642a8b46
git -C "$bridge" checkout -q --detach FETCH_HEAD
test "$(git -C "$bridge" rev-parse HEAD)" = 4c2196895eaacc9e18649cec3b58a773642a8b46
mkdir -p "$out/android-source/android/src/com/xxxink"
cp -R "$bridge/app/src/main/java/com/xxxink/bridge" "$out/android-source/android/src/com/xxxink/"
python3 - "$out/android-source" <<'PY'
import pathlib, sys
root = pathlib.Path(sys.argv[1])
manifest = root / "android/AndroidManifest.xml"
s = manifest.read_text()
s = s.replace("    <application ", '    <queries><intent><action android:name="android.intent.action.TTS_SERVICE"/></intent></queries>\n    <application ', 1)
s = s.replace("        <service ", '        <activity android:name="studio.bookloom.MainActivity" android:exported="false" android:configChanges="orientation|screenSize|smallestScreenSize|screenLayout|keyboardHidden" android:windowSoftInputMode="adjustResize"/>\n        <service ', 1)
s = s.replace("        <service ", '        <activity android:name="com.xxxink.bridge.MainActivity" android:exported="false"/>\n        <service ', 1)
manifest.write_text(s)
main = root / "android/src/studio/ellis/archivedesk/MainActivity.java"
s = main.read_text()
needle = "@JavascriptInterface public void openPhoneHost()"
assert needle in s
s = s.replace(needle, """@JavascriptInterface public void openBookloom() {
            runOnUiThread(() -> {
                if (android.os.Build.VERSION.SDK_INT < 26) {
                    android.widget.Toast.makeText(MainActivity.this, "Bookloom requires Android 8 or newer", android.widget.Toast.LENGTH_LONG).show();
                    return;
                }
                startActivity(new android.content.Intent(MainActivity.this, studio.bookloom.MainActivity.class));
            });
        }
        """ + needle, 1)
s = s.replace(needle, """@JavascriptInterface public void openArchiveBridge() {
            runOnUiThread(() -> {
                if (android.os.Build.VERSION.SDK_INT < 26) {
                    android.widget.Toast.makeText(MainActivity.this, "Archive Bridge requires Android 8 or newer", android.widget.Toast.LENGTH_LONG).show();
                    return;
                }
                startActivity(new android.content.Intent(MainActivity.this, com.xxxink.bridge.MainActivity.class));
            });
        }
        """ + needle, 1)
main.write_text(s)
html = root / "dist/index.html"
s = html.read_text()
needle = '<button class="quiet" id="export">'
assert needle in s
s = s.replace(needle, '<button class="quiet" type="button" onclick="if(window.ArchiveNative){ArchiveNative.openBookloom()}else{alert(\'Bookloom is available in the Android app\')}">Bookloom</button>' + needle, 1)
s = s.replace(needle, """<button class="quiet" type="button" onclick="if(window.ArchiveNative){ArchiveNative.openArchiveBridge()}else{alert('Archive Bridge is available in the Android app')}">Archive Bridge</button>""" + needle, 1)
html.write_text(s)
PY

cp -R "$studio/web/." "$out/web/"
cp -R "$out/android-source/dist" "$out/web/xxxznx/public/studio"
