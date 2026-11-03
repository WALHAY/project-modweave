#!/usr/bin/env python3
"""Generate local credentials without printing them or replacing existing secrets."""
import base64
import json
import os
from pathlib import Path
import secrets
import subprocess

ROOT = Path(__file__).resolve().parents[1]


def read_env(path=ROOT / ".env"):
    values = {}
    for line in path.read_text().splitlines():
        if not line.strip() or line.lstrip().startswith("#") or "=" not in line:
            continue
        key, value = line.split("=", 1)
        value = value.strip()
        if len(value) >= 2 and value[0] == value[-1] and value[0] in "\"'":
            value = value[1:-1]
        values[key.strip()] = value
    return values


def private_write(path, content):
    path.parent.mkdir(parents=True, exist_ok=True)
    descriptor = os.open(path, os.O_WRONLY | os.O_CREAT | os.O_TRUNC, 0o600)
    os.chmod(path, 0o600)
    with os.fdopen(descriptor, "w") as handle:
        handle.write(content)


def main():
    env_path = ROOT / ".env"
    defaults = {
        "WEB_PORT": "8088", "APP_PORT": "8090",
        "DB_NAME": "modweave", "DB_USER": "modweave",
        "DB_PASSWORD": secrets.token_urlsafe(32),
        "S3_ACCESS_KEY": secrets.token_hex(16),
        "S3_SECRET_KEY": secrets.token_urlsafe(32),
        "JWT_SECRET": base64.b64encode(secrets.token_bytes(48)).decode(),
        "SERVICE_USER": "operator", "SERVICE_PASSWORD": secrets.token_urlsafe(24),
    }
    existing = env_path.read_text() if env_path.exists() else ""
    values = read_env(env_path) if env_path.exists() else {}
    missing = {key: value for key, value in defaults.items() if key not in values}
    if missing:
        private_write(env_path, existing.rstrip() + "\n" + "".join(f"{key}={value}\n" for key, value in missing.items()))
    values.update(missing)
    required = ["DB_PASSWORD", "S3_ACCESS_KEY", "S3_SECRET_KEY", "JWT_SECRET", "SERVICE_USER", "SERVICE_PASSWORD"]
    if any(not values.get(key) for key in required):
        raise SystemExit("Заполните секреты в .env: " + ", ".join(required))
    # Password goes through stdin, so it does not appear in process arguments.
    result = subprocess.run(
        ["openssl", "passwd", "-apr1", "-stdin"],
        input=values["SERVICE_PASSWORD"] + "\n", text=True, capture_output=True, check=True,
    )
    private_write(ROOT / "docker/nginx/.htpasswd", f'{values["SERVICE_USER"]}:{result.stdout.strip()}\n')
    config = {"identities": [{"name": "modweave", "credentials": [{
        "accessKey": values["S3_ACCESS_KEY"], "secretKey": values["S3_SECRET_KEY"],
    }], "actions": ["Admin", "Read", "Write", "List", "Tagging"]}]}
    private_write(ROOT / "docker/seaweedfs-local.json", json.dumps(config, indent=2) + "\n")
    print("Готово: .env, docker/nginx/.htpasswd, docker/seaweedfs-local.json (права 0600).")
    print("Запуск: docker compose up -d --build --wait")


if __name__ == "__main__":
    main()
