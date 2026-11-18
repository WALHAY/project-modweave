# WebLab №6

Основные требования `labs.pdf`, стр. 13, пункты 1–5. ИИ-трек и бонусы не входят в объём работы.

## Границы сервисов

| Сервис | Бизнес-ответственность | Собственные таблицы | Внешний API |
|---|---|---|---|
| Identity | Регистрация, вход, свежие роли, профили | `users` | `/api/v{1,2}/users`, `/auth` |
| Catalog | Игры, категории, публикация и модерация модов/версий, файлы и S3 | `games`, `categories`, `mods`, `mods_categories`, `mod_versions`, `mod_files`, `storage_cleanup_tasks` | Остальные разделы каталога |
| Community | Обсуждение модов и пользовательские подборки | `comments`, `collections`, `collections_mods`, `idempotency_requests` | `/comments`, `/collections` |

У каждого сервиса собственный Gradle-модуль, исполняемый JAR, Docker target и образ. Например, `docker compose -f compose.lab6.yaml build community-1` собирает образ Community; `up -d --no-deps community-1 community-2 community-3 community-mirror` обновляет только его экземпляры. NGINX обновляет адреса upstream через Docker DNS каждые 5 секунд: смена IP контейнера не требует перезапуска gateway. Общие исходники слоёв №3 используются как библиотеки: запуск импортирует только контроллеры, доменные операции и репозитории своего бизнеса. В Identity и Community JDBC-адаптеры не гидратируют чужие JPA-сущности; сведения о публикациях и пользователях запрашиваются через контракт.

Сохраняется одна схема PostgreSQL с отдельными ролями `mw_{identity,catalog,community}_{writer,reader}`. Роли видят только свои таблицы; внешние ключи и каскадное удаление сохраняют существующую целостность. Это компромисс миграции: приложения развёртываются независимо, но схема, FK и доступность общей БД остаются общей зависимостью. Для полной независимости хранения потребуется заменить межсервисные FK событиями и локальными проекциями. Сейчас эта дополнительная миграция не нужна для выбранных сценариев.

## Контракты и взаимодействия

Внешняя OpenAPI и 39 operationId сохранены; схема и исходники находятся в `openapi/`. Версии v1/v2, формы, multipart, изображения, скачивание и ссылки продолжают работать через основную версию и зеркало.

Внутренние DTO определены в `services/common/src/main/kotlin/InternalContracts.kt`, адаптеры — в `RemoteQueries.kt`. Все существенные вызовы — синхронные REST GET через внутренний порт NGINX 8085. Порт не публикуется; требуется `X-Service-Key`, а публичный gateway очищает этот заголовок. Ответы JSON, даты ISO LocalDateTime, UUID строкой. DTO не содержат паролей, bearer-токенов или сериализованных JPA-сущностей.

| Вызывающий → владелец | Путь `/internal/v2/…` | Результат | Причина синхронного вызова |
|---|---|---|---|
| Catalog/Community → Identity | `identity/users/{username}` | AccountView: username, name, email, isAdmin, registerDate | Авторизацию нужно проверить по текущим ролям до бизнес-операции |
| Community → Catalog | `catalog/mods/{id}` | ModView: id, name, description, imagePath, creationDate, publisherId, gameId, categories | Перед комментарием или добавлением в подборку проверить существование и видимость мода |
| Community → Catalog | `catalog/mods?ids=…` | ModListView: content ModView[]; только опубликованные моды | Пользователь ожидает сразу получить доступные элементы подборки |
| Identity → Catalog | `catalog/users/{username}/mods?page=…&size=…&sort=…` | ModPageView: content, page, size, totalElements, totalPages | Ответ старого `/users/{username}/mods` требует страницу публикаций |
| Identity → Community | `community/users/{username}/collections?page=…&size=…&sort=…` | CollectionPageView; элемент: id, name, description, owner | Ответ профиля требует страницу подборок |
| Readiness → владельцы | `{owner}/ready` | `{ "status": "UP" }` либо 503/DOWN | Проверить собственные БД/Redis перед готовностью всего маршрута |

404 означает отсутствие ресурса или отсутствие видимости. Ошибки ресурсов сохраняют внешнюю семантику; недоступность зависимости превращается в 503 Problem Details. Изменения каталога, файлов и сообщества остаются в транзакции своего writer. Асинхронная доставка не используется: ответ текущих операций зависит от результата проверки, а сценария уведомлений/чата нет. S3 cleanup outbox остаётся внутри Catalog.

```mermaid
flowchart LR
    User[Клиент] --> Web[NGINX]
    Web --> Identity[Identity × 3]
    Web --> Catalog[Catalog × 3]
    Web --> Community[Community × 3]
    Identity -->|Публикации и подборки| Router[Внутренний REST router]
    Community -->|Мод и пользователь| Router
    Catalog -->|Текущая роль| Router
    Router --> Identity
    Router --> Catalog
    Router --> Community
    Identity --> DB[(PostgreSQL primary)]
    Catalog --> DB
    Community --> DB
    DB -->|WAL| Replica[(PostgreSQL replica)]
    User --> Mirror[Зеркальный NGINX]
    Mirror --> MirrorApps[Identity / Catalog / Community mirror]
    MirrorApps --> Replica
    Mirror -->|Изменения| Web
```

## Запуск

```sh
python3 scripts/setup-lab6.py
docker compose -f compose.lab6.yaml up -d --build --wait
python3 scripts/check-lab6.py
```

Перед запуском остановить №5 командой `docker compose -f compose.lab5.yaml stop`, чтобы освободить порт 80 и память. Volumes №5 сохраняются. №6 — отдельный Compose project `modweave-lab6` и собственные volumes. Для Docker рекомендуется 8 ГБ памяти; первые сборка и запуск занимают несколько минут. Только NGINX публикует `127.0.0.1:${WEB_PORT:-80}`.

Три основных экземпляра каждого сервиса: `*-1` writer, `*-2` и `*-3` reader; чтения балансируются 2:1:1. Это 9 процессов приложения. Ещё 3 экземпляра `*-mirror` обслуживают зеркало с физической read-only PostgreSQL replica. Экземпляры сервиса и реплика БД — разные компоненты. Все изменения и file GET/HEAD со счётчиком скачиваний идут на writer своего бизнеса, в том числе через зеркало. Reader запрещает изменения на HTTP-уровне (405) и на уровне БД (42501); физическая replica запрещает запись независимо от роли (25006).

Зеркало сохраняет задержку согласованности: после изменения новое состояние появляется после replay WAL. Кэш Redis на зеркале отключён; вложенный REST-запрос из зеркала в Catalog/Community также читает зеркальный экземпляр. Только запрос текущих ролей в Identity всегда читает primary, чтобы отзыв прав не ждал репликации. В приёмке dependent mirror GET ожидает фактический replay, а отдельный сценарий приостановки replica доказывает наличие задержки.

## Мониторинг и корреляция

OpenTelemetry Java Agent 2.33.1 → OTLP Collector → Tempo. Java agent скачивается с проверкой SHA256 при сборке. Инструментирование HTTP/JDBC создаёт связанные span, W3C traceparent передаётся автоматически в RestClient. RequestCorrelationFilter присваивает/проверяет `X-Request-Id`, передаёт его в межсервисные запросы, записывает атрибут span `modweave.request_id` и возвращает `X-Trace-Id`. В каждом request-log есть service, requestId, traceId, URI, статус и длительность.

Prometheus собирает метрики всех 12 экземпляров. Alloy читает `logs/lab6/{service}-{instance}/spring.log` и отправляет их в Loki с метками service/instance/role. В Grafana по адресу [http://localhost/monitoring/d/modweave-lab6](http://localhost/monitoring/d/modweave-lab6) находится панель **ModWeave — Lab 6**: таймлайн «Доступен/Недоступен», RPS, p95, 5xx, доля чтений, heap, логи и список трассировок. TraceID в Loki связан с Tempo.

Логин Grafana — `SERVICE_USER`, пароль — `GRAFANA_PASSWORD` из локального `.env`. Basic Auth на `/admin`, `/management`, `/status` использует отдельный `SERVICE_PASSWORD`. Метрики, логи и Tempo не публикуют своих портов.

## Устойчивость

Межсервисные GET: connect timeout 1 секунда, read timeout 2 секунды, максимум 3 попытки с паузами 100/200 мс. Повторяются только сетевые ошибки и 5xx; 404/4xx не повторяются. Внутренний NGINX не добавляет собственных повторов, поэтому лимит контролирует вызывающий сервис. Readiness делает одну попытку на зависимость. Внешний gateway сохраняет ограниченный failover безопасных чтений №5 и не повторяет мутации.

Для POST `/api/v2/comments` и `/api/v2/collections` поддержан `Idempotency-Key` (1–128 символов ASCII A–Z/a–z/0–9/underscore/hyphen). Ключ ограничен аккаунтом, публичным префиксом и маршрутом; SHA256 исходного тела проверяет совпадение запроса. Мутация и сохранённый status/body/Location записываются в одной транзакции primary. Уникальный ключ и блокировка PostgreSQL сериализуют конкурентные повторы; второй запрос получает тот же UUID и заголовок `Idempotency-Replayed: true`. Другое тело с тем же ключом даёт 409. Ошибочные ответы откатывают ключ вместе с мутацией. Лимит тела — 64 KiB; multipart автоматически не повторяется. Идемпотентность у этих POST включается клиентом заголовком; без него действуют прежние правила API. Записи replay сохраняются до удаления администратором: при долгой эксплуатации потребуется согласованный retention.

Сценарий отказа останавливает все три основных Identity, затем выполняет авторизованный POST в Community. Проверка ролей делает ровно три попытки и возвращает 503 + `Retry-After: 1`, запись не создаётся. Гостевой каталог остаётся доступным. После восстановления Identity повтор успешно создаёт подборку. Остановка удерживается на два интервала scrape, чтобы отказ появился на таймлайне. Сервисы восстанавливаются в `finally` даже при ошибке проверки.

## Автоматизация и проверка

| Скрипт | Назначение |
|---|---|
| `scripts/setup-lab6.py` | Сохраняет реквизиты №4/5, добавляет секрет внутренних контрактов и роли БД, создаёт каталоги логов |
| `docker/postgres/bootstrap-lab6.sh` | При запуске выдаёт сервисам доступ только к собственным таблицам и настраивает физическую репликацию |
| `docker/postgres/replica.sh` | Первичный base backup и запуск standby PostgreSQL |
| `scripts/check-lab6.py` | Все операции клиента на основной версии/зеркале, балансировка, права, replay WAL, concurrent idempotency, отказ/восстановление, Grafana/Loki/Tempo |

Результаты сохраняются в `build/lab6/acceptance.json`, полная примерная трассировка — `build/lab6/trace.json`. Проверки не изменяют существующие аккаунты; тестовые записи имеют случайный префикс и удаляются. `--api-only` пропускает отказ и инфраструктурные сценарии. Проверки приложения: `./gradlew check ktfmtCheck`; сборка отдельных сервисов: `./gradlew :identity:bootJar :catalog:bootJar :community:bootJar`.

## Фактический результат — 19.11.2026

`./gradlew check ktfmtCheck` прошёл: **83 теста, 0 ошибок**, включая различие между отказом Identity (503) и недействительным/удалённым аккаунтом (401). Отдельные executable JAR и четыре Docker-образа успешно собраны.

`python3 scripts/check-lab6.py` прошёл: **442 проверки**. Все 39 operationId отработали на основной версии и зеркале. Каждый сервис распределил 80 чтений ровно **40/20/20**. Запись на reader запрещена HTTP 405 и SQLSTATE 42501; физическая replica запрещает запись с 25006. При остановленном replay новое состояние было видно на primary и отсутствовало в зеркале; после resume зеркало увидело его за **508,45 мс** (это время данного прогона, а не SLA репликации).

Повторные и конкурентные POST с одинаковым ключом возвращали один UUID и создавали одну запись; другое тело давало 409. Полный отказ трёх основных Identity дал **503 за 3,39 секунды после 3 попыток**, без записи в Community. Гостевой каталог отвечал 200. После восстановления POST прошёл, `/ready` вернулся к 200. История Prometheus содержит 0 и 1 для каждого из трёх Identity, поэтому отказ и восстановление видны на таймлайне.

Grafana выполнила запросы всех панелей; Prometheus видит 12 доступных экземпляров, Loki получает логи всех 12. Трассировка `79c58e78527150970c319cb3dd5cbd83` содержит **39 span** трёх сервисов с общим request ID `356dd6267e9de6298e1e9edad6f2ec7c`; значение проверено в серверных span и логах. Таблица Tempo вернула одну data frame. Сохранённая JSON-трассировка доступна в результатах даже после истечения retention Tempo.

Отдельно пересоздан `community-3`: идентификатор контейнера изменился, NGINX остался тем же процессом, чтения снова обслужили все три экземпляра Community, `/ready` ответил 200. Повторный запуск `setup-lab6.py` сохранил `.env` без изменения байтов.

Доказательства: [сводка](lab6-results/acceptance.json), [прогон стенда](lab6-results/acceptance.log), [тесты приложения](lab6-results/tests.log), [трассировка](lab6-results/trace.json), [история доступности](lab6-results/availability-history.json), [независимое пересоздание сервиса](lab6-results/redeployment.json).
