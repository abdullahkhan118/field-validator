#!/usr/bin/env python3
"""Builds the documentation site's pages from README.md, so the README stays the single source.

Each `## ` section of the README becomes a page; the text before the first section is the home page.
Writes build/site-src/*.md and build/site-src/mkdocs.nav.yml. Run from the repo root:

    python3 docs/site/build_pages.py && mkdocs build -f docs/site/mkdocs.yml
"""
import os
import re

ROOT = os.path.normpath(os.path.join(os.path.dirname(__file__), "..", ".."))
OUT = os.path.join(ROOT, "build", "site-src")
REPO = "https://github.com/abdullahkhan118/field-validator/blob/main/"


def slug(title: str) -> str:
    return re.sub(r"[^a-z0-9]+", "-", title.lower()).strip("-") or "page"


def anchor(heading: str) -> str:
    """The id MkDocs (Python-Markdown toc) gives a heading."""
    text = re.sub(r"[`*_]", "", heading).strip().lower()
    text = re.sub(r"[^\w\s-]", "", text)
    return re.sub(r"[\s]+", "-", text)


def main() -> None:
    text = open(os.path.join(ROOT, "README.md"), encoding="utf-8").read()
    # Relative links into the repository point at GitHub (the site only has the README's pages).
    text = re.sub(r"\]\((?!https?://|#)([^)]+)\)", lambda m: f"]({REPO}{m.group(1)})", text)
    parts = re.split(r"^## (.+)$", text, flags=re.MULTILINE)
    os.makedirs(OUT, exist_ok=True)
    pages = [("Home", "index.md", parts[0])]
    for title, body in zip(parts[1::2], parts[2::2]):
        pages.append((title.strip(), slug(title) + ".md", f"# {title.strip()}\n{body}"))
    # In-page links of the README (#anchor) may now point at another page: send them there.
    anchors = {}
    for _, name, body in pages:
        for heading in re.findall(r"^#{1,6} (.+)$", body, flags=re.MULTILINE):
            anchors.setdefault(anchor(heading), name)
    for _, name, body in pages:
        body = re.sub(
            r"\]\(#([^)]+)\)",
            lambda m: f"](#{m.group(1)})" if anchors.get(m.group(1), name) == name else f"]({anchors[m.group(1)]}#{m.group(1)})",
            body,
        )
        with open(os.path.join(OUT, name), "w", encoding="utf-8") as f:
            f.write(body.strip() + "\n")
    with open(os.path.join(OUT, "mkdocs.nav.yml"), "w", encoding="utf-8") as f:
        f.write("nav:\n" + "".join(f"  - \"{t}\": {n}\n" for t, n, _ in pages))
    print(f"wrote {len(pages)} pages to {os.path.relpath(OUT, ROOT)}")


if __name__ == "__main__":
    main()
