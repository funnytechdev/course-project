"""Upload rules must be the same everywhere: .env.example (the single source that compose
passes to both services), the contract, the backend fallback and the frontend fallback.

Run inside the official Python image from the repository root (no host Python):
    MSYS_NO_PATHCONV=1 docker run --rm -v "$(pwd -W 2>/dev/null || pwd)":/repo:ro -w /repo \\
        python:3.15.2-slim-trixie python -I checks/lesson-03/config_check.py
"""
import json
import re
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
UNITS = {"B": 1, "KB": 1024, "MB": 1024 * 1024}
problems = []


def read(path):
    return (ROOT / path).read_text(encoding="utf-8")


def env_value(text, name):
    match = re.search(rf"^{name}=(.*)$", text, re.MULTILINE)
    if not match:
        problems.append(f".env.example: {name} is missing")
        return None
    return match.group(1).strip()


def data_size(raw):
    match = re.fullmatch(r"([0-9]+)\s*(B|KB|MB)?", raw.strip())
    if not match:
        problems.append(f"cannot read data size {raw!r}")
        return None
    return int(match.group(1)) * UNITS[match.group(2) or "B"]


env = read(".env.example")
env_bytes = env_value(env, "RESUME_MAX_BYTES")
env_formats = env_value(env, "RESUME_FORMATS")

contract = json.loads(read("contracts/public.openapi.json"))
create = contract["paths"]["/api/v1/analyses"]["post"]
contract_bytes = create["x-max-file-bytes"]

props = read("backend/src/main/resources/application.properties")
fallback = re.search(r"^cvmatch\.upload\.max-file-size=\$\{RESUME_MAX_BYTES:([^}]+)\}$", props, re.MULTILINE)
if not fallback:
    problems.append("application.properties: max-file-size must read ${RESUME_MAX_BYTES:<fallback>}")
backend_bytes = data_size(fallback.group(1)) if fallback else None

frontend = read("frontend/src/config.ts")
fe_bytes = re.search(r"DEFAULT_RESUME_MAX_BYTES = ([0-9]+);", frontend)
fe_formats = re.search(r"DEFAULT_RESUME_FORMATS = \[([^\]]*)\];", frontend)

compose = read("compose.yaml")
for needle in (
    "RESUME_MAX_BYTES: ${RESUME_MAX_BYTES:?",
    "VITE_RESUME_MAX_BYTES: ${RESUME_MAX_BYTES:?",
    "VITE_RESUME_FORMATS: ${RESUME_FORMATS:?",
):
    if needle not in compose:
        problems.append(f"compose.yaml: expected `{needle}...`")

values = {
    ".env.example RESUME_MAX_BYTES": int(env_bytes) if env_bytes and env_bytes.isdigit() else env_bytes,
    "contract x-max-file-bytes": contract_bytes,
    "backend fallback": backend_bytes,
    "frontend fallback": int(fe_bytes.group(1)) if fe_bytes else None,
}
if len(set(values.values())) != 1:
    problems.append("resume size limit differs: " + ", ".join(f"{k}={v}" for k, v in values.items()))

formats_env = [f.strip().lower() for f in (env_formats or "").split(",") if f.strip()]
formats_fe = re.findall(r"'([^']+)'", fe_formats.group(1)) if fe_formats else []
if formats_env != formats_fe:
    problems.append(f"resume formats differ: .env.example={formats_env}, frontend fallback={formats_fe}")
if formats_env != [".txt"]:
    # The backend accepts plain UTF-8 text only (decided by content); .txt is its file form.
    problems.append(f"RESUME_FORMATS must be .txt to match the backend, got {formats_env}")
if "plain UTF-8 text" not in create["requestBody"]["content"]["multipart/form-data"]["schema"]["properties"]["resume_file"]["description"]:
    problems.append("contract: resume_file is no longer described as plain UTF-8 text")

if problems:
    for problem in problems:
        print(f"config check: FAIL: {problem}")
    sys.exit(1)
print(f"config check: PASS (resume <= {contract_bytes} bytes, formats {','.join(formats_env)} everywhere)")
