#!/usr/bin/env python3
"""ModWeave console client. Python 3.10+, standard library only."""
import argparse
import getpass
import json
import mimetypes
from pathlib import Path
import shutil
import tempfile
import urllib.error
import urllib.parse
import urllib.request
import uuid


class ApiError(Exception):
    def __init__(self, status, body):
        self.status = status
        self.body = body
        super().__init__(f"HTTP {status}: {body}")


def multipart(fields):
    """Spool uploads to disk and stream them, including repeated file fields."""
    boundary = "modweave-" + uuid.uuid4().hex
    stream = tempfile.TemporaryFile()
    try:
        for name, value in fields.items():
            for item in value if isinstance(value, list) else [value]:
                stream.write(f"--{boundary}\r\n".encode())
                if isinstance(item, Path):
                    filename = item.name.replace('"', "_")
                    if "\r" in filename or "\n" in filename:
                        raise ValueError("Имя файла содержит перевод строки")
                    content_type = mimetypes.guess_type(filename)[0] or "application/octet-stream"
                    stream.write((f'Content-Disposition: form-data; name="{name}"; filename="{filename}"\r\n'
                                  f"Content-Type: {content_type}\r\n\r\n").encode())
                    with item.open("rb") as source:
                        shutil.copyfileobj(source, stream)
                else:
                    stream.write(f'Content-Disposition: form-data; name="{name}"\r\n\r\n'.encode())
                    stream.write(str(item).encode())
                stream.write(b"\r\n")
        stream.write(f"--{boundary}--\r\n".encode())
        length = stream.tell()
        stream.seek(0)
        return stream, f"multipart/form-data; boundary={boundary}", length
    except Exception:
        stream.close()
        raise


class Client:
    def __init__(self, base_url, spec=None):
        self.base_url = base_url.rstrip("/")
        self.access_token = None
        self.refresh_token = None
        if spec is None:
            with urllib.request.urlopen(self.base_url + "/legacy/openapi.json", timeout=30) as response:
                spec = json.load(response)
        self.spec = spec
        self.operations = {}
        for path, raw_item in spec["paths"].items():
            item = self.resolve(raw_item)
            for method in ("get", "post", "put", "patch", "delete", "head"):
                if method in item:
                    operation = self.resolve(item[method])
                    self.operations[operation["operationId"]] = (method.upper(), path, item, operation)

    def resolve(self, value):
        while "$ref" in value:
            reference = value["$ref"]
            if not reference.startswith("#/"):
                raise ValueError("Нужна собранная OpenAPI без внешних $ref")
            target = self.spec
            for key in reference[2:].split("/"):
                target = target[key.replace("~1", "/").replace("~0", "~")]
            value = {**target, **{key: data for key, data in value.items() if key != "$ref"}}
        return value

    def call(self, operation_id, *, path=None, query=None, fields=None, output=None):
        method, route, item, operation = self.operations[operation_id]
        for name, value in (path or {}).items():
            route = route.replace("{" + name + "}", urllib.parse.quote(str(value), safe=""))
        if "{" in route:
            raise ValueError("Не заполнены параметры пути")
        query = dict(query or {})
        for raw_parameter in item.get("parameters", []) + operation.get("parameters", []):
            parameter = self.resolve(raw_parameter)
            if parameter["in"] == "query":
                schema = self.resolve(parameter["schema"])
                if parameter["name"] not in query and "default" in schema:
                    query[parameter["name"]] = schema["default"]
                if parameter.get("required") and parameter["name"] not in query:
                    raise ValueError("Не заполнен параметр: " + parameter["name"])
        if query:
            route += "?" + urllib.parse.urlencode(query, doseq=True)
        headers = {"Accept": "*/*"}
        if self.access_token:
            headers["Authorization"] = "Bearer " + self.access_token
        data = None
        stream = None
        if "requestBody" in operation:
            body = self.resolve(operation["requestBody"])
            content_type = next(iter(body["content"]))
            fields = fields or {}
            if operation_id == "refreshTokens" and not fields:
                fields = {"refreshToken": self.refresh_token}
            if content_type == "multipart/form-data":
                stream, content_type, length = multipart(fields)
                data = stream
                headers["Content-Length"] = str(length)
            elif content_type == "application/json":
                data = json.dumps(fields, ensure_ascii=False).encode()
            else:
                data = urllib.parse.urlencode(fields, doseq=True).encode()
            headers["Content-Type"] = content_type
        request = urllib.request.Request(self.base_url + route, data=data, headers=headers, method=method)
        try:
            with urllib.request.urlopen(request, timeout=120) as response:
                if output:
                    # 'xb' refuses to silently replace an existing local file.
                    with Path(output).open("xb") as destination:
                        shutil.copyfileobj(response, destination)
                    result = {"saved": str(output)}
                elif response.status == 204:
                    result = None
                else:
                    result = json.load(response)
                if operation_id in ("login", "refreshTokens"):
                    self.access_token = result["accessToken"]
                    self.refresh_token = result["refreshToken"]
                return response.status, response.headers, result
        except urllib.error.HTTPError as error:
            with error:
                body = error.read().decode("utf-8", errors="replace")
            raise ApiError(error.code, body) from error
        finally:
            if stream:
                stream.close()


def prompt_value(client, name, schema, required=False):
    schema = client.resolve(schema)
    types = schema.get("type", "string")
    kind = next((item for item in types if item != "null"), "string") if isinstance(types, list) else types
    hint = "обязательно" if required else "Enter — пропустить"
    if "enum" in schema:
        hint += "; " + "/".join(schema["enum"])
    binary = schema.get("format") == "binary"
    if kind == "array":
        binary = client.resolve(schema["items"]).get("format") == "binary"
        hint += "; JSON-массив " + ("путей к файлам" if binary else "значений")
    elif binary:
        hint += "; путь к файлу"
    if "null" in types:
        hint += "; null — очистить"
    reader = getpass.getpass if schema.get("format") == "password" or name == "refreshToken" else input
    while True:
        raw = reader(f"{name} ({hint}): ")
        if not raw:
            if required:
                print("Поле обязательно.")
                continue
            return False, None
        try:
            if raw == "null" and "null" in types:
                value = None
            elif kind == "array":
                value = json.loads(raw)
                if not isinstance(value, list):
                    raise ValueError("Введите JSON-массив")
                if binary:
                    value = [Path(item).expanduser() for item in value]
            elif binary:
                value = Path(raw).expanduser()
            elif kind == "integer":
                value = int(raw)
            elif kind == "number":
                value = float(raw)
            elif kind == "boolean":
                if raw not in ("true", "false"):
                    raise ValueError("Введите true или false")
                value = raw == "true"
            else:
                value = raw
            if "enum" in schema and value not in schema["enum"]:
                raise ValueError("Выберите значение из списка")
            if binary:
                for file in value if isinstance(value, list) else [value]:
                    if not file.is_file():
                        raise ValueError(f"Нет файла: {file}")
            return True, value
        except (ValueError, TypeError) as error:
            print(error)


def interactive(client):
    operations = list(client.operations)
    while True:
        print("\nModWeave — каталог / публикация / обсуждение / подборки / модерация")
        for index, operation_id in enumerate(operations, 1):
            method, _, _, operation = client.operations[operation_id]
            locked = " [вход]" if operation.get("security") else ""
            print(f"{index:2}. {operation_id}: {operation.get('summary', method)}{locked}")
        print("logout — выйти из аккаунта; q — завершить")
        choice = input("Операция (номер или operationId): ").strip()
        if choice == "q":
            return
        if choice == "logout":
            client.access_token = client.refresh_token = None
            continue
        try:
            operation_id = operations[int(choice) - 1] if choice.isdigit() and 1 <= int(choice) <= len(operations) else choice
            method, route, item, operation = client.operations[operation_id]
            path, query, fields = {}, {}, {}
            for raw_parameter in item.get("parameters", []) + operation.get("parameters", []):
                parameter = client.resolve(raw_parameter)
                if parameter["in"] not in ("path", "query"):
                    continue
                present, value = prompt_value(client, parameter["name"], parameter["schema"], parameter.get("required", False))
                if present:
                    (path if parameter["in"] == "path" else query)[parameter["name"]] = value
            if "requestBody" in operation and not (operation_id == "refreshTokens" and client.refresh_token):
                body = client.resolve(operation["requestBody"])
                schema = client.resolve(next(iter(body["content"].values()))["schema"])
                for name, field_schema in schema.get("properties", {}).items():
                    present, value = prompt_value(client, name, field_schema, name in schema.get("required", []))
                    if present:
                        fields[name] = value
            output = None
            if operation_id in ("downloadFile", "getModImage", "getGameImage"):
                output = input("Сохранить в новый файл: ").strip()
                if not output:
                    continue
            if method == "DELETE" and input("Удалить ресурс? Введите DELETE: ") != "DELETE":
                continue
            status, headers, result = client.call(operation_id, path=path, query=query, fields=fields, output=output)
            print(f"HTTP {status}")
            if headers.get("Location"):
                print("Ресурс: " + headers["Location"])
            if operation_id in ("login", "refreshTokens"):
                print("Вход выполнен. Токены хранятся в памяти до выхода.")
            else:
                print(json.dumps(result, ensure_ascii=False, indent=2))
        except (ApiError, OSError, ValueError, KeyError, urllib.error.URLError) as error:
            print(error)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--base-url", default="http://localhost:8088")
    parser.add_argument("--list", action="store_true", help="List all supported operationId values")
    args = parser.parse_args()
    try:
        client = Client(args.base_url)
        if args.list:
            print("\n".join(client.operations))
        else:
            interactive(client)
    except (ApiError, OSError, ValueError, urllib.error.URLError) as error:
        raise SystemExit(str(error)) from error
    except (KeyboardInterrupt, EOFError):
        print("\nДо встречи.")


if __name__ == "__main__":
    main()
