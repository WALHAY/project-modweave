#!/usr/bin/env python3
"""Acceptance tests for Lab 6; restores stopped services and removes only its fixtures."""
import argparse
import base64
from collections import Counter
from concurrent.futures import ThreadPoolExecutor
import importlib.util
import json
from pathlib import Path
import re
import secrets
import subprocess
import sys
import tempfile
import time
import urllib.error
import urllib.parse
import urllib.request

ROOT = Path(__file__).resolve().parents[1]
sys.path.insert(0, str(ROOT / "legacy"))
from modweave import Client

spec = importlib.util.spec_from_file_location("lab4", ROOT / "scripts/check-lab4.py")
lab4 = importlib.util.module_from_spec(spec)
spec.loader.exec_module(lab4)
COMPOSE = ["docker", "compose", "-f", str(ROOT / "compose.lab6.yaml")]
SERVICES = ("identity", "catalog", "community")
INSTANCES = {f"{service}-{instance}" for service in SERVICES for instance in ("1", "2", "3", "mirror")}


def run(*args, input=None, check=True):
    result = subprocess.run(COMPOSE + list(args), input=input, text=True, capture_output=True, cwd=ROOT)
    if check and result.returncode:
        raise RuntimeError(result.stderr.strip() or result.stdout.strip())
    return result


def owner(path):
    resource = path.split("/")[3]
    return "identity" if resource in ("users", "auth") else "community" if resource in ("comments", "collections") else "catalog"


class Checks(lab4.Checks):
    def database(self, sql, replica=False, check=True):
        return run("exec", "-T", "postgres-replica" if replica else "postgres", "psql", "-XAt",
                   "-v", "ON_ERROR_STOP=1", "-U", self.env["DB_USER"], "-d", self.env["DB_NAME"], input=sql, check=check)

    def caught_up(self):
        lsn = self.database("SELECT pg_current_wal_lsn();").stdout.strip()
        deadline = time.monotonic() + 20
        while time.monotonic() < deadline:
            if self.database(f"SELECT pg_last_wal_replay_lsn() >= '{lsn}'::pg_lsn;", replica=True).stdout.strip() == "t":
                return
            time.sleep(0.1)
        raise AssertionError("Replica did not catch up")

    def raw(self, path, method="GET", body=None, headers=None, expected=200):
        request = urllib.request.Request(self.base_url + path, data=body, headers=headers or {}, method=method)
        try:
            response = self.opener.open(request, timeout=20)
        except urllib.error.HTTPError as error:
            response = error
        with response:
            data = response.read()
            assert response.status == expected, (path, response.status, data.decode(errors="replace"))
            self.count += 1
            return response.headers, data

    def internal(self, service, path, method="GET"):
        suffix = service.rsplit("-", 1)[1]
        port = self.env[{"1": "APP_PORT", "2": "READER1_PORT", "3": "READER2_PORT", "mirror": "MIRROR_PORT"}[suffix]]
        result = run("exec", "-T", "identity-1", "curl", "--max-time", "15", "-sS", "-o", "/dev/null", "-w", "%{http_code}", "-X", method, f"http://{service}:{port}{path}")
        return int(result.stdout)

    def balance_and_roles(self):
        distributions = {}
        for service, resource in zip(SERVICES, ("users?page=0&size=20", "categories", "collections/00000000-0000-0000-0000-000000000000")):
            counts = Counter()
            for _ in range(80):
                h, _ = self.raw("/api/v2/" + resource, expected=404 if service == "community" else 200)
                counts[h["X-ModWeave-Instance"]] += 1
            assert set(counts) == {f"{service}-{n}" for n in (1, 2, 3)}, counts
            assert all(abs(counts[f"{service}-{n}"] - expected) <= 3 for n, expected in ((1, 40), (2, 20), (3, 20))), counts
            distributions[service] = dict(counts)
            for suffix in ("2", "3", "mirror"):
                for method in ("POST", "PUT", "PATCH", "DELETE"):
                    assert self.internal(f"{service}-{suffix}", "/api/v2/users", method) == 405
                    self.count += 1
            assert self.internal(f"{service}-1", f"/internal/v2/{service}/ready") == 401
            self.count += 1
            forbidden = {"identity": "mods", "catalog": "users", "community": "users"}[service]
            for role in ("writer", "reader"):
                error = self.database(f"\\set VERBOSITY verbose\nSET ROLE mw_{service}_{role}; SELECT * FROM modweave.{forbidden} LIMIT 1;", check=False)
                assert error.returncode and "42501" in error.stderr, error.stderr
            table = {"identity": "users", "catalog": "categories", "community": "collections"}[service]
            error = self.database(f"\\set VERBOSITY verbose\nSET ROLE mw_{service}_reader; SET default_transaction_read_only=off; DELETE FROM modweave.{table} WHERE false;", check=False)
            assert error.returncode and "42501" in error.stderr, error.stderr
        assert self.internal("catalog-2", "/api/v2/files/00000000-0000-0000-0000-000000000000") == 405
        error = self.database("\\set VERBOSITY verbose\nDELETE FROM modweave.users WHERE false;", replica=True, check=False)
        assert error.returncode and "25006" in error.stderr
        assert self.database("SELECT pg_is_in_recovery();", replica=True).stdout.strip() == "t"
        assert self.database("SELECT state FROM pg_stat_replication;").stdout.strip() == "streaming"
        print("OK three services: weighted reads, writer-only mutations, isolated DB roles and physical replica")
        return distributions

    def replica_lag(self):
        tag = "lab6_lag_" + secrets.token_hex(5)
        password = secrets.token_urlsafe(16)
        client = Client(self.base_url + "/mirror")
        try:
            client.call("registerUser", fields={"username": tag, "name": tag, "email": tag + "@example.test", "password": password})
            self.database(f"UPDATE modweave.users SET is_admin=true WHERE username='{tag}';")
            client.call("login", fields={"username": tag, "password": password})
            self.caught_up()
            self.database("SELECT pg_wal_replay_pause();", replica=True)
            for _ in range(100):
                if self.database("SELECT pg_is_wal_replay_paused();", replica=True).stdout.strip() == "t":
                    break
                time.sleep(0.1)
            else:
                raise AssertionError("Replica not paused")
            status, h, _ = client.call("createCategory", fields={"name": tag, "description": "replication test"})
            assert status == 201 and h["X-ModWeave-Instance"] == "catalog-1"
            self.request("/api/v2/categories/" + tag)
            self.request("/mirror/api/v2/categories/" + tag, 404)
            started = time.monotonic()
            self.database("SELECT pg_wal_replay_resume();", replica=True)
            self.caught_up()
            self.request("/mirror/api/v2/categories/" + tag)
            elapsed = round((time.monotonic() - started) * 1000, 2)
            client.call("deleteCategory", path={"categoryName": tag})
            return elapsed
        finally:
            self.database("SELECT pg_wal_replay_resume();", replica=True)
            self.database(f"DELETE FROM modweave.categories WHERE name='{tag}'; DELETE FROM modweave.users WHERE username='{tag}';")
            self.caught_up()

    def resilience(self):
        tag = "lab6_" + secrets.token_hex(6)
        password = secrets.token_urlsafe(16)
        client = Client(self.base_url)
        game_id = None
        identity = [f"identity-{n}" for n in (1, 2, 3)]
        try:
            client.call("registerUser", fields={"username": tag, "name": tag, "email": tag + "@example.test", "password": password})
            self.database(f"UPDATE modweave.users SET is_admin=true WHERE username='{tag}';")
            client.call("login", fields={"username": tag, "password": password})
            with tempfile.TemporaryDirectory(prefix="modweave-lab6-") as tmp:
                image = Path(tmp) / "cover.png"
                image.write_bytes(base64.b64decode("iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAQAAAC1HAwCAAAAC0lEQVR42mP8/x8AAwMCAO+aQ1cAAAAASUVORK5CYII="))
                archive = Path(tmp) / "mod.zip"
                archive.write_bytes(b"lab6 fixture")
                game_id = client.call("createGame", fields={"name": tag, "image": image})[2]["id"]
                mod = client.call("createMod", fields={"name": tag, "gameId": game_id, "image": image, "versionName": "1.0", "files": [archive]})[2]
                mod_id = mod["id"]
            headers = {"Authorization": "Bearer " + client.access_token, "Content-Type": "application/x-www-form-urlencoded"}
            results = {}
            trace_id = request_id = None
            for resource, values in (("comments", {"modId": mod_id, "content": "Idempotent comment"}), ("collections", {"name": tag})):
                body = urllib.parse.urlencode(values).encode()
                query_field = "content" if resource == "comments" else "description"
                query_values = {"modId": mod_id} if resource == "comments" else {"name": tag + "_query"}
                query_body = urllib.parse.urlencode(query_values).encode()
                key = secrets.token_hex(16)
                sent_id = secrets.token_hex(16)
                idem_headers = {**headers, "Idempotency-Key": key, "X-Request-Id": sent_id}
                h1, b1 = self.raw("/api/v2/" + resource, "POST", body, idem_headers, 201)
                h2, b2 = self.raw("/api/v2/" + resource, "POST", body, idem_headers, 201)
                assert b1 == b2 and h1["Location"] == h2["Location"]
                assert h1["Idempotency-Replayed"] == "false" and h2["Idempotency-Replayed"] == "true"
                assert h1["X-Trace-Id"] != h2["X-Trace-Id"]
                self.raw("/api/v2/" + resource, "POST", body + b"&name=changed&content=changed", idem_headers, 409)
                self.raw("/api/v2/" + resource, "POST", body, {**idem_headers, "Content-Type": "application/json"}, 415)
                query_headers = {**headers, "Idempotency-Key": secrets.token_hex(16)}
                query_path = f"/api/v2/{resource}?{query_field}=original"
                _, original = self.raw(query_path, "POST", query_body, query_headers, 201)
                replay_headers, replay = self.raw(query_path, "POST", query_body, query_headers, 201)
                assert replay_headers["Idempotency-Replayed"] == "true" and replay == original
                assert json.loads(original)[query_field] == "original"
                self.raw(f"/api/v2/{resource}?{query_field}=changed", "POST", query_body, query_headers, 409)
                self.raw(
                    f"/api/v2/{resource}?{query_field}=%ZZ", "POST", query_body,
                    {**headers, "Idempotency-Key": secrets.token_hex(16)}, 400,
                )
                concurrent_headers = {**headers, "Idempotency-Key": secrets.token_hex(16)}
                concurrent_body = urllib.parse.urlencode({"name": tag + "_concurrent"}).encode() if resource == "collections" else body
                with ThreadPoolExecutor(max_workers=2) as pool:
                    pair = list(pool.map(lambda _: self.raw("/api/v2/" + resource, "POST", concurrent_body, concurrent_headers, 201), range(2)))
                assert pair[0][1] == pair[1][1]
                assert {p[0]["Idempotency-Replayed"] for p in pair} == {"true", "false"}
                count = self.database(f"SELECT count(*) FROM modweave.{resource} WHERE {'user_id' if resource == 'comments' else 'owner'}='{tag}';").stdout.strip()
                assert count == "3", count
                results[resource] = {
                    "same_response": True,
                    "concurrent_single_mutation": True,
                    "records": int(count),
                    "conflict_status": 409,
                    "query_conflict_status": 409,
                    "unsupported_media_status": 415,
                    "malformed_form_status": 400,
                }
                if resource == "comments":
                    trace_id, request_id = h1["X-Trace-Id"], sent_id
            self.raw("/api/v2/collections", "POST", b"name=x", {**headers, "Idempotency-Key": "invalid key"}, 400)
            outage_start = int(time.time())
            run("stop", *identity)
            started = time.monotonic()
            h, body = self.raw("/api/v2/collections", "POST", urllib.parse.urlencode({"name": tag + "_outage"}).encode(), headers, 503)
            elapsed = round(time.monotonic() - started, 3)
            assert elapsed < 10 and json.loads(body)["status"] == 503 and h["Retry-After"] == "1"
            outage_request = h["X-Request-Id"]
            self.request("/api/v2/categories")
            self.request("/ready", 503)
            assert self.database(f"SELECT count(*) FROM modweave.collections WHERE name='{tag}_outage';").stdout.strip() == "0"
            # Leave identity stopped across two scrape intervals so the availability timeline records the outage.
            time.sleep(11)
            run("up", "-d", "--wait", *identity)
            self.raw("/api/v2/collections", "POST", urllib.parse.urlencode({"name": tag + "_outage"}).encode(), headers, 201)
            self.request("/ready")
            retry_lines = [line for line in (ROOT / "logs/lab6/community-1/spring.log").read_text().splitlines() if "serviceRetry service=identity" in line and f"requestId={outage_request}" in line]
            assert len(retry_lines) == 3, retry_lines
            results["outage"] = {"status": 503, "duration_seconds": elapsed, "retry_attempts": len(retry_lines), "guest_catalog_available": True, "no_mutation": True, "recovered": True}
            print("OK idempotency including concurrency; identity outage gives bounded 503 and recovery")
            return results, trace_id, request_id, outage_start
        finally:
            run("up", "-d", "--wait", *identity)
            if game_id:
                self.database(f"DELETE FROM modweave.games WHERE id='{game_id}';")
            self.database(f"DELETE FROM modweave.idempotency_requests WHERE scope LIKE '{tag}:%'; DELETE FROM modweave.users WHERE username='{tag}';")
            self.caught_up()

    def observability(self, trace_id, request_id, outage_start):
        auth = "Basic " + base64.b64encode((self.env["SERVICE_USER"] + ":" + self.env["GRAFANA_PASSWORD"]).encode()).decode()
        headers = {"Authorization": auth}
        prefix = "/monitoring/api/datasources/proxy/uid/"
        self.request("/monitoring/login")
        _, body = self.request("/monitoring/api/dashboards/uid/modweave-lab6", headers=headers)
        panels = json.loads(body)["dashboard"]["panels"]
        assert len(panels) == 8 and panels[0]["type"] == "state-timeline"
        deadline = time.monotonic() + 60
        while True:
            query = urllib.parse.quote('up{job="modweave-services"}', safe="")
            _, body = self.request(prefix + "prometheus/api/v1/query?query=" + query, headers=headers)
            up = json.loads(body)["data"]["result"]
            if len(up) == 12 and all(v["value"][1] == "1" for v in up):
                break
            if time.monotonic() >= deadline:
                raise AssertionError("Prometheus did not observe recovery of all twelve instances")
            time.sleep(2)
        query = urllib.parse.urlencode({
            "query": 'up{job="modweave-services",service="identity",deployment="primary"}',
            "start": outage_start - 10,
            "end": time.time(),
            "step": "1s",
        })
        _, body = self.request(prefix + "prometheus/api/v1/query_range?" + query, headers=headers)
        history = json.loads(body)["data"]["result"]
        names = {item["metric"]["instance"].split(":")[0] for item in history}
        assert names == {"identity-1", "identity-2", "identity-3"}, names
        for item in history:
            values = [value for _, value in item["values"]]
            assert values[0] == values[-1] == "1" and "0" in values, item
        history_path = ROOT / "build/lab6/availability-history.json"
        history_path.write_text(json.dumps({"identity_primary_history": history}, indent=2) + "\n")
        metrics = []
        for panel in panels:
            if panel["datasource"]["uid"] != "prometheus":
                continue
            query = urllib.parse.quote(panel["targets"][0]["expr"], safe="")
            _, body = self.request(prefix + "prometheus/api/v1/query?query=" + query, headers=headers)
            value = json.loads(body)
            assert value["status"] == "success" and value["data"]["result"], panel["title"]
            if panel["id"] == 1:
                assert len(value["data"]["result"]) == 12 and all(v["value"][1] == "1" for v in value["data"]["result"])
            metrics.append({"title": panel["title"], "result": value["data"]["result"]})
        _, body = self.request(prefix + "loki/loki/api/v1/label/instance/values", headers=headers)
        assert set(json.loads(body)["data"]) == INSTANCES
        query = urllib.parse.quote('{application="modweave"} |= "requestId=' + request_id + '"', safe="")
        _, body = self.request(prefix + "loki/loki/api/v1/query_range?query=" + query + "&limit=1000", headers=headers)
        logs = json.loads(body)["data"]["result"]
        assert {s["stream"]["service"] for s in logs} == set(SERVICES), logs
        deadline = time.monotonic() + 45
        while True:
            try:
                _, body = self.request(prefix + "tempo/api/traces/" + trace_id, headers=headers)
                break
            except AssertionError:
                if time.monotonic() >= deadline:
                    raise
                time.sleep(2)
        trace = json.loads(body)
        resources = trace.get("batches", trace.get("resourceSpans", []))
        service_names = {a["value"]["stringValue"] for batch in resources for a in batch["resource"]["attributes"] if a["key"] == "service.name"}
        assert service_names == set(SERVICES), service_names
        spans = [span for batch in resources for scope in batch.get("scopeSpans", batch.get("instrumentationLibrarySpans", [])) for span in scope["spans"]]
        servers = [span for span in spans if span.get("kind") in (2, "SPAN_KIND_SERVER")]
        assert servers and all(any(a["key"] == "modweave.request_id" and a["value"].get("stringValue") == request_id for a in span.get("attributes", [])) for span in servers), servers
        query = urllib.parse.quote('{resource.service.name =~ "identity|catalog|community"}', safe="")
        _, body = self.request(prefix + "tempo/api/search?q=" + query, headers=headers)
        assert json.loads(body)["traces"]
        target = panels[-1]["targets"][0]
        _, body = self.raw("/monitoring/api/ds/query", "POST", json.dumps({"queries": [{**target, "datasource": {"uid": "tempo", "type": "tempo"}, "intervalMs": 1000, "maxDataPoints": 100}], "from": str(int((time.time()-900)*1000)), "to": str(int(time.time()*1000))}).encode(), {**headers, "Content-Type": "application/json"})
        frames = json.loads(body)["results"]["A"]
        assert frames.get("frames") and not frames.get("error"), frames
        result = {"metrics": metrics, "log_instances": sorted(INSTANCES), "trace_id": trace_id, "request_id": request_id, "trace_services": sorted(service_names), "span_count": len(spans), "trace_table_frames": len(frames["frames"])}
        (ROOT / "build/lab6/trace.json").write_text(json.dumps(trace, indent=2) + "\n")
        print("OK Grafana timeline/metrics, Loki correlation and one distributed trace through all three services")
        return result

    def independent_redeployment(self):
        service = "community-3"
        gateway_id = run("ps", "-q", "web").stdout.strip()
        previous_id = run("ps", "-q", service).stdout.strip()
        assert gateway_id and previous_id
        run("up", "-d", "--no-deps", "--force-recreate", "--wait", service)
        assert run("ps", "-q", service).stdout.strip() not in ("", previous_id)
        assert run("ps", "-q", "web").stdout.strip() == gateway_id
        path = "/api/v2/collections/00000000-0000-0000-0000-000000000000"
        instances = Counter()
        deadline = time.monotonic() + 20
        while True:
            for _ in range(40):
                headers, _ = self.raw(path, expected=404)
                instances[headers["X-ModWeave-Instance"]] += 1
            if set(instances) == {"community-1", "community-2", "community-3"}:
                break
            assert time.monotonic() < deadline, instances
            time.sleep(1)
        self.request("/ready")
        result = {
            "recreated_service": service,
            "gateway_unchanged": True,
            "read_instances": dict(instances),
            "ready_status": 200,
        }
        (ROOT / "build/lab6/redeployment.json").write_text(json.dumps(result, indent=2) + "\n")
        print("OK Community instance recreated independently and returned to rotation")


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--base-url")
    parser.add_argument("--api-only", action="store_true")
    args = parser.parse_args()
    env = lab4.environment()
    base = args.base_url or "http://localhost" + ("" if env["WEB_PORT"] == "80" else ":" + env["WEB_PORT"])
    checks = Checks(base, env)
    checks.routes()
    checks.admin_login()

    class VerifiedClient(Client):
        def call(self, operation_id, **kwargs):
            method, path, _, _ = self.operations[operation_id]
            mirror = self.base_url.endswith("/mirror")
            if mirror and method in ("GET", "HEAD"):
                checks.caught_up()
            result = super().call(operation_id, **kwargs)
            service = owner(path)
            instance = result[1]["X-ModWeave-Instance"]
            expected = {service + "-1"} if method not in ("GET", "HEAD") or path.startswith("/api/v2/files/") else {service + "-mirror"} if mirror else {f"{service}-{n}" for n in (1, 2, 3)}
            assert instance in expected, (operation_id, instance, expected)
            return result

    lab4.Client = VerifiedClient
    for prefix in ("", "/mirror"):
        scenario = Checks(base + prefix, env)
        scenario.client_scenarios()
        checks.count += scenario.count
    if args.api_only:
        print(f"PASS: all 39 operations at both entry points; {checks.count} checks")
        return
    distributions = checks.balance_and_roles()
    lag_ms = checks.replica_lag()
    resilience, trace_id, request_id, outage_start = checks.resilience()
    monitoring = checks.observability(trace_id, request_id, outage_start)
    checks.independent_redeployment()
    for name in ("web", "mirror-web"):
        run("exec", "-T", name, "nginx", "-t")
    result = {"http_checks": checks.count, "api_operations_per_entry_point": 39, "read_distribution": distributions, "replica_resume_visibility_ms": lag_ms, "resilience": resilience, "monitoring": monitoring}
    destination = ROOT / "build/lab6/acceptance.json"
    destination.write_text(json.dumps(result, indent=2) + "\n")
    print(f"PASS: {checks.count} checks; results: {destination}")


if __name__ == "__main__":
    main()
