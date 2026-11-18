#!/usr/bin/env python3
"""Load a nonempty catalogue through k6 and clean only generated fixtures."""
import importlib.util
import json
from pathlib import Path
import secrets
import subprocess

ROOT = Path(__file__).resolve().parents[1]
source = importlib.util.spec_from_file_location("checks", ROOT / "scripts/check-lab5.py")
checks = importlib.util.module_from_spec(source)
source.loader.exec_module(checks)


def main():
    env = checks.lab4.environment()
    base = "http://localhost" + ("" if env["WEB_PORT"] == "80" else ":" + env["WEB_PORT"])
    harness = checks.Checks(base, env)
    client = checks.Client(base)
    tag = "lab5_load_" + secrets.token_hex(5)
    password = secrets.token_urlsafe(16)
    categories = []
    try:
        client.call("registerUser", fields={"username": tag, "name": "Load fixture", "email": tag + "@example.test", "password": password})
        harness.database(f"UPDATE modweave.users SET is_admin=true WHERE username='{tag}';")
        client.call("login", fields={"username": tag, "password": password})
        for index in range(40):
            name = f"{tag}_{index:02d}"
            client.call("createCategory", fields={"name": name, "description": "ModWeave load fixture. " * 12})
            categories.append(name)
        harness.caught_up()
        result = subprocess.run(checks.COMPOSE + ["run", "--rm", "load"], cwd=ROOT)
        if result.returncode:
            raise SystemExit(result.returncode)
        metrics = json.loads((ROOT / "build/lab5/load-summary.json").read_text())["metrics"]
        counts = {name: metrics["reads_" + name]["count"] for name in ("app", "reader1", "reader2")}
        total = sum(counts.values())
        shares = {name: counts[name] / total for name in counts}
        assert abs(shares["app"] - 0.5) < 0.02 and all(abs(shares[name] - 0.25) < 0.02 for name in ("reader1", "reader2")), shares
        assert metrics["http_reqs"]["rate"] >= 100, "Throughput target was not met"
        info = {"fixture_categories": 40, "description_bytes": len(("ModWeave load fixture. " * 12).encode()),
                "read_distribution": counts, "read_shares": shares,
                "throughput_target_rps": 100, "distribution_tolerance_percentage_points": 2}
        (ROOT / "build/lab5/load-metadata.json").write_text(json.dumps(info, indent=2) + "\n")
        print("PASS: k6 thresholds, throughput >= 100 RPS, distribution 2:1:1 within 2 percentage points")
    finally:
        # API deletions invalidate shared caches; existing categories are never changed.
        try:
            client.call("login", fields={"username": tag, "password": password})
            for name in categories:
                client.call("deleteCategory", path={"categoryName": name})
        finally:
            harness.database(f"DELETE FROM modweave.users WHERE username='{tag}';")


if __name__ == "__main__":
    main()
