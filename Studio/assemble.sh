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
# Pin the upstream OpenTimestamps browser client used by the owner dashboard.
ots_url=https://opentimestamps.org/assets/javascripts/vendor/opentimestamps.min.js
ots_sha=f6181ae00cce58773f8710894c99d0656058f6a1e08c57360b263cd46c54fbf2
ots="$out/android-source/dist/opentimestamps.min.js"
if [[ -n "${IMAG3_OTS_BUNDLE:-}" ]]; then
  cp "$IMAG3_OTS_BUNDLE" "$ots"
  ots_sha="${IMAG3_OTS_SHA256:-$ots_sha}"
else curl --fail --silent --show-error --location --retry 2 "$ots_url" -o "$ots"; fi
printf '%s  %s\n' "$ots_sha" "$ots" | sha256sum --check --status
cp "$studio/third-party/opentimestamps-LICENSE.txt" "$out/android-source/dist/"

cp "$studio/ANDROID.md" "$out/android-source/README.md"
unzip -q "$archive" 'dist/brand/*' 'dist/ocr/*' 'android/assets/raster-srgb.icc' 'android/src/fi/iki/elonen/NanoHTTPD.java' -d "$out/android-source"


# Native modules are vendored in android/src; no cross-repository authentication.
python3 - "$out/android-source" <<'PY'
import pathlib, sys
root = pathlib.Path(sys.argv[1])
manifest = root / "android/AndroidManifest.xml"
s = manifest.read_text()
s = s.replace("    <application ", '    <queries><package android:name="com.termux"/><intent><action android:name="android.intent.action.TTS_SERVICE"/></intent></queries>\n    <application ', 1)
s = s.replace("        <service ", '        <activity android:name="studio.bookloom.MainActivity" android:exported="false" android:configChanges="orientation|screenSize|smallestScreenSize|screenLayout|keyboardHidden" android:windowSoftInputMode="adjustResize"/>\n        <service ', 1)
s = s.replace("        <service ", '        <activity android:name="com.xxxink.bridge.MainActivity" android:exported="false"/>\n        <service ', 1)
manifest.write_text(s)
server = root / "android/src/fi/iki/elonen/NanoHTTPD.java"
s = server.read_text()
original = """                sendBodyWithCorrectTransferAndEncoding(outputStream, pending);
                outputStream.flush();
                safeClose(this.data);
            } catch (IOException ioe) {
                NanoHTTPD.LOG.log(Level.SEVERE, "Could not send response to the client", ioe);
            }"""
fixed = """                if (this.requestMethod != Method.HEAD) {
                    sendBodyWithCorrectTransferAndEncoding(outputStream, pending);
                }
                outputStream.flush();
            } catch (IOException ioe) {
                NanoHTTPD.LOG.log(Level.SEVERE, "Could not send response to the client", ioe);
            } finally {
                safeClose(this.data);
            }"""
assert original in s
server.write_text(s.replace(original, fixed, 1))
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

PY

cp -R "$studio/web/." "$out/web/"
cp "$studio/android/assets/"mobile.{css,js} "$out/web/xxxznx/public/_pocket/"
cp "$studio/web/xxxznx/public/_pocket/"header.{mp4,webp} "$studio/web/xxxznx/public/legacy.json" "$out/android-source/android/assets/"
cp -R "$out/android-source/dist" "$out/web/xxxznx/public/studio"
