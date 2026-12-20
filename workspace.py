"""DeepSync source maintenance and optional read-only Portal companion. Python 3.11+."""
import argparse
import asyncio
import csv
import hashlib
import json
from pathlib import Path
import os
import sys
import zipfile

ROOT = Path(__file__).resolve().parent
SOURCES = ROOT / "sources"


def verify():
    total = 0
    with (SOURCES / "index.csv").open(encoding="utf-8", newline="") as stream:
        for row in csv.DictReader(stream):
            if row["status"] != "included":
                continue
            file = (SOURCES / row["tree"] / row["path"]).resolve()
            if not file.is_relative_to(SOURCES) or not file.is_file():
                raise ValueError(f"Missing source: {file.name}")
            data = file.read_bytes()
            if len(data) != int(row["bytes"]) or hashlib.sha256(data).hexdigest() != row["sha256"]:
                raise ValueError(f"Source mismatch: {file.name}")
            total += 1
    print(f"Verified {total} reference files.")


def export_source(destination):
    # Only known app inputs. Never collect build output, local properties or signing keys.
    files = ["AndroidManifest.xml", "build.gradle", "settings.gradle", "gradlew", "gradlew.bat",
             "gradle/wrapper/gradle-wrapper.properties", "gradle/wrapper/gradle-wrapper.jar",
             "gradle/LICENSE.txt", "README.md", ".gitignore", "assets/index.html",
             "res/drawable/alfred.xml", "build.sh", "pack.py", "browser.js", "preview.py",
             "test_ui.py", "test_preview.py", "BUILD_AND_TEST.md", "INTEGRATION.md",
             "DEEPSYNC_PROJECT_REPORT.md", "VALIDATION.md",
             "companion.py", "deepsync_tasks.py", "workspace.py", "requirements-portal.txt"]
    files += [str(p.relative_to(ROOT)) for folder in ("java", "res", "tests") for p in (ROOT/folder).rglob("*") if p.is_file() and p.suffix in (".java", ".xml", ".py")]
    files = sorted(set(files))
    with zipfile.ZipFile(destination, "x", compression=zipfile.ZIP_DEFLATED) as archive:
        for name in files:
            p = ROOT / name
            if p.is_symlink() or not p.resolve().is_relative_to(ROOT):
                raise ValueError("Unexpected file link")
            archive.write(p, "DeepSync/" + name)
    print(f"Exported {len(files)} application files to {destination}")


def make_plan(packages, chosen):
    if not 1 <= len(chosen) <= 15:
        raise ValueError("Choose between 1 and 15 app IDs.")
    available = set()
    for row in packages:
        if isinstance(row, str):
            available.add(row)
        elif isinstance(row, dict):
            for key in ("packageName", "package", "package_name", "app_id"):
                if isinstance(row.get(key), str):
                    available.add(row[key])
    import re
    for app in chosen:
        if not re.fullmatch(r"[A-Za-z][A-Za-z0-9_.]{1,199}", app) or app not in available:
            raise ValueError("An app ID was invalid or missing on the device.")
    return {"title": "Selected apps", "steps": [{"op": "launch", "value": app} for app in chosen]}


async def portal(chosen, destination, test_transport=None):
    # The client is loaded only when the developer explicitly chooses the optional bridge.
    sys.path.insert(0, str(SOURCES / "portal" / "src"))
    from droidrun_agent import PortalHTTPClient
    import httpx
    token = os.environ.get("PORTAL_TOKEN", "")
    if not token:
        raise ValueError("Set PORTAL_TOKEN in the process environment.")
    url = "http://127.0.0.1:8080"
    client = PortalHTTPClient(url, token, timeout=5)
    async with httpx.AsyncClient(base_url=url, trust_env=False, follow_redirects=False,
                                 transport=test_transport, timeout=5) as connection:
        client._client = connection
        await client.ping()
        packages = await client.get_packages()
        plan = make_plan(packages, chosen)
    with destination.open("x", encoding="utf-8") as f:
        json.dump(plan, f, ensure_ascii=False, indent=2)
    print(f"Saved {len(chosen)} selected launch steps. Review in DeepSync before running.")


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    sub = parser.add_subparsers(dest="command", required=True)
    sub.add_parser("verify")
    sub.add_parser("app-source").add_argument("output", type=Path)
    bridge = sub.add_parser("portal-plan")
    bridge.add_argument("output", type=Path)
    bridge.add_argument("apps", nargs="+")
    args = parser.parse_args()
    if args.command == "verify":
        verify()
    elif args.command == "app-source":
        export_source(args.output)
    else:
        try:
            asyncio.run(portal(args.apps, args.output))
        except (FileExistsError, ValueError, ImportError):
            raise
        except Exception:
            raise SystemExit("Portal did not respond as expected. Check local service and authorization.")


if __name__ == "__main__":
    try:
        main()
    except (OSError, ValueError, ImportError) as e:
        raise SystemExit(str(e))
