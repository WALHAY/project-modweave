#!/usr/bin/env python3
"""One-command acceptance checks against the real Compose deployment."""
import argparse
import base64
import http.cookiejar
import importlib.util
import json
from pathlib import Path
import re
import secrets
import subprocess
import sys
import tempfile
import urllib.error
import urllib.parse
import urllib.request

ROOT = Path(__file__).resolve().parents[1]
sys.path.insert(0, str(ROOT / "legacy"))
from modweave import ApiError, Client  # noqa: E402


def environment():
    source = importlib.util.spec_from_file_location("setup_lab4", ROOT / "scripts/setup-lab4.py")
    module = importlib.util.module_from_spec(source)
    source.loader.exec_module(module)
    return module.read_env()


class NoRedirect(urllib.request.HTTPRedirectHandler):
    def redirect_request(self, request, fp, code, message, headers, url):
        return None


class Checks:
    def __init__(self, base_url, env):
        self.base_url = base_url.rstrip("/")
        self.env = env
        self.count = 0
        credentials = env["SERVICE_USER"] + ":" + env["SERVICE_PASSWORD"]
        self.auth = "Basic " + base64.b64encode(credentials.encode()).decode()
        self.opener = urllib.request.build_opener(NoRedirect())

    def request(self, path, expected=200, *, auth=False, headers=None):
        headers = dict(headers or {})
        if auth:
            headers["Authorization"] = self.auth
        request = urllib.request.Request(self.base_url + path, headers=headers)
        try:
            response = self.opener.open(request, timeout=15)
        except urllib.error.HTTPError as error:
            response = error
        with response:
            body = response.read()
            assert response.status == expected, f"{path}: expected {expected}, got {response.status}"
            self.count += 1
            print(f"OK {expected} {path}")
            return response.headers, body

    def routes(self, unready=False):
        _, home = self.request("/")
        assert b"ModWeave" in home
        _, reserved = self.request("/reserved/")
        assert home == reserved, "Reserved page differs from home"
        headers, _ = self.request("/reserved", 308)
        assert headers["Location"] == "/reserved/"
        for path, content_type in (
            ("/static/site.css", "text/css"),
            ("/static/documentation.js", "javascript"),
            ("/static/status.js", "javascript"),
            ("/static/img/catalog.svg", "image/svg+xml"),
            ("/static/img/publish.svg", "image/svg+xml"),
            ("/static/img/moderation.svg", "image/svg+xml"),
            ("/docs/architecture/use-case.svg", "image/svg+xml"),
            ("/docs/architecture/er.svg", "image/svg+xml"),
            ("/docs/architecture/bpmn.svg", "image/svg+xml"),
        ):
            headers, body = self.request(path)
            assert content_type in headers["Content-Type"] and body
        self.request("/legacy")
        headers, body = self.request("/legacy/modweave.py")
        assert "attachment" in headers["Content-Disposition"]
        assert body == (ROOT / "legacy/modweave.py").read_bytes()
        compile(body, "downloaded-modweave.py", "exec")
        self.request("/documentation")
        headers, body = self.request("/documentation/README.md")
        assert "text/plain" in headers["Content-Type"]
        assert body == (ROOT / "README.md").read_bytes()
        _, body = self.request("/documentation/rendered.html")
        assert b"<h1>ModWeave</h1>" in body
        for path in ("/admin", "/admin/", "/admin/?pgsql=postgres", "/admin/index.php", "/management", "/status", "/status/data"):
            headers, _ = self.request(path, 401)
            assert "Basic" in headers["WWW-Authenticate"]
        self.request("/admin/", 401, headers={"Authorization": "Basic aW52YWxpZDppbnZhbGlk"})
        headers, _ = self.request("/admin", 308, auth=True)
        assert headers["Location"] == "/admin/"
        _, body = self.request("/admin/", auth=True)
        assert b"Adminer" in body
        headers, body = self.request("/management", auth=True)
        assert "text/html" in headers["Content-Type"]
        for link in ("/api/v1/categories", "/api/v2/categories", "/api/v2/docs", "/legacy", "/documentation", "/", "/reserved/", "/admin", "/status", "/health", "/ready"):
            assert f'href="{link.lstrip('/') or './'}"'.encode() in body, f"Missing management link: {link}"
        headers, _ = self.request("/status", auth=True)
        assert "text/html" in headers["Content-Type"]
        _, body = self.request("/status/data", auth=True)
        assert b"Active connections:" in body
        for path in ("/internal/health/readiness", "/static/management.html", "/static/status.html", "/service/management.html", "/api/v3/categories", "/api/v20/categories", "/missing.css"):
            self.request(path, 404)
        headers, body = self.request("/health")
        assert json.loads(body) == {"status": "UP", "component": "nginx"}
        assert headers["Cache-Control"] == "no-store"
        headers, body = self.request("/ready", 503 if unready else 200)
        assert json.loads(body)["status"] == ("DOWN" if unready else "UP")
        assert headers["Cache-Control"] == "no-store"
        if unready:
            return
        self.request("/api/v1/categories")
        _, body = self.request("/api/v2/categories")
        assert "items" in json.loads(body)
        self.request("/api/v2/mods?page=0&size=2&sort=name,asc")
        _, body = self.request("/api/v2/mods?page=0&size=2", headers={
            "Forwarded": "host=example.invalid;proto=https",
            "X-Forwarded-Host": "example.invalid",
            "X-Forwarded-Proto": "https",
            "X-Forwarded-For": "192.0.2.1",
            "X-Forwarded-Prefix": "/spoof",
            "X-Forwarded-Port": "443",
            "X-Forwarded-Ssl": "on",
        })
        links = json.loads(body)["_links"]
        assert links, "Missing pagination links"
        for relation in links.values():
            href = urllib.parse.urlsplit(relation["href"])
            assert href.path == "/api/v2/mods", "Proxy trusted a client-supplied prefix"
            if href.netloc:
                assert href.netloc == urllib.parse.urlsplit(self.base_url).netloc, "Proxy trusted a client-supplied origin"
        _, body = self.request("/api/v2/docs")
        assert b"/api/v2/openapi.yaml" in body
        assert b"/api/v2/swagger-ui/swagger-ui.css" in body
        self.request("/api/v2/docs/", 308)
        self.request("/api/v2/swagger-ui/swagger-ui.css")
        self.request("/api/v2/swagger-ui/swagger-ui-bundle.js")
        _, body = self.request("/api/v2/openapi.yaml")
        bundled = ROOT / "build/generated/openapi/openapi.yaml"
        if bundled.exists():
            assert body == bundled.read_bytes(), "Swagger serves a different OpenAPI"
        _, body = self.request("/legacy/openapi.json")
        assert json.loads(body)["openapi"] == "3.1.0"

    def database(self, sql):
        result = subprocess.run(
            ["docker", "compose", "exec", "-T", "postgres", "sh", "-c",
             'exec psql -v ON_ERROR_STOP=1 -U "$POSTGRES_USER" -d "$POSTGRES_DB"'],
            input=sql, text=True, capture_output=True, cwd=ROOT,
        )
        if result.returncode:
            raise RuntimeError("Cannot prepare or clean the isolated acceptance-test account")

    def admin_login(self):
        opener = urllib.request.build_opener(urllib.request.HTTPCookieProcessor(http.cookiejar.CookieJar()))
        values = {"auth[driver]": "pgsql", "auth[server]": "postgres", "auth[username]": self.env["DB_USER"],
                  "auth[password]": self.env["DB_PASSWORD"], "auth[db]": self.env["DB_NAME"]}
        request = urllib.request.Request(self.base_url + "/admin/", data=urllib.parse.urlencode(values).encode(),
                                         headers={"Authorization": self.auth})
        with opener.open(request, timeout=20) as response:
            response.read()
            assert "/admin/" in response.url, "Adminer redirect lost /admin prefix"
            schema_url = response.url + "&ns=modweave"
        request = urllib.request.Request(schema_url, headers={"Authorization": self.auth})
        with opener.open(request, timeout=20) as response:
            body = response.read()
            assert b"storage_cleanup_tasks" in body and b"users" in body, "Adminer did not open the application schema"
        self.count += 1
        print("OK Adminer login opens application tables under /admin/")

    def client_scenarios(self):
        client = Client(self.base_url)
        api_prefix = urllib.parse.urlsplit(self.base_url).path + "/api/v2/"
        seen = set()

        def call(operation, expected=200, **kwargs):
            status, headers, body = client.call(operation, **kwargs)
            assert status == expected, f"{operation}: expected {expected}, got {status}"
            seen.add(operation)
            self.count += 1
            # Every dependent resource link must retain public version and origin.
            def check_links(value):
                if isinstance(value, dict):
                    for relation in value.get("_links", {}).values():
                        href = relation["href"]
                        parsed = urllib.parse.urlsplit(href)
                        assert parsed.path.startswith(api_prefix), href
                        if parsed.netloc:
                            assert parsed.netloc == urllib.parse.urlsplit(self.base_url).netloc, href
                    for child in value.values():
                        check_links(child)
                elif isinstance(value, list):
                    for child in value:
                        check_links(child)
            check_links(body)
            if expected == 201:
                location = urllib.parse.urlsplit(headers["Location"])
                assert location.path.startswith(api_prefix), "Location lost version prefix"
                assert not location.netloc or location.netloc == urllib.parse.urlsplit(self.base_url).netloc
            print(f"OK {status} client {operation}")
            return body

        tag = "lab4_" + secrets.token_hex(6)
        password = secrets.token_urlsafe(16)
        category = "Utility " + tag
        game_id = None
        try:
            call("registerUser", 201, fields={"username": tag, "name": "Lab 4 test", "email": tag + "@example.test", "password": password})
            self.database(f"UPDATE modweave.users SET is_admin=true WHERE username='{tag}';")
            call("login", fields={"username": tag, "password": password})
            call("refreshTokens")
            call("getUser", path={"username": tag})
            call("listUsers", query={"username": tag, "page": 0, "size": 2})
            call("updateCurrentUser", fields={"name": "Updated test"})
            call("listUserMods", path={"username": tag})
            call("listUserCollections", path={"username": tag})
            call("createCategory", 201, fields={"name": category, "description": "test"})
            call("getCategory", path={"categoryName": category})
            call("updateCategory", path={"categoryName": category}, fields={"description": None})
            call("listCategories")
            with tempfile.TemporaryDirectory(prefix="modweave-lab4-") as temporary:
                temporary = Path(temporary)
                image = temporary / "cover.png"
                image.write_bytes(base64.b64decode("iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAQAAAC1HAwCAAAAC0lEQVR42mP8/x8AAwMCAO+aQ1cAAAAASUVORK5CYII="))
                archive = temporary / "mod + тест.zip"
                archive.write_bytes(b"ModWeave routing acceptance fixture\n")
                game = call("createGame", 201, fields={"name": tag, "image": image})
                game_id = game["id"]
                call("listGames", query={"name": tag})
                call("getGame", path={"gameId": game_id})
                output = temporary / "game.png"
                call("getGameImage", path={"gameId": game_id}, output=output)
                assert output.read_bytes() == image.read_bytes()
                mod = call("createMod", 201, fields={"name": tag, "gameId": game_id, "image": image,
                           "versionName": "1.0", "files": [archive], "categories": [category]})
                mod_id = mod["id"]
                call("getMod", path={"modId": mod_id})
                call("listMods", query={"name": tag, "page": 0, "size": 2})
                output = temporary / "mod.png"
                call("getModImage", path={"modId": mod_id}, output=output)
                assert output.read_bytes() == image.read_bytes()
                versions = call("listModVersions", path={"modId": mod_id})
                version_id = versions["content"][0]["id"]
                call("getModVersion", path={"modId": mod_id, "versionId": version_id})
                call("moderateVersion", path={"modId": mod_id, "versionId": version_id}, fields={"status": "APPROVED"})
                version = call("createVersion", 201, path={"modId": mod_id}, fields={"name": "2.0", "files": [archive]})
                file_id = version["files"][0]["id"]
                output = temporary / "download.zip"
                call("downloadFile", path={"fileId": file_id}, output=output)
                assert output.read_bytes() == archive.read_bytes()
                comment = call("createComment", 201, fields={"modId": mod_id, "content": "HTTP proxy works"})
                call("listModComments", query={"modId": mod_id})
                call("getComment", path={"commentId": comment["id"]})
                call("deleteComment", 204, path={"commentId": comment["id"]})
                collection = call("createCollection", 201, fields={"name": tag})
                collection_id = collection["id"]
                call("getCollection", path={"collectionId": collection_id})
                call("addCollectionMod", path={"collectionId": collection_id}, fields={"modId": mod_id})
                call("listCollectionMods", path={"collectionId": collection_id})
                call("removeCollectionMod", 204, path={"collectionId": collection_id, "modId": mod_id})
                call("deleteCollection", 204, path={"collectionId": collection_id})
                call("deleteVersion", 204, path={"modId": mod_id, "versionId": version["id"]})
                call("deleteMod", 204, path={"modId": mod_id})
                call("deleteGame", 204, path={"gameId": game_id})
                game_id = None
            call("deleteCategory", 204, path={"categoryName": category})
            # Public mutation protection and invalid bearer handling through proxy.
            client.access_token = None
            try:
                client.call("createCategory", fields={"name": tag})
                raise AssertionError("Anonymous mutation was accepted")
            except ApiError as error:
                assert error.status == 401
            self.request("/api/v2/categories", 401, headers={"Authorization": "Bearer invalid"})
            assert seen == set(client.operations), "Untested operations: " + ", ".join(set(client.operations) - seen)
            print(f"OK client exercised all {len(seen)} OpenAPI operations")
        finally:
            # Only generated fixtures, never existing application accounts/data.
            if game_id:
                self.database(f"DELETE FROM modweave.games WHERE id='{game_id}';")
            self.database(f"DELETE FROM modweave.categories WHERE name='{category}'; DELETE FROM modweave.users WHERE username='{tag}';")


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--base-url")
    parser.add_argument("--routes-only", action="store_true")
    parser.add_argument("--expect-unready", action="store_true", help="Expect /health=200 and /ready=503 while app is stopped")
    args = parser.parse_args()
    env = environment()
    web_port = env.get("WEB_PORT", "80")
    base_url = "http://localhost" + ("" if web_port == "80" else ":" + web_port)
    checks = Checks(args.base_url or base_url, env)
    checks.routes(unready=args.expect_unready)
    if not args.routes_only and not args.expect_unready:
        checks.admin_login()
        checks.client_scenarios()
    print(f"PASS: {checks.count} HTTP checks")


if __name__ == "__main__":
    main()
