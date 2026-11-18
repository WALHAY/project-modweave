#!/usr/bin/env python3
"""Prepare service credentials without changing saved Lab 5 credentials."""
import importlib.util
from pathlib import Path
import secrets

ROOT = Path(__file__).resolve().parents[1]
source = importlib.util.spec_from_file_location("lab5", ROOT / "scripts/setup-lab5.py")
lab5 = importlib.util.module_from_spec(source)
source.loader.exec_module(lab5)


def main():
    lab5.main()
    defaults = {
        "SERVICE_AUTH_TOKEN": secrets.token_urlsafe(48),
        **{name + "_DB_PASSWORD": secrets.token_urlsafe(32) for name in ("IDENTITY", "CATALOG", "COMMUNITY")},
    }
    values = lab5.setup.read_env()
    missing = {key: value for key, value in defaults.items() if key not in values}
    if missing:
        content = (ROOT / ".env").read_text().rstrip() + "\n" + "".join(
            f"{key}={value}\n" for key, value in missing.items()
        )
        lab5.setup.private_write(ROOT / ".env", content)
    for service in ("identity", "catalog", "community"):
        for instance in ("1", "2", "3", "mirror"):
            path = ROOT / "logs/lab6" / (service + "-" + instance)
            path.mkdir(parents=True, exist_ok=True)
            path.chmod(0o777)
    (ROOT / "build/lab6").mkdir(parents=True, exist_ok=True)
    print("Lab 6 готов. Запуск: docker compose -f compose.lab6.yaml up -d --build --wait")


if __name__ == "__main__":
    main()
