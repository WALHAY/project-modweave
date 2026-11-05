# Контекст ModWeave

Текущая задача: WebLab №4, [labs.pdf](labs.pdf), страницы 9–10 и общие правила ИИ-трека на странице 2. Вход: действующее API лабораторной №3, [OpenAPI 2.1.3](openapi/openapi.yaml), [README](README.md), [ADR](docs/architecture/decisions.md).

Текущее изменение 05.11.2026: по просьбе пользователя вернуть стандартные порты — NGINX 80 снаружи и внутри контейнера, приложение 8080. Согласованно обновить Compose, шаблон окружения, генератор, клиент и документацию; переключить локальный `.env`, сохранив секреты и данные. Проверить реальный стенд и закоммитить; публикацию пользователь выполняет сам. PostgreSQL 5432, Redis 6379, S3 8333 и Adminer 8080 уже используют стандартные внутренние порты.

ModWeave публикует игровые моды. Гость читает опубликованные моды и скачивает файлы; пользователь публикует моды, версии, комментарии и подборки; администратор управляет играми, категориями и модерацией. Версии PENDING/REJECTED видны только автору и администратору.

Слои: `layers/api` — HTTP/DTO/security, `layers/domain` — модели/сервисы/Repository, `layers/persistence` — JPA/PostgreSQL/S3. `src/main` запускает приложение и настраивает Redis. Kotlin 2.3, Spring Boot 4.0.5, JDK 25, Gradle 9.3.1. Схема БД — `sql/`. Контракт собирается Redocly; Swagger использует тот же YAML.

Результат №4 (`lab04-2026-11-05`): NGINX → API v1/v2 и Adminer; статические главная, эскизы, документация, legacy-клиент, management и status; раздельные health/ready; Compose с закрытыми внутренними портами. Старого GUI/TUI в репозитории нет, поэтому добавлен консольный клиент. Таблица маршрутов, ограничения и критерии — [docs/lab04.md](docs/lab04.md). 90 HTTP-проверок выполняют все 39 операций клиента и проверяют границу версий и защиту ссылок от подмены forwarded-заголовков. Проверены смена APP_PORT 8090 → 8080 → 8090 с сохранением URL, отказ/восстановление приложения и запуск в чистой копии. Healthcheck SeaweedFS ждёт master и S3 gateway, чтобы приложение не стартовало преждевременно. Это база для №5 и №8, без балансировки/репликации и готовой SPA.

Границы: сохранять бизнес-логику и контракт v1/v2. Изменения бэкенда только для проверок готовности и корректных ссылок за proxy. Не менять чужие контейнеры и существующие данные. Секреты генерируются локально в `.env` и `docker/nginx/.htpasswd`; не помещать их в код, отчёты или логи.

Команды №4 (из корня):

```sh
python3 scripts/setup-lab4.py
docker compose up -d --build --wait
python3 scripts/check-lab4.py
docker compose exec web nginx -t
docker compose ps
docker compose logs --tail=60 app web
docker compose down
```

`down` сохраняет данные. Не применять `down -v` к рабочему стенду. Для чистого прогона использовать отдельный Compose project и env-файл. Внешний адрес по умолчанию `http://localhost` (80); приложение слушает 8080, только web публикует порт на loopback. API получает bearer JWT; служебные страницы используют отдельный Basic Auth.

Проверки приложения: `./gradlew check ktfmtCheck bootJar`; для свежего прогона Testcontainers — `./gradlew test --rerun-tasks`. Docker нужен для Testcontainers, Node/npm — для Redocly. Для `testOpenApi` сначала запустить `./gradlew mockOpenApi` в другом терминале. Консольный клиент: `python3 legacy/modweave.py` (по умолчанию `http://localhost`). Запись ИИ-цикла — [AI_REVIEW.md](AI_REVIEW.md).
