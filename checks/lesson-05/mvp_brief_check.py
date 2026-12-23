#!/usr/bin/env python3
"""Check the minimum handoff contract for the lesson-05 brief.

The markers mirror the visible practice criteria.  They are a quick guard against
an empty document; a PASS still requires a human reading of fact, hypothesis,
scope, and safety.
"""
from pathlib import Path
import sys

REQUIRED = (
    "# [MVP-01]",
    "## Пользователь и задача пользователя",
    "## Входит в MVP",
    "## Не входит в MVP",
    "## Критерий готовности",
    "edu-ds-score:1.0.0",
    "502",
    "dependency_failed",
    "## Место чтения события",
    "стандартном выводе backend",
    "correlation_id",
    "## Основание и режим",
    "## Сравнение способов",
    "## Передача в 06",
    "помощник по разбору сохранённых сравнений",
    "## Вычитка brief",
)

def main() -> int:
    path = Path(sys.argv[1]) if len(sys.argv) > 1 else Path("product/mvp-brief.md")
    try:
        text = path.read_text(encoding="utf-8")
    except OSError as error:
        print(f"cannot read {path}: {error}")
        return 1
    missing = [marker for marker in REQUIRED if marker not in text]
    if missing:
        print("missing markers:", ", ".join(missing))
        return 1
    print(f"MVP brief OK: {path}")
    return 0

if __name__ == "__main__":
    raise SystemExit(main())
