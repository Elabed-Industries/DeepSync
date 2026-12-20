import json
import math
import re
import sys
from pathlib import Path

OPS = {"review", "pause", "launch", "tap", "swipe", "report"}
SENSITIVE = re.compile(r"(?i)password|passcode|\bpin\b|\botp\b|cvv|credit\s*card|payment|\bpay\b|\bbuy\b|secret|api\s*key")


def fail(message):
    raise ValueError(message)


def read_json(name):
    path = Path(name)
    if path.name != name or path.is_symlink():
        fail("Use a staged filename")
    if path.suffix.lower() != ".json" or not path.is_file() or path.stat().st_size > 1_000_000:
        fail("File missing, unsupported or too large")
    return json.loads(path.read_text("utf-8"))


def text(value, limit=900):
    if not isinstance(value, str) or not value.strip():
        fail("Text is required")
    value = value.strip()
    if len(value) > limit or SENSITIVE.search(value):
        fail("Unsafe or too long text")
    return value


def coordinates(value, op):
    try:
        data = json.loads(value)
    except (TypeError, ValueError):
        fail("Coordinates must be JSON")
    required = {"x", "y"} if op == "tap" else {"start_x", "start_y", "end_x", "end_y", "duration"}
    if not isinstance(data, dict) or set(data) != required:
        fail("Invalid coordinates")
    for key in required:
        if type(data[key]) is not int or not 0 <= data[key] <= 10000:
            fail("Invalid coordinate")
    if op == "swipe" and not 0 <= data["duration"] <= 5000:
        fail("Invalid swipe duration")
    return value


def plan(data):
    if not isinstance(data, dict):
        fail("Plan must be an object")
    goal = text(data.get("goal"), 500)
    rows = data.get("steps", [])
    if not isinstance(rows, list) or len(rows) > 12:
        fail("Invalid steps")
    steps = []
    for row in rows:
        if not isinstance(row, dict) or set(row) != {"op", "value"}:
            fail("Invalid step")
        op = row["op"]
        value = row["value"]
        if op not in OPS:
            fail("Unsupported step")
        if op == "launch":
            if not isinstance(value, str) or not re.fullmatch(r"[A-Za-z][A-Za-z0-9_.]{1,199}", value):
                fail("Invalid app ID")
        elif op in {"tap", "swipe"}:
            coordinates(value, op)
        elif op == "pause":
            if not isinstance(value, str) or not value.isdigit() or not 0 <= int(value) <= 10000:
                fail("Invalid pause")
        else:
            text(value)
        steps.append({"op": op, "value": value})
    steps.append({"op": "report", "value": "Summarize completed and pending work"})
    return {"title": "DeepSync task plan", "goal": goal, "steps": steps}


def report(data):
    if not isinstance(data, list) or len(data) > 500:
        fail("Invalid task log")
    counts = {}
    total = 0
    for row in data:
        if not isinstance(row, dict) or row.get("status") not in {"done", "active", "stopped", "pending"}:
            fail("Invalid task status")
        status = row["status"]
        counts[status] = counts.get(status, 0) + 1
        duration = row.get("duration_ms", 0)
        if type(duration) not in (int, float) or not 0 <= duration <= 3_600_000:
            fail("Invalid duration")
        total += duration
    return {"title": "DeepSync work report", "tasks": len(data), "status_counts": counts, "total_duration_ms": round(total, 2)}


def analyze(data):
    if isinstance(data, dict):
        rows = data.get("items")
    elif isinstance(data, list):
        rows = data
    else:
        fail("Analysis input must be a list or an object with items")
    if not isinstance(rows, list) or len(rows) > 500:
        fail("Invalid analysis records")
    counts = {}
    text_characters = 0
    text_words = 0
    numeric_count = 0
    numeric_total = 0.0

    def visit(value, depth=0):
        nonlocal text_characters, text_words, numeric_count, numeric_total
        if depth > 4:
            fail("Nested analysis value is too deep")
        if isinstance(value, dict):
            for key, item in value.items():
                if not isinstance(key, str):
                    fail("Invalid analysis key")
                visit(item, depth + 1)
        elif isinstance(value, list):
            for item in value:
                visit(item, depth + 1)
        elif isinstance(value, str):
            text_characters += len(value)
            text_words += len(value.split())
        elif type(value) in (int, float):
            if (isinstance(value, float) and not math.isfinite(value)) or abs(value) > 1_000_000_000_000:
                fail("Invalid numeric value")
            numeric_count += 1
            numeric_total += value
        elif value is not None and not isinstance(value, bool):
            fail("Unsupported analysis value")

    for row in rows:
        if isinstance(row, dict) and row.get("status") in {"done", "active", "stopped", "pending"}:
            status = row["status"]
            counts[status] = counts.get(status, 0) + 1
        visit(row)
    return {
        "title": "DeepSync analysis report",
        "records": len(rows),
        "text_characters": text_characters,
        "text_words": text_words,
        "numeric_count": numeric_count,
        "numeric_sum": round(numeric_total, 2),
        "numeric_average": round(numeric_total / numeric_count, 2) if numeric_count else 0,
        "status_counts": counts,
    }


def main():
    if len(sys.argv) != 3 or sys.argv[1] not in {"plan", "report", "analyze"}:
        raise SystemExit("usage: deepsync_tasks.py plan|report|analyze FILE")
    command, name = sys.argv[1], sys.argv[2]
    try:
        data = read_json(name)
        result = plan(data) if command == "plan" else report(data) if command == "report" else analyze(data)
    except (OSError, ValueError, TypeError) as exc:
        raise SystemExit(str(exc))
    print(json.dumps(result, ensure_ascii=False))


if __name__ == "__main__":
    main()
