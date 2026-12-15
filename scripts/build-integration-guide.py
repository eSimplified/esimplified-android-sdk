import json
import os
import shutil
import subprocess
import sys
import tempfile
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
GUIDE = ROOT / "docs" / "integration-guide"

BASE_CSS = """
@page { size: 1920px 1080px; margin: 0; }
* { box-sizing: border-box; }
html, body { margin: 0; padding: 0; background: #FFFFFF; }
section { width: 1920px; height: 1080px; position: relative; overflow: hidden; break-after: page; }
section:last-of-type { break-after: auto; }
section h1, section h2, section h3, section p { margin: 0; }
section aside { display: none; }
section ul { margin: 0; padding-left: 1.1em; }
section table { border-collapse: collapse; }
section th { text-align: left; font-weight: 700; color: #171717; padding: 10px 16px; border-bottom: 1px solid #D1D1D1; }
section td { text-align: left; vertical-align: middle; padding: 10px 16px; border-bottom: 1px solid #D1D1D1; }
html { -webkit-print-color-adjust: exact; print-color-adjust: exact; }
.code, .mono { font-variant-ligatures: none; }
"""


def chrome():
    for name in (os.environ.get("CHROME"), "google-chrome", "google-chrome-stable", "chromium", "chromium-browser"):
        if name and shutil.which(name):
            return shutil.which(name)
    mac = "/Applications/Google Chrome.app/Contents/MacOS/Google Chrome"
    if os.path.exists(mac):
        return mac
    sys.exit("Chrome not found. Set CHROME to its path.")


def page_html():
    deck = json.loads((GUIDE / "deck.json").read_text())
    fonts = "".join(f'<link rel="stylesheet" href="{face["href"]}">' for face in deck["faces"].values())
    slides = "\n".join((GUIDE / "slides" / f"{name}.html").read_text() for name in deck["order"])
    return (
        f'<!DOCTYPE html><html><head><meta charset="utf-8"><title>{deck["title"]}</title>{fonts}'
        f'<style>{BASE_CSS}</style><style>{(GUIDE / "deck.css").read_text()}</style></head>'
        f"<body>{slides}</body></html>"
    )


def build(output):
    with tempfile.TemporaryDirectory() as tmp:
        html = Path(tmp) / "guide.html"
        html.write_text(page_html())
        shutil.copytree(GUIDE / "images", Path(tmp) / "images")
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


def write_hash():
    sys.dont_write_bytecode = True
    sys.path.insert(0, str(ROOT / "scripts"))
    import importlib
    check = importlib.import_module("check-docs")
    (GUIDE / "pdf-source.sha256").write_text(check.source_hash() + "\n")


if __name__ == "__main__":
    deck = json.loads((GUIDE / "deck.json").read_text())
    default = ROOT / "docs" / deck["pdf"]
    if len(sys.argv) > 1:
        build(Path(sys.argv[1]).resolve())
    else:
        build(default)
        write_hash()
