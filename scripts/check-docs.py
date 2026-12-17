import hashlib
import html
import importlib.util
import json
import re
import subprocess
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
GUIDE = ROOT / "docs" / "integration-guide"
HASH_FILE = GUIDE / "pdf-source.sha256"
IOS = (ROOT / "Package.swift").exists()
problems = []


def fail(message):
    problems.append(message)


def source_files():
    deck = json.loads((GUIDE / "deck.json").read_text())
    files = [GUIDE / "deck.json", GUIDE / "deck.css", ROOT / "scripts" / "build-integration-guide.py"]
    files += [GUIDE / "slides" / f"{name}.html" for name in deck["order"]]
    files += sorted((GUIDE / "images").iterdir())
    return files


def source_hash():
    digest = hashlib.sha256()
    for path in source_files():
        digest.update(path.relative_to(ROOT).as_posix().encode())
        digest.update(path.read_bytes())
    return digest.hexdigest()


def sdk_version():
    if IOS:
        text = (ROOT / "Sources" / "EsimplifiedSDK" / "EsimplifiedSDK.swift").read_text()
        return re.search(r'public static let version = "([^"]+)"', text).group(1)
    text = (ROOT / "sdk" / "src" / "main" / "java" / "io" / "esimplified" / "sdk" / "EsimSdk.kt").read_text()
    return re.search(r'const val VERSION: String = "([^"]+)"', text).group(1)


def repositories():
    if IOS:
        text = (ROOT / "Sources" / "EsimplifiedSDK" / "EsimplifiedSDK.swift").read_text()
        found = dict(re.findall(r"public let (\w+Repository): (\w+)", text))
    else:
        text = (ROOT / "sdk" / "src" / "main" / "java" / "io" / "esimplified" / "sdk" / "EsimSdk.kt").read_text()
        found = dict(re.findall(r"val (\w+Repository): (\w+) get\(\)", text))
    found.update({kind: kind for kind in list(found.values())})
    return found


def methods():
    found = {}
    if IOS:
        for line in (ROOT / "api" / "EsimplifiedSDK.api").read_text().splitlines():
            path = line.split(": ", 1)[0].split(".")
            if len(path) == 2:
                found.setdefault(path[0], set()).add(path[1].split("(", 1)[0])
        return found
    owner = None
    for line in (ROOT / "sdk" / "api" / "sdk.api").read_text().splitlines():
        block = re.match(r"public .*(?:class|interface) ([\w/$]+)", line)
        if block:
            owner = block.group(1).split("/")[-1]
            continue
        fun = re.match(r"\s+public .*fun (\w+)(?:-\w+)?(?:\$default)? \((L[\w/$]+;)?", line)
        if fun and owner and "$default" not in line:
            name = fun.group(1)
            found.setdefault(owner, set()).add(name)
            if fun.group(2) and "static" in line:
                found.setdefault(fun.group(2)[1:-1].split("/")[-1], set()).add(name)
    return found


def slide_text(name):
    raw = (GUIDE / "slides" / f"{name}.html").read_text()
    raw = re.sub(r"<br\s*/?>", "\n", raw)
    return html.unescape(re.sub(r"<[^>]+>", " ", raw)).replace("\xa0", " ")


def bindings(text, repos):
    repo = r"`?(?:(?:EsimplifiedSdk|EsimplifiedSDK|sdk)\.)?(\w+Repository\w*)`?"
    patterns = [
        r"\b(\w+)\s*:\s*(\w+Repository\w*)\??(?![\w.])",
        r"\b(?:val|var|let)\s+(\w+)\s*(?::\s*\w+\??\s*)?=\s*(?:try\s+)?(?:await\s+)?" + repo + r"(?!\s*\.)",
        r"(?://|#)\s*(\w+) is (?:an? )?" + repo,
        r"[`\"\u201c](\w+)[`\"\u201d] is (?:an? )?" + repo,
    ]
    found = {}
    for stem in set(re.findall(r"\b([a-z]\w*)Repo\b", text)):
        if f"{stem}Repository" in repos:
            found.setdefault(f"{stem}Repo", set()).add(repos[f"{stem}Repository"])
    for pattern in patterns:
        for name, kind in re.findall(pattern, text):
            if kind in repos and name not in repos:
                found.setdefault(name, set()).add(repos[kind])
    return found


def check_calls(where, text, repos, api, bound=None):
    for repo, call in re.findall(r"\b(\w+Repository)(?:[ \t]*\n\s*)?\.(\w+)", text):
        if repo not in repos:
            fail(f"{where}: {repo} is not a repository of this SDK")
        elif call not in api.get(repos[repo], set()):
            fail(f"{where}: {repo}.{call} does not exist in the SDK")
    for name, kinds in (bound or {}).items():
        if len(kinds) != 1:
            continue
        kind = next(iter(kinds))
        for call in re.findall(r"(?<![\w.])" + re.escape(name) + r"(?:[ \t]*\n\s*)?\.(\w+)\s*[({]", text):
            if call not in api.get(kind, set()):
                fail(f"{where}: {name}.{call} does not exist in the SDK ({name} is a {kind})")


def check_reference_tables(deck, repos, api):
    listed = set()
    for name in deck["order"]:
        raw = (GUIDE / "slides" / f"{name}.html").read_text()
        for cells in re.findall(r"<tr>((?:\s*<td>.*?</td>)+)\s*</tr>", raw, re.S):
            values = [html.unescape(re.sub(r"<[^>]+>", "", c)).strip() for c in re.findall(r"<td>(.*?)</td>", cells, re.S)]
            if len(values) != 3 or not values[0].endswith("Repository"):
                continue
            repo = values[0]
            listed.add(repo)
            if repo not in repos:
                fail(f"guide slide {name}: {repo} is not a repository of this SDK")
                continue
            for call in [c.strip() for c in values[2].split(",") if c.strip()]:
                if call not in api.get(repos[repo], set()):
                    fail(f"guide slide {name}: {repo} lists {call}, which does not exist in the SDK")
    for repo, kind in sorted(repos.items()):
        if repo != kind and repo not in listed and kind not in listed:
            fail(f"guide reference slides: {repo} is missing")


def check_markdown(name, repos, api):
    text = (ROOT / name).read_text()
    bound = bindings(text, repos)
    history = re.search(r"^## Release history", text, re.M)
    for block in re.finditer(r"```(?:swift|kotlin|kt)\n(.*?)```", text, re.S):
        current = not history or block.start() < history.start()
        check_calls(name, block.group(1), repos, api, bound if current else None)


def install_versions(text):
    if IOS:
        return re.findall(r'\bfrom:\s*"([^"]+)"', text) + re.findall(r"\bfrom `(\d[^`]*)`", text)
    return [v for v in re.findall(r"io\.github\.esimplified:android-sdk(?:-koin)?:([^\s\"'`)]+)", text) if v[0].isdigit()]


def check_install_versions(deck, version):
    sources = {name: (ROOT / name).read_text() for name in ("README.md", "SDK_API_REFERENCE.md")}
    sources.update({f"guide slide {name}": slide_text(name) for name in deck["order"]})
    for where, text in sources.items():
        found = install_versions(text)
        if where in ("README.md", "SDK_API_REFERENCE.md") and not found:
            fail(f"{where}: no install line for version {version}")
        for other in sorted(set(found) - {version}):
            fail(f"{where}: install line names {other}, but the SDK is {version}")


def release_docs():
    spec = importlib.util.spec_from_file_location("build_release_docs", ROOT / "scripts" / "build-release-docs.py")
    module = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(module)
    return module


def check_release_docs(version, changed):
    docs = release_docs()
    rebuild = "Run: python3 scripts/build-release-docs.py"
    target = docs.folder(version)
    for name in (docs.documentation_name(version), docs.guide_name(version)):
        if not (target / name).exists():
            fail(f"docs/releases/{version}/{name} is missing. {rebuild}")
    stamp = target / "source.sha256"
    if not stamp.exists() or stamp.read_text().strip() != docs.source_hash():
        fail(f"docs/releases/{version} was not rebuilt after the docs changed. {rebuild}")
    index = docs.RELEASES / "README.md"
    if not index.exists() or f"| {version} |" not in index.read_text():
        fail(f"docs/releases/README.md does not list {version}. {rebuild}")
    if changed is None:
        return
    for path in sorted(changed):
        if path.startswith("docs/releases/") and path != "docs/releases/README.md" and not path.startswith(f"docs/releases/{version}/"):
            fail(f"{path} belongs to a version that is already released: its docs stay as they shipped")


def changed_files(base):
    out = subprocess.run(["git", "diff", "--name-only", f"{base}...HEAD"], cwd=ROOT, capture_output=True, text=True, check=True)
    return set(out.stdout.split())


def main():
    deck = json.loads((GUIDE / "deck.json").read_text())
    version = sdk_version()
    repos = repositories()
    api = methods()

    if not IOS:
        gradle = (ROOT / "sdk" / "build.gradle.kts").read_text()
        coordinate = re.search(r'coordinates\("io.github.esimplified", "android-sdk", "([^"]+)"\)', gradle).group(1)
        if coordinate != version:
            fail(f"sdk/build.gradle.kts publishes {coordinate} but EsimplifiedSdk.VERSION is {version}")

    cover = slide_text(deck["order"][0])
    if f"SDK {version}" not in cover:
        fail(f"guide cover: must say 'SDK {version}'")
    check_install_versions(deck, version)

    slides = {name: slide_text(name) for name in deck["order"]}
    bound = bindings("\n".join(slides.values()), repos)
    for name, text in slides.items():
        check_calls(f"guide slide {name}", text, repos, api, bound)
    check_reference_tables(deck, repos, api)
    for name in ("README.md", "SDK_API_REFERENCE.md"):
        check_markdown(name, repos, api)

    if not HASH_FILE.exists() or HASH_FILE.read_text().strip() != source_hash():
        fail(f"docs/{deck['pdf']} was not rebuilt after the guide changed. Run: python3 scripts/build-integration-guide.py")

    changed = changed_files(sys.argv[sys.argv.index("--base") + 1]) if "--base" in sys.argv else None
    check_release_docs(version, changed)

    if changed is not None:
        api_file = "api/EsimplifiedSDK.api" if IOS else "sdk/api/sdk.api"
        if api_file in changed and "SDK_API_REFERENCE.md" not in changed:
            fail(f"{api_file} changed, so the public API changed: update SDK_API_REFERENCE.md in the same pull request")
        if any(p.startswith("docs/integration-guide/") for p in changed) and f"docs/{deck['pdf']}" not in changed:
            fail(f"the guide source changed but docs/{deck['pdf']} did not: rebuild it")

    if problems:
        print("Docs are out of date:")
        for problem in problems:
            print(f"  - {problem}")
        sys.exit(1)
    print(f"Docs match SDK {version}: README, SDK_API_REFERENCE, MIGRATION, the integration guide and docs/releases/{version}")


if __name__ == "__main__":
    main()
