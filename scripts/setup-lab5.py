#!/usr/bin/env python3
"""Prepare Lab 5 credentials and writable, per-instance log directories."""
import importlib.util
from pathlib import Path
import secrets

ROOT = Path(__file__).resolve().parents[1]
source = importlib.util.spec_from_file_location("setup_lab4", ROOT / "scripts/setup-lab4.py")
setup = importlib.util.module_from_spec(source)
source.loader.exec_module(setup)


def main():
    setup.main()
    defaults = {
        "DB_WRITE_PASSWORD": secrets.token_urlsafe(32),
        "DB_READ_PASSWORD": secrets.token_urlsafe(32),
        "DB_REPLICATION_PASSWORD": secrets.token_urlsafe(32),
        "GRAFANA_PASSWORD": secrets.token_urlsafe(24),
        "READER1_PORT": "8081", "READER2_PORT": "8082", "MIRROR_PORT": "8083",
    }
    env = setup.read_env()
    missing = {key: value for key, value in defaults.items() if key not in env}
    if missing:
        setup.private_write(ROOT / ".env", (ROOT / ".env").read_text().rstrip() + "\n" +
                            "".join(f"{key}={value}\n" for key, value in missing.items()))
    env.update(missing)
    ports = [int(env.get(key, default)) for key, default in (
        ("APP_PORT", "8080"), ("READER1_PORT", "8081"),
        ("READER2_PORT", "8082"), ("MIRROR_PORT", "8083"))]
    if len(set(ports)) != 4 or any(not 1024 <= port <= 65535 for port in ports):
        raise SystemExit("APP_PORT, READER1_PORT, READER2_PORT, MIRROR_PORT must be distinct ports 1024–65535")
    for instance in ("app", "reader1", "reader2", "mirror-app"):
        directory = ROOT / "logs/lab5" / instance
        directory.mkdir(parents=True, exist_ok=True)
        directory.chmod(0o777)
    (ROOT / "build/lab5").mkdir(parents=True, exist_ok=True)
    print("Lab 5 готов. Секреты сохранены в .env; существующие значения сохранены.")
    print("Запуск: docker compose -f compose.lab5.yaml up -d --build --wait")


if __name__ == "__main__":
    main()
