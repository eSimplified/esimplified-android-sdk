import re
import sys
from pathlib import Path

import markdown

title, *files = sys.argv[1:]
nested_item = re.compile(r"^( +)(?=(?:[-*+]|\d+\.) )", re.M)


def to_html(text):
    text = nested_item.sub(lambda match: match.group(1) if len(match.group(1)) >= 4 else "    ", text)
    return markdown.markdown(text, extensions=["tables", "fenced_code", "toc", "sane_lists"])


body = "\n".join(to_html(Path(name).read_text(encoding="utf-8")) for name in files)
print(f"""<!DOCTYPE html>
<html lang="en">
<head>
<meta charset="utf-8">
<title>{title}</title>
<style>
body {{ font-family: "Open Sans", "Helvetica Neue", Arial, sans-serif; color: #171717; font-size: 11pt; line-height: 1.5; margin: 0 8mm; }}
h1 {{ color: #2673B8; border-bottom: 3px solid #49BEC6; padding-bottom: 4px; page-break-before: always; }}
h1:first-of-type {{ page-break-before: avoid; }}
h2 {{ color: #2673B8; margin-top: 1.6em; }}
h3 {{ color: #404040; }}
code {{ font-family: Menlo, Consolas, monospace; font-size: 9pt; background: #F5F5F5; padding: 1px 3px; border-radius: 3px; }}
pre {{ background: #F5F5F5; padding: 8px 10px; border-left: 3px solid #49BEC6; overflow-x: auto; page-break-inside: avoid; }}
pre code {{ background: none; padding: 0; }}
table {{ border-collapse: collapse; width: 100%; font-size: 9.5pt; margin: 0.8em 0; }}
th, td {{ border: 1px solid #d0d0d0; padding: 4px 6px; text-align: left; vertical-align: top; }}
th {{ background: #49BEC6; color: #fff; }}
tr {{ page-break-inside: avoid; }}
</style>
</head>
<body>
<p style="color:#404040">{title}</p>
{body}
</body>
</html>""")
