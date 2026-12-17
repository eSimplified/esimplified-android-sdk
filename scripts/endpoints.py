#!/usr/bin/env python3
import re
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
REFERENCE = ROOT / "SDK_API_REFERENCE.md"
START = "<!-- endpoints:start -->"
END = "<!-- endpoints:end -->"
IOS = (ROOT / "Package.swift").exists()


def split_functions(text, pattern):
    starts = [(m.start(), m.group("name"), bool(m.group("private"))) for m in re.finditer(pattern, text, re.M)]
    functions = []
    for index, (start, name, private) in enumerate(starts):
        end = starts[index + 1][0] if index + 1 < len(starts) else len(text)
        functions.append((name, private, text[start:end]))
    return functions


def resolve(functions, direct_of):
    direct = {}
    bodies = {}
    for name, _, body in functions:
        direct.setdefault(name, [])
        for request in direct_of(body):
            if request not in direct[name]:
                direct[name].append(request)
        bodies[name] = bodies.get(name, "") + body
    resolved = {}

    def requests_of(name, seen):
        if direct[name]:
            return direct[name]
        found = []
        body = bodies[name].split("\n", 1)[1] if "\n" in bodies[name] else ""
        for other in direct:
            if other == name or other in seen:
                continue
            if re.search(rf"(?<![\w.]){re.escape(other)}\(", body):
                for request in requests_of(other, seen | {name}):
                    if request not in found:
                        found.append(request)
        return found

    for name, private, _ in functions:
        if not private and name not in resolved:
            resolved[name] = requests_of(name, set())
    return resolved


def ios_tables():
    source = ROOT / "Sources/EsimplifiedSDK"
    raw = dict(re.findall(r'case (\w+) = "([^"]+)"', (source / "Network/Endpoints.swift").read_text()))

    def direct_of(body):
        requests = []
        calls = [m.start() for m in re.finditer(r"client\.(?:fetch|fetchData)\w*\(|endpoint:\s*\.\w+", body)]
        for match in re.finditer(r"endpoint:\s*\.(\w+)", body):
            following = [c for c in calls if c > match.start()]
            segment = body[match.start(): following[0] if following else len(body)]
            method = re.search(r"method:\s*\.(\w+)", segment)
            path = raw[match.group(1)]
            prefix = "/" if path.startswith("auth/") else "/api/v2/"
            if "placeholder" in path:
                path = path.replace("placeholder", "{id}")
            elif re.search(r"\bid:\s*\w", segment):
                path += "/{id}"
            requests.append(f"{method.group(1) if method else 'GET'} {prefix}{path}/")
        if "client.refreshSession(" in body:
            requests.append("POST /auth/token/")
        return requests

    tables = []
    for file in sorted((source / "Repository/Implementation").glob("*RepositoryImpl.swift")):
        functions = split_functions(file.read_text(), r"^[ \t]*(?P<private>(?:private|fileprivate) )?(?:static )?func (?P<name>\w+)")
        tables.append((file.stem.removesuffix("Impl"), resolve(functions, direct_of)))
    return tables


def android_tables():
    source = ROOT / "sdk/src/main/java/io/esimplified/sdk"
    service = (source / "network/ApiService.kt").read_text()
    routes = {}
    for verb, path, name in re.findall(r'@(GET|POST|PATCH|PUT|DELETE)\(\s*"([^"]+)"\s*\)[\s\S]*?suspend fun (\w+)\(', service):
        routes[name] = f"{verb} /{path}"

    def direct_of(body):
        return [routes[name] for name in re.findall(r"apiService\.(\w+)\(", body) if name in routes]

    tables = []
    for file in sorted((source / "repository/impl").glob("*RepositoryImpl.kt")):
        functions = split_functions(
            file.read_text(),
            r"^[ \t]*(?P<private>(?:private|internal) )?(?:override )?(?:suspend )?fun (?:<[^>]+> )?(?P<name>\w+)\(",
        )
        tables.append((file.stem.removesuffix("Impl"), resolve(functions, direct_of)))
    return tables


def render():
    lines = [
        START,
        "",
        "Generated from the SDK source by `scripts/endpoints.py`. Every path is relative to the base URL for your environment.",
        "A method with no row here makes no request of its own.",
        "",
    ]
    for repository, methods in ios_tables() if IOS else android_tables():
        rows = [(name, requests) for name, requests in methods.items() if requests]
        if not rows:
            continue
        lines += [f"### {repository} endpoints", "", "| Method | Request |", "|---|---|"]
        for name, requests in rows:
            lines.append(f"| `{name}` | " + "<br>".join(f"`{request}`" for request in requests) + " |")
        lines.append("")
    lines.append(END)
    return "\n".join(lines)


def main():
    text = REFERENCE.read_text()
    if START not in text or END not in text:
        sys.exit(f"{REFERENCE.name} has no {START} … {END} block")
    before, rest = text.split(START, 1)
    current, after = rest.split(END, 1)
    generated = render()
    if "--write" in sys.argv:
        REFERENCE.write_text(before + generated + after)
        print(f"Wrote the endpoint tables in {REFERENCE.name}")
        return
    if (START + current + END).strip() != generated.strip():
        sys.exit("The endpoint tables in SDK_API_REFERENCE.md do not match the code. Run: python3 scripts/endpoints.py --write")
    print("Endpoint tables match the code")


if __name__ == "__main__":
    main()
