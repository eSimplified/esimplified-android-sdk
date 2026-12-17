#!/usr/bin/env python3
import base64
import hashlib
import os
import re
import shutil
import subprocess
import sys
import tempfile
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
IOS = (ROOT / "Package.swift").exists()
PLATFORM = "iOS" if IOS else "Android"
RELEASES = ROOT / "docs" / "releases"
GUIDE_PDF = ROOT / "docs" / f"eSimplified-{PLATFORM}-SDK-integration-guide.pdf"
LOGO = ROOT / "docs" / "integration-guide" / "images" / "logo.png"
PARTS = [("Developer guide", "README.md"), ("API reference", "SDK_API_REFERENCE.md"), ("Migration guide", "MIGRATION.md")]
INTERNAL_SECTIONS = ("Release history", "Releasing", "Tech Stack", "License")
FONTS = (
    "https://fonts.googleapis.com/css2?family=Open+Sans:wght@400;600;700&display=swap",
    "https://fonts.googleapis.com/css2?family=JetBrains+Mono:wght@400;600&display=swap",
)

CSS = """
@page { size: A4; margin: 18mm 16mm 18mm 16mm; }
* { box-sizing: border-box; }
body { font-family: 'Open Sans', 'Helvetica Neue', Arial, sans-serif; color: #171717; font-size: 10pt; line-height: 1.5; margin: 0; }
.cover { height: 250mm; display: flex; flex-direction: column; justify-content: center; page-break-after: always; }
.cover img { width: 62mm; margin-bottom: 18mm; }
.cover h1 { font-size: 30pt; margin: 0 0 4mm; border: 0; padding: 0; }
.cover p { font-size: 13pt; color: #404040; margin: 0 0 2mm; }
.cover .rule { width: 30mm; height: 1.2mm; background: #49BEC6; margin: 8mm 0; }
.contents { page-break-after: always; }
.contents h1 { border: 0; }
.toc-part { margin-bottom: 6mm; }
.toc-part > a { font-weight: 700; font-size: 12pt; color: #2673B8; text-decoration: none; }
.toc-part ul { list-style: none; padding-left: 4mm; margin: 2mm 0 0; columns: 2; }
.toc-part li { margin: 0 0 1mm; }
.toc-part li a { color: #171717; text-decoration: none; }
.part { page-break-before: always; }
h1 { font-size: 20pt; color: #171717; border-bottom: 1.2mm solid #49BEC6; padding-bottom: 2mm; margin: 0 0 6mm; }
h2 { font-size: 14pt; color: #2673B8; margin: 9mm 0 3mm; page-break-after: avoid; }
h3 { font-size: 11.5pt; margin: 6mm 0 2mm; page-break-after: avoid; }
h4 { font-size: 10pt; margin: 4mm 0 1.5mm; page-break-after: avoid; }
p, li { orphans: 3; widows: 3; }
a { color: #2673B8; }
code { font-family: 'JetBrains Mono', Menlo, Consolas, monospace; font-size: 8.4pt; background: #F5F5F5; padding: 0.3mm 1mm; border-radius: 1mm; overflow-wrap: anywhere; }
pre { background: #F5F5F5; border-left: 1mm solid #49BEC6; padding: 3mm; border-radius: 1mm; white-space: pre-wrap; overflow-wrap: anywhere; page-break-inside: auto; }
pre code { background: none; padding: 0; font-size: 7.8pt; line-height: 1.4; }
table { border-collapse: collapse; width: 100%; margin: 3mm 0; font-size: 8.4pt; table-layout: auto; }
th { background: #171717; color: #FFFFFF; text-align: left; padding: 1.6mm 2mm; }
td { border-bottom: 0.2mm solid #D1D1D1; padding: 1.6mm 2mm; vertical-align: top; overflow-wrap: anywhere; }
td:first-child, td:first-child code { overflow-wrap: break-word; }
tr { page-break-inside: avoid; }
blockquote { border-left: 1mm solid #2673B8; margin: 3mm 0; padding: 1mm 4mm; color: #404040; background: #F5F5F5; }
"""


def sdk_version():
    if IOS:
        text = (ROOT / "Sources" / "EsimplifiedSDK" / "EsimplifiedSDK.swift").read_text()
        return re.search(r'public static let version = "([^"]+)"', text).group(1)
    text = (ROOT / "sdk" / "src" / "main" / "java" / "io" / "esimplified" / "sdk" / "EsimSdk.kt").read_text()
    return re.search(r'const val VERSION: String = "([^"]+)"', text).group(1)


def folder(version):
    return RELEASES / version


def documentation_name(version):
    return f"eSimplified-{PLATFORM}-SDK-{version}-documentation.pdf"


def guide_name(version):
    return f"eSimplified-{PLATFORM}-SDK-{version}-integration-guide.pdf"


def source_files():
    return [ROOT / name for _, name in PARTS] + [
        ROOT / "docs" / "integration-guide" / "pdf-source.sha256",
        LOGO,
        ROOT / "scripts" / "build-release-docs.py",
    ]


def source_hash():
    digest = hashlib.sha256()
    for path in source_files():
        digest.update(path.relative_to(ROOT).as_posix().encode())
        digest.update(path.read_bytes())
    return digest.hexdigest()


def chrome():
    for name in (os.environ.get("CHROME"), "google-chrome", "google-chrome-stable", "chromium", "chromium-browser"):
        if name and shutil.which(name):
            return shutil.which(name)
    mac = "/Applications/Google Chrome.app/Contents/MacOS/Google Chrome"
    if os.path.exists(mac):
        return mac
    sys.exit("Chrome not found. Set CHROME to its path.")


def client_text(name):
    text = (ROOT / name).read_text()
    if name == "README.md":
        for title in INTERNAL_SECTIONS:
            text = re.sub(rf"^## {re.escape(title)}.*?(?=^## |\Z)", "", text, flags=re.M | re.S)
    text = re.sub(r"^# .*\n", "", text, count=1)
    return text.replace("\\<", "&lt;").replace("\\>", "&gt;")


def page_html(version):
    try:
        import markdown
    except ImportError:
        sys.exit("The Python package 'markdown' is needed. Run: python3 -m pip install markdown")
    names = [name for _, name in PARTS]
    sections, contents = [], []
    for index, (title, name) in enumerate(PARTS, 1):
        converter = markdown.Markdown(
            extensions=["tables", "fenced_code", "sane_lists", "toc"],
            extension_configs={"toc": {"toc_depth": "2-2"}},
        )
        body = converter.convert(client_text(name))
        toc = converter.toc
        body = re.sub(r'id="', f'id="p{index}-', body)
        body = re.sub(r'href="#', f'href="#p{index}-', body)
        for number, other in enumerate(names, 1):
            body = body.replace(f'href="{other}#', f'href="#p{number}-').replace(f'href="{other}"', f'href="#part{number}"')
        body = re.sub(r'<a href="(?!#|https?:|mailto:)[^"]*">(.*?)</a>', r"\1", body)
        toc = re.sub(r'href="#', f'href="#p{index}-', toc)
        sections.append(f'<section class="part"><h1 id="part{index}">Part {index}. {title}</h1>{body}</section>')
        contents.append(f'<div class="toc-part"><a href="#part{index}">Part {index}. {title}</a>{toc}</div>')
    logo = base64.b64encode(LOGO.read_bytes()).decode()
    fonts = "".join(f'<link rel="stylesheet" href="{href}">' for href in FONTS)
    return (
        f'<!DOCTYPE html><html><head><meta charset="utf-8"><title>eSimplified {PLATFORM} SDK {version}</title>'
        f"{fonts}<style>{CSS}</style></head><body>"
        f'<div class="cover"><img src="data:image/png;base64,{logo}"><h1>eSimplified {PLATFORM} SDK</h1>'
        f'<p>Full documentation, version {version}</p><div class="rule"></div>'
        f"<p>Developer guide, API reference and migration guide</p></div>"
        f'<div class="contents"><h1>Contents</h1>{"".join(contents)}</div>'
        f'{"".join(sections)}</body></html>'
    )


def build_documentation(version, output):
    with tempfile.TemporaryDirectory() as tmp:
        html = Path(tmp) / "documentation.html"
        html.write_text(page_html(version))
        subprocess.run(
            [
                chrome(),
                "--headless=new",
                "--disable-gpu",
                "--no-sandbox",
                "--no-pdf-header-footer",
                "--virtual-time-budget=15000",
                f"--print-to-pdf={output}",
                html.as_uri(),
            ],
            check=True,
            stdout=subprocess.DEVNULL,
            stderr=subprocess.DEVNULL,
        )
    print(f"Wrote {output}")


def version_key(name):
    return [int(part) if part.isdigit() else 0 for part in re.split(r"[.\-]", name)]


def write_index():
    versions = sorted((p.name for p in RELEASES.iterdir() if p.is_dir()), key=version_key, reverse=True)
    lines = [
        f"# eSimplified {PLATFORM} SDK documentation by release",
        "",
        "One folder per released version. Open the folder that matches the SDK version your app uses.",
        "",
        "| Version | Full documentation | Integration guide |",
        "|---|---|---|",
    ]
    for version in versions:
        lines.append(
            f"| {version} | [{documentation_name(version)}]({version}/{documentation_name(version)}) "
            f"| [{guide_name(version)}]({version}/{guide_name(version)}) |"
        )
    (RELEASES / "README.md").write_text("\n".join(lines) + "\n")


def main():
    version = sdk_version()
    if len(sys.argv) > 1:
        build_documentation(version, Path(sys.argv[1]).resolve())
        return
    target = folder(version)
    target.mkdir(parents=True, exist_ok=True)
    build_documentation(version, target / documentation_name(version))
    shutil.copyfile(GUIDE_PDF, target / guide_name(version))
    (target / "source.sha256").write_text(source_hash() + "\n")
    write_index()
    print(f"docs/releases/{version} is current")


if __name__ == "__main__":
    main()
