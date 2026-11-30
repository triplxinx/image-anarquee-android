"""Verify the WebView can serve every local dashboard startup script."""
from html.parser import HTMLParser
from pathlib import Path
import re
import sys
from zipfile import ZipFile


class DashboardScripts(HTMLParser):
    def __init__(self):
        super().__init__()
        self.scripts = set()

    def handle_starttag(self, tag, attrs):
        src = dict(attrs).get("src", "")
        if tag == "script" and src.startswith("./"):
            self.scripts.add(src[1:])


def main():
    activity = (Path(__file__).resolve().parents[1] / "android/src/studio/ellis/archivedesk/MainActivity.java")
    allowlist = set(re.findall(r'assets\.put\("(/[^"]+)",\s*"text/javascript"\)', activity.read_text()))
    with ZipFile(sys.argv[1]) as apk:
        html = DashboardScripts()
        html.feed(apk.read("assets/desk/index.html").decode())
        assert {"/foundry-lessons.js", "/onboarding.js", "/setup.js", "/takeout.js", "/app.js"}.issubset(html.scripts)
        packaged = {name.removeprefix("assets/desk") for name in apk.namelist()}
        missing = html.scripts - packaged
        assert not missing, f"Missing APK dashboard scripts: {sorted(missing)}"
        blocked = html.scripts - allowlist
        assert not blocked, f"Dashboard scripts outside the WebView allowlist: {sorted(blocked)}"
    print(f"Verified {len(html.scripts)} packaged dashboard scripts.")


if __name__ == "__main__":
    main()
