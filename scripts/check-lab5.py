#!/usr/bin/env python3
"""Verify the real Lab 5 stack, including all API operations at both entry points."""
import argparse
import base64
from collections import Counter
import gzip
from html.parser import HTMLParser
import importlib.util
import json
from pathlib import Path
import secrets
import subprocess
import sys
import time
import urllib.error
import urllib.parse
import urllib.request

ROOT = Path(__file__).resolve().parents[1]
sys.path.insert(0, str(ROOT / "legacy"))
from modweave import Client

source = importlib.util.spec_from_file_location("lab4", ROOT / "scripts/check-lab4.py")
lab4 = importlib.util.module_from_spec(source)
source.loader.exec_module(lab4)
COMPOSE = ["docker", "compose", "-f", str(ROOT / "compose.lab5.yaml")]


def run(*args, input=None, check=True):
    result = subprocess.run(COMPOSE + list(args), input=input, text=True,
                            capture_output=True, cwd=ROOT)
    if check and result.returncode:
        raise RuntimeError(result.stderr.strip() or result.stdout.strip())
    return result


class Checks(lab4.Checks):
    def database(self, sql, replica=False, check=True):
        env = self.env
        return run("exec", "-T", "postgres-replica" if replica else "postgres",
                   "psql", "-XAt", "-v", "ON_ERROR_STOP=1", "-U", env["DB_USER"],
                   "-d", env["DB_NAME"], input=sql, check=check)

    def caught_up(self):
        lsn = self.database("SELECT pg_current_wal_lsn();").stdout.strip()
        deadline = time.monotonic() + 15
        while time.monotonic() < deadline:
            result = self.database(f"SELECT pg_last_wal_replay_lsn() >= '{lsn}'::pg_lsn;", replica=True)
            if result.stdout.strip() == "t":
                return
            time.sleep(0.1)
        raise AssertionError("Replica did not replay the primary WAL within 15 seconds")

    def internal_http(self, url, method="GET", data=None):
        args = ["exec", "-T", "app", "curl", "--max-time", "20", "-sS", "-D", "-", "-X", method]
        if data is not None:
            args += ["-H", "Content-Type: application/json", "--data", data]
        raw = run(*args, url).stdout
        headers, body = raw.split("\n\n", 1)
        status = int(headers.splitlines()[0].split()[1])
        return status, headers, body

    def headers_and_routes(self):
        for prefix in ("", "/mirror"):
            base = prefix + "/"
            _, home = self.request(base)
            assert f'<base href="{base}">'.encode() in home
            for page in ("legacy", "documentation"):
                _, body = self.request(base + page)
                assert f'<base href="{base}">'.encode() in body
            h, _ = self.request(prefix + "/reserved", 308)
            assert h["Location"] == prefix + "/reserved/"
            for path in ("/static/site.css", "/static/documentation.js", "/static/status.js", "/static/img/catalog.svg", "/docs/architecture/er.svg"):
                h, body = self.request(prefix + path)
                assert h["Server"] == "ModWeave"
                assert h["Cache-Control"] == "public, max-age=3600"
                assert body and h.get("Last-Modified") and h.get("ETag")
                conditional, _ = self.request(prefix + path, 304, headers={"If-None-Match": h["ETag"]})
                assert conditional["Cache-Control"] == "public, max-age=3600"
            for path in ("/", "/legacy", "/documentation", "/health", "/ready"):
                h, _ = self.request(prefix + path)
                assert h["Server"] == "ModWeave" and "no-store" in h["Cache-Control"]
            for path in ("/admin", "/admin/", "/management", "/status", "/status/data"):
                h, _ = self.request(prefix + path, 401)
                assert h["Server"] == "ModWeave" and "no-store" in h["Cache-Control"]
            for path in ("/management", "/status", "/status/data", "/admin/"):
                h, _ = self.request(prefix + path, auth=True)
                assert "no-store" in h["Cache-Control"]
            for path in ("/internal/prometheus", "/internal/health/readiness", "/api/v3/categories", "/missing"):
                h, _ = self.request(prefix + path, 404)
                assert h["Server"] == "ModWeave"
            for path in ("/api/v1/categories", "/api/v2/categories"):
                h, body = self.request(prefix + path)
                assert "no-store" in h["Cache-Control"] and "private" in h["Cache-Control"]
                if prefix:
                    assert h["X-ModWeave-Instance"] == "mirror-app"
                    representation = json.loads(body)
                    if isinstance(representation, dict):
                        assert all(urllib.parse.urlsplit(link["href"]).path.startswith("/mirror/api/")
                                   for link in representation.get("_links", {}).values())
            _, html = self.request(prefix + "/api/v2/docs")
            assert f"url: '{prefix}/api/v2/openapi.yaml'".encode() in html
            assert f'href="{prefix}/api/v2/swagger-ui/swagger-ui.css"'.encode() in html
            self.request(prefix + "/api/v2/swagger-ui/swagger-ui.css")
            self.request(prefix + "/api/v2/swagger-ui/swagger-ui-bundle.js")
            self.request(prefix + "/api/v2/openapi.yaml")
            self.request(prefix + "/legacy/openapi.json")
            for path in ("/static/site.css", "/static/img/catalog.svg", "/api/v2/docs"):
                h, body = self.request(prefix + path, headers={"Accept-Encoding": "gzip"})
                assert h["Content-Encoding"] == "gzip", path
                assert "Accept-Encoding" in h["Vary"]
                assert gzip.decompress(body)
            h, body = self.request(prefix + "/api/v2/categories", headers={
                "X-Forwarded-Prefix": "/spoof", "X-Forwarded-Host": "evil.invalid",
                "X-Forwarded-Proto": "https", "Forwarded": "host=evil.invalid;proto=https"})
            for link in json.loads(body).get("_links", {}).values():
                href = urllib.parse.urlsplit(link["href"])
                assert href.path.startswith(prefix + "/api/") and href.netloc != "evil.invalid"
        h, _ = self.request("/mirror", 308)
        assert h["Location"] == "/mirror/"

    def balance_and_roles(self):
        counts = Counter()
        for _ in range(80):
            h, _ = self.request("/api/v2/categories")
            counts[h["X-ModWeave-Instance"]] += 1
        assert set(counts) == {"app", "reader1", "reader2"}, counts
        assert abs(counts["app"] - 40) <= 2 and abs(counts["reader1"] - 20) <= 2 and abs(counts["reader2"] - 20) <= 2, counts
        for instance, port_key in (("reader1", "READER1_PORT"), ("reader2", "READER2_PORT"), ("mirror-app", "MIRROR_PORT")):
            url = f"http://{instance}:{self.env[port_key]}"
            for method in ("POST", "PUT", "PATCH", "DELETE"):
                status, headers, body = self.internal_http(url + "/api/v2/users", method, '{}')
                assert status == 405 and "read-only-instance" in body and "no-store" in headers
                self.count += 1
            status, _, body = self.internal_http(url + "/api/v2/files/00000000-0000-0000-0000-000000000000")
            assert status == 405 and "read-only-instance" in body
            self.count += 1
        role_error = self.database("\\set VERBOSITY verbose\nSET ROLE mw_reader; SET default_transaction_read_only=off; INSERT INTO modweave.categories(name) VALUES('forbidden');", check=False)
        assert role_error.returncode and "42501" in role_error.stderr, role_error.stderr
        replica_error = self.database("\\set VERBOSITY verbose\nINSERT INTO modweave.categories(name) VALUES('forbidden');", replica=True, check=False)
        assert replica_error.returncode and "25006" in replica_error.stderr, replica_error.stderr
        assert self.database("SELECT pg_is_in_recovery();", replica=True).stdout.strip() == "t"
        assert self.database("SELECT state FROM pg_stat_replication;").stdout.strip() == "streaming"
        print("OK DB role denies INSERT (42501); physical replica denies INSERT (25006)")
        return dict(counts)

    def replica_lag(self):
        tag = "lab5_lag_" + secrets.token_hex(5)
        password = secrets.token_urlsafe(16)
        client = Client(self.base_url + "/mirror")
        lag_ms = None
        try:
            client.call("registerUser", fields={"username": tag, "name": "Lag test", "email": tag + "@example.test", "password": password})
            self.database(f"UPDATE modweave.users SET is_admin=true WHERE username='{tag}';")
            client.call("login", fields={"username": tag, "password": password})
            self.caught_up()
            self.database("SELECT pg_wal_replay_pause();", replica=True)
            for _ in range(50):
                if self.database("SELECT pg_is_wal_replay_paused();", replica=True).stdout.strip() == "t":
                    break
                time.sleep(0.1)
            else:
                raise AssertionError("Replica did not pause")
            status, h, _ = client.call("createCategory", fields={"name": tag, "description": "replication demonstration " * 30})
            assert status == 201 and h["X-ModWeave-Instance"] == "app"
            self.request("/mirror/api/v2/categories/" + tag, 404)
            # Primary reads already see the successful mirror write.
            self.request("/api/v2/categories/" + tag)
            compressed, body = self.request("/api/v2/categories/" + tag, headers={"Accept-Encoding": "gzip"})
            assert compressed["Content-Encoding"] == "gzip" and json.loads(gzip.decompress(body))["name"] == tag
            started = time.monotonic()
            self.database("SELECT pg_wal_replay_resume();", replica=True)
            self.caught_up()
            h, body = self.request("/mirror/api/v2/categories/" + tag)
            lag_ms = round((time.monotonic() - started) * 1000, 2)
            assert h["X-ModWeave-Instance"] == "mirror-app" and json.loads(body)["name"] == tag
            client.call("deleteCategory", path={"categoryName": tag})
            print("OK mirror writes use primary; paused replica is stale; resume makes data visible")
        finally:
            self.database("SELECT pg_wal_replay_resume();", replica=True)
            self.database(f"DELETE FROM modweave.categories WHERE name='{tag}'; DELETE FROM modweave.users WHERE username='{tag}';")
            self.caught_up()
        return lag_ms

    def observability(self):
        self.request("/monitoring/", 302)
        h, body = self.request("/monitoring/login")
        assert b"Grafana" in body and "no-store" in h["Cache-Control"]
        class Assets(HTMLParser):
            paths = []
            def handle_starttag(self, tag, attrs):
                attrs = dict(attrs)
                path = attrs.get("src") if tag == "script" else attrs.get("href") if tag == "link" and attrs.get("rel") == "stylesheet" else None
                if path:
                    self.paths.append(urllib.parse.urljoin("/monitoring/", path))
        assets = Assets()
        assets.feed(body.decode())
        assert assets.paths, "Grafana HTML has no JavaScript or stylesheet assets"
        for path in assets.paths:
            self.request(path)
        credentials = self.env["SERVICE_USER"] + ":" + self.env["GRAFANA_PASSWORD"]
        auth = "Basic " + base64.b64encode(credentials.encode()).decode()
        grafana_headers = {"Authorization": auth}
        _, dashboard = self.request("/monitoring/api/dashboards/uid/modweave-lab5", headers=grafana_headers)
        assert len(json.loads(dashboard)["dashboard"]["panels"]) == 7
        deadline = time.monotonic() + 60
        while time.monotonic() < deadline:
            query = urllib.parse.quote('up{job="modweave"}', safe='')
            _, body = self.request("/monitoring/api/datasources/proxy/uid/prometheus/api/v1/query?query=" + query, headers=grafana_headers)
            metrics = json.loads(body)["data"]["result"]
            expected = {f"{name}:{self.env[key]}" for name, key in (
                ("app", "APP_PORT"), ("reader1", "READER1_PORT"), ("reader2", "READER2_PORT"), ("mirror-app", "MIRROR_PORT"))}
            if {m["metric"]["instance"] for m in metrics if m["value"][1] == "1"} == expected:
                break
            time.sleep(2)
        else:
            raise AssertionError("Prometheus does not scrape all four instances")
        panel_results = []
        for panel in json.loads(dashboard)["dashboard"]["panels"]:
            if panel["type"] == "logs":
                continue
            query = urllib.parse.quote(panel["targets"][0]["expr"], safe='')
            _, body = self.request("/monitoring/api/datasources/proxy/uid/prometheus/api/v1/query?query=" + query, headers=grafana_headers)
            result = json.loads(body)
            assert result["status"] == "success"
            assert len(result["data"]["result"]) == (3 if panel["id"] == 5 else 4), panel["title"]
            panel_results.append({"title": panel["title"], "result": result["data"]["result"]})
        deadline = time.monotonic() + 60
        while time.monotonic() < deadline:
            _, body = self.request("/monitoring/api/datasources/proxy/uid/loki/loki/api/v1/label/instance/values", headers=grafana_headers)
            if set(json.loads(body)["data"]) == {"app", "reader1", "reader2", "mirror-app"}:
                break
            time.sleep(2)
        else:
            raise AssertionError("Loki does not receive logs from all four instances")
        query = urllib.parse.quote('{application="modweave"} |= "httpRequest"', safe='')
        _, body = self.request("/monitoring/api/datasources/proxy/uid/loki/loki/api/v1/query_range?query=" + query + "&limit=1000", headers=grafana_headers)
        streams = json.loads(body)["data"]["result"]
        assert {s["stream"]["instance"] for s in streams} == {"app", "reader1", "reader2", "mirror-app"}
        (ROOT / "build/lab5/monitoring.json").write_text(json.dumps({
            "panels": panel_results,
            "log_instances": sorted({s["stream"]["instance"] for s in streams}),
            "grafana_assets": assets.paths,
        }, indent=2) + "\n")
        print("OK Grafana dashboard, Prometheus metrics and Loki request logs from all four instances")


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--base-url")
    args = parser.parse_args()
    env = lab4.environment()
    base = args.base_url or "http://localhost" + ("" if env["WEB_PORT"] == "80" else ":" + env["WEB_PORT"])
    checks = Checks(base, env)
    checks.headers_and_routes()
    counts = checks.balance_and_roles()
    lag_ms = checks.replica_lag()

    # Reuse the full lab4 scenario, proving all 39 operations work at both entry points.
    # Await actual WAL replay before mirror reads; separate lag checks above deliberately
    # avoid this synchronization and verify the documented eventual consistency.
    class VerifiedClient(Client):
        def call(self, operation_id, **kwargs):
            method, path, _, _ = self.operations[operation_id]
            mirror = self.base_url.endswith("/mirror")
            if mirror and method in ("GET", "HEAD"):
                checks.caught_up()
            result = super().call(operation_id, **kwargs)
            instance = result[1]["X-ModWeave-Instance"]
            if method not in ("GET", "HEAD") or path.startswith("/api/v2/files/"):
                assert instance == "app", (operation_id, instance)
            elif mirror:
                assert instance == "mirror-app", (operation_id, instance)
            else:
                assert instance in {"app", "reader1", "reader2"}, (operation_id, instance)
            return result

    lab4.Client = VerifiedClient
    for prefix in ("", "/mirror"):
        scenario = Checks(base + prefix, env)
        scenario.client_scenarios()
        checks.count += scenario.count
    checks.observability()
    for name in ("web", "mirror-web"):
        run("exec", "-T", name, "nginx", "-t")
    result = {"http_checks": checks.count, "read_distribution": counts,
              "replay_resume_visibility_ms": lag_ms, "api_operations_per_entry_point": 39,
              "instances": ["app", "reader1", "reader2", "mirror-app"]}
    path = ROOT / "build/lab5/acceptance.json"
    path.write_text(json.dumps(result, indent=2) + "\n")
    print(f"PASS: {checks.count} HTTP checks; results: {path}")


if __name__ == "__main__":
    main()
