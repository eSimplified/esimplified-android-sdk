#!/usr/bin/env python3
import importlib.util
import json
import re
import subprocess
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
SCRIPTS = ROOT / "scripts"
GUIDE = ROOT / "docs" / "integration-guide"
IOS = (ROOT / "Package.swift").exists()
VERSION = r"\d+\.\d+\.\d+[0-9A-Za-z.\-]*"
INSTALL_LINES = (
    [rf'(\bfrom:\s*"){VERSION}(")', rf"(\bfrom `){VERSION}(`)"]
    if IOS
    else [rf"(io\.github\.esimplified:android-sdk(?:-koin)?:){VERSION}()"]
)


def load(name):
    spec = importlib.util.spec_from_file_location(name.replace("-", "_"), SCRIPTS / f"{name}.py")
    module = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(module)
    return module


def run(script, *arguments):
    subprocess.run([sys.executable, str(SCRIPTS / script), *arguments], cwd=ROOT, check=True)


def rewrite(path, text):
    if path.read_text() != text:
        path.write_text(text)
        print(f"Updated {path.relative_to(ROOT)}")


def sync_version(check, version):
    for name in ("README.md", "SDK_API_REFERENCE.md"):
        path = ROOT / name
        text = path.read_text()
        for pattern in INSTALL_LINES:
            text = re.sub(pattern, rf"\g<1>{version}\g<2>", text)
        rewrite(path, text)

    deck = json.loads((GUIDE / "deck.json").read_text())
    cover = GUIDE / "slides" / f"{deck['order'][0]}.html"
    rewrite(cover, re.sub(rf"(SDK ){VERSION}", rf"\g<1>{version}", cover.read_text()))
    for name in deck["order"]:
        slide = GUIDE / "slides" / f"{name}.html"
        text = slide.read_text()
        for old in set(check.install_versions(check.slide_text(name))) - {version}:
            text = text.replace(old, version)
        rewrite(slide, text)


def main():
    sys.dont_write_bytecode = True
    check = load("check-docs")
    version = check.sdk_version()
    sync_version(check, version)

    run("endpoints.py", "--write")
    if IOS:
        run("public-api.py", "--write")

    if not check.HASH_FILE.exists() or check.HASH_FILE.read_text().strip() != check.source_hash():
        run("build-integration-guide.py")

    release = load("build-release-docs")
    target = release.folder(version)
    stamp = target / "source.sha256"
    built = all((target / name).exists() for name in (release.documentation_name(version), release.guide_name(version)))
    if not built or not stamp.exists() or stamp.read_text().strip() != release.source_hash():
        run("build-release-docs.py")

    print(f"Generated docs are current for SDK {version}")


if __name__ == "__main__":
    main()
