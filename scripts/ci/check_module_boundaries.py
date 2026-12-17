#!/usr/bin/env python3
"""RM3-111: guard module boundaries and optional-runtime isolation.

The core modules must stay buildable without the app shell or the optional
execution runtimes (terminal / mediagen). Local project dependencies also must
be declared in settings.gradle.kts so a stale include cannot silently fall back
to an accidental project path.
"""
from __future__ import annotations

import argparse
import re
import sys
from pathlib import Path

INCLUDE_RE = re.compile(r'include\("(:[A-Za-z0-9:_-]+)"\)')
PROJECT_DEP_RE = re.compile(r'project\("(:[A-Za-z0-9:_-]+)"\)')
CORE_MODULES = {
    ":ai", ":common", ":search", ":speech", ":document", ":web", ":ui",
    ":material3", ":oauth", ":telemetry", ":workspace", ":terminal",
}
OPTIONAL_RUNTIMES = {":terminal", ":mediagen"}


def strip_line_comments(text: str) -> str:
    return "\n".join(line.split("//", 1)[0] for line in text.splitlines())


def parse_modules(repo: Path) -> set[str]:
    settings = (repo / "settings.gradle.kts").read_text(encoding="utf-8")
    return set(INCLUDE_RE.findall(strip_line_comments(settings)))


def module_dependencies(repo: Path, module: str) -> set[str]:
    build = repo / module.lstrip(":") / "build.gradle.kts"
    if not build.is_file():
        return set()
    return set(PROJECT_DEP_RE.findall(strip_line_comments(build.read_text(encoding="utf-8"))))


def check(repo: Path) -> list[str]:
    errors: list[str] = []
    modules = parse_modules(repo)
    required = {":app", ":ai", ":common"}
    for missing in sorted(required - modules):
        errors.append(f"settings.gradle.kts must include {missing}")
    for module in sorted(modules):
        deps = module_dependencies(repo, module)
        for dep in sorted(deps):
            if dep not in modules:
                errors.append(f"{module} depends on undeclared module {dep}")
        if module != ":app" and ":app" in deps:
            errors.append(f"{module} must not depend on :app")
        if module in CORE_MODULES:
            for optional in sorted(deps & OPTIONAL_RUNTIMES):
                errors.append(f"core module {module} must not depend on optional runtime {optional}")
        if module == ":common":
            for dep in sorted(deps):
                errors.append(f":common must remain dependency-free of local modules (found {dep})")
    return errors


def main() -> int:
    parser = argparse.ArgumentParser()
    parser.add_argument("--repo", default=str(Path(__file__).resolve().parents[2]))
    args = parser.parse_args()
    errors = check(Path(args.repo))
    if errors:
        for error in errors:
            print(f"FAIL: {error}", file=sys.stderr)
        return 1
    print("module boundaries OK")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
