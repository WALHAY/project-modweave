# Лабораторная работа №6. Сервисная архитектура ModWeave

Ветка `web/lab06`. Задача лабораторной — выделить из бэкенда три независимо развёртываемых сервиса, описать их взаимодействие и проверить работу с балансировкой, репликацией, наблюдаемостью и временным отказом зависимости. [Задание, стр. 13–14](../labs.pdf#page=13) · [Полный отчёт](lab06.md)

## 1. Границы сервисов и владение данными

| Сервис | Бизнес-ответственность | Данные и адаптеры | Публичные маршруты |
|---|---|---|---|
| **Identity** | Регистрация, вход, обновление токенов, профили и роли | Таблица `users`, репозиторий на `JdbcTemplate` | `/api/v{1,2}/users`, `/api/v{1,2}/auth` |
| **Catalog** | Игры, категории, моды, версии, модерация и скачивания | Таблицы каталога через Spring Data JPA. Обложки и файлы в SeaweedFS через S3 API. Таблица `storage_cleanup_tasks` для отложенной очистки объектов | `games`, `categories`, `mods`, `files` под `/api/v{1,2}/` |
| **Community** | Комментарии и пользовательские подборки | `comments` через JPA. `collections` и `collections_mods` через `JdbcTemplate`. Повторы сохраняются в `idempotency_requests` | `/api/v{1,2}/comments`, `/api/v{1,2}/collections` |

Каждый сервис запускает собственное Spring Boot приложение. У каждого свой Gradle-модуль, исполняемый JAR и Docker-образ. Общие `api`, `domain` и `persistence` остаются библиотеками. Точки входа сервисов импортируют контроллеры, бизнес-операции и репозитории своей предметной области. Например, Community хранит ID модов в подборке и запрашивает карточки у Catalog через REST. [Точки входа Identity](../services/identity/src/main/kotlin/IdentityApplication.kt#L21) · [Catalog](../services/catalog/src/main/kotlin/CatalogApplication.kt#L33) · [Community](../services/community/src/main/kotlin/CommunityApplication.kt#L23) · [Сборка образов](../Dockerfile.services)

Все сервисы используют общую схему `modweave` в PostgreSQL. У каждого отдельные роли `mw_<service>_writer` и `mw_<service>_reader`. Writer может читать и изменять свои таблицы, reader получает только `SELECT` на свои таблицы. Межсервисные внешние ключи сохраняют целостность. Например, комментарий ссылается на мод и автора, а удаление мода каскадно удаляет связанные записи. Границы развёртывания отдельные, схема БД и её доступность общие. [Права PostgreSQL](../docker/postgres/bootstrap-lab6.sh#L20) · [Схема данных](../sql/init.sql#L62)

Приёмка пересоздаёт `community-3` командой Compose с `--no-deps`, проверяет смену ID контейнера и возврат экземпляра в балансировку. ID основного NGINX сохраняется. NGINX заново разрешает имена upstream через Docker DNS с `valid=5s`, поэтому может найти новый адрес контейнера. [Тест пересоздания](../scripts/check-lab6.py#L311) · [Результат](lab6-results/redeployment.json)

## 2. Межсервисные вызовы

Наружу опубликован NGINX на `127.0.0.1:80` по умолчанию. Он выбирает сервис по пути запроса. Внутри Docker-сети сервисы посылают HTTP GET с JSON-ответами через `web:8085`. `ServiceHttpClient` добавляет `X-Service-Key` для доступа к внутренним маршрутам и передаёт `X-Request-Id`. Если у входного запроса есть `Authorization`, клиент передаёт его дальше, чтобы принимающий сервис применил правила доступа пользователя. Публичные API-маршруты очищают входящие `X-Service-Key` и `X-Read-Replica`. Для публичной проверки `/ready` NGINX вызывает `/internal/v2/gateway/ready`, и фильтр пропускает этот вызов без ключа. [HTTP-клиент](../services/common/src/main/kotlin/ServiceHttpClient.kt#L36) · [Фильтр внутреннего API](../services/common/src/main/kotlin/InternalServiceAuthFilter.kt#L12) · [Настройки NGINX](../docker/nginx/lab6.conf.template)

| Вызывающий → владелец | GET под `/internal/v2/` | Зачем ждать ответ |
|---|---|---|
| Catalog, Community → Identity | `identity/users/{username}` | Получить аккаунт и текущий признак `isAdmin` для решения о доступе. |
| Community → Catalog | `catalog/mods/{id}` | Проверить существование и видимость мода перед созданием комментария или добавлением в подборку. |
| Community → Catalog | `catalog/mods?ids=…` | Собрать список опубликованных модов, входящих в подборку. |
| Identity → Catalog | `catalog/users/{username}/mods` | Вернуть страницу публикаций пользователя с нужной сортировкой и правами видимости. |
| Identity → Community | `community/users/{username}/collections` | Вернуть страницу подборок пользователя. |
| Identity → Catalog, Community | `{owner}/ready` | Проверить готовность выбранных зависимостей для `/ready`. |

Внутренние контракты заданы Kotlin DTO. Например, `AccountView` содержит имя аккаунта, отображаемое имя, email, `isAdmin` и дату регистрации. Хеш пароля остаётся в Identity. Публичные операции для клиентов описаны отдельно в OpenAPI. Асинхронного обмена через Kafka или RabbitMQ на стенде нет. Все вызовы в таблице дают данные, нужные в текущем запросе. Если в проекте появится фоновая рассылка о новых комментариях, публикацию события для рассылки можно будет вынести за пределы HTTP-ответа. Существующая очередь очистки S3 хранится в PostgreSQL внутри Catalog. [Внутренние DTO](../services/common/src/main/kotlin/InternalContracts.kt) · [Публичная OpenAPI](../openapi/openapi.yaml)

### Путь запроса на создание комментария

1. Клиент отправляет `POST /api/v2/comments` с `Authorization: Bearer ...` и полями формы `modId`, `content`. NGINX направляет запрос в `community-1`. На зеркале `mirror-web` выбирает тот же writer.
2. Spring Security проверяет подпись JWT `HS256`, срок действия, issuer и тип токена. Community берёт из токена имя аккаунта и через Identity получает текущую роль. Смена роли учитывается при следующих запросах с тем же действительным токеном.
3. При наличии `Idempotency-Key` фильтр проверяет ключ перед выполнением контроллера. Новый запрос доходит до `CommentService`. Сервис вызывает Catalog для проверки видимости мода и получает данные автора из Identity.
4. Community сохраняет комментарий в PostgreSQL primary и возвращает `201 Created` с `Location`. При скрытом или отсутствующем моде создание возвращает `404`. При отказе Identity на этапе проверки аккаунта ответ будет `503`.

В сохранённой трассировке есть три запроса к Identity. Их вызывают проверка токена в Community, проверка переданного токена в Catalog и получение автора в `CommentService`. Это дополнительные сетевые операции внутри одного пользовательского запроса. [JWT](../layers/api/src/main/kotlin/security/JwtConfiguration.kt#L16) · [Команда создания комментария](../layers/domain/src/main/kotlin/comment/CommentService.kt#L49) · [HTTP-ответ](../layers/api/src/main/kotlin/comment/CommentController.kt#L55) · [Трассировка](lab6-results/trace.json)

```mermaid
sequenceDiagram
    participant User as Клиент
    participant Web as NGINX :80
    participant Community as Community-1
    participant Router as Внутренний NGINX :8085
    participant Identity as Identity
    participant Catalog as Catalog
    participant DB as PostgreSQL primary
    User->>Web: POST /api/v2/comments + Bearer JWT
    Web->>Community: Передача запроса на writer
    Community->>Router: GET identity/users/{username}
    Router->>Identity: Актуальная роль
    Identity-->>Community: AccountView через NGINX
    Community->>Router: GET catalog/mods/{id}
    Router->>Catalog: Проверка видимости мода
    Note over Identity,Catalog: Catalog проверяет пользователя через Identity и внутренний NGINX
    Catalog-->>Community: ModView через NGINX
    Note over Community,Identity: Перед сохранением CommentService запрашивает данные автора
    Community->>DB: INSERT комментария
    DB-->>Community: Сохранённый комментарий
    Community-->>Web: 201 Created + Location
    Web-->>User: 201 Created + Location
```

## 3. Наблюдаемость

| Данные | Путь на стенде | Что смотреть в Grafana |
|---|---|---|
| **Логи** | `spring.log` каждого экземпляра → Grafana Alloy → Loki | События по `service`, `instance`, `role` и поиск по `requestId`. |
| **Трассировки** | OpenTelemetry Java Agent → OTLP/gRPC → OpenTelemetry Collector → Tempo | Связанные HTTP- и JDBC-span, вложенные вызовы и длительность операций. `always_on` включает запись всех трассировок на стенде. |
| **Метрики** | Spring Boot Actuator и Micrometer → Prometheus. Опрос 12 экземпляров на `/internal/prometheus` каждые 5 с. | RPS, p95 времени ответа, доля 5xx, доля чтений, heap и история доступности целей опроса. |

`RequestCorrelationFilter` принимает корректный `X-Request-Id` или генерирует UUID. Фильтр возвращает этот ID клиенту, пишет его в лог и добавляет атрибут `modweave.request_id` на текущий серверный span. Java Agent передаёт W3C `traceparent` при исходящих HTTP-вызовах, чтобы серверные, клиентские и JDBC-span попали в одну трассировку. При активной трассировке API возвращает `X-Trace-Id`. В Grafana поле `TraceID` в логе Loki открывает трассировку в Tempo. [Фильтр корреляции](../services/common/src/main/kotlin/RequestCorrelationFilter.kt#L15) · [Конфигурация Alloy](../docker/monitoring/lab6.alloy) · [Collector](../docker/monitoring/otel-collector.yaml) · [Prometheus](../docker/monitoring/prometheus-lab6.yaml) · [Связь Loki с Tempo](../docker/monitoring/provisioning-lab6/datasources/local.yaml#L10)

`/health` проверяет, что NGINX отвечает. `/ready` проверяет доступность маршрута до Identity и готовность самого Identity, Catalog и Community через выбранные экземпляры. Readiness каждого сервиса проверяет соединение с PostgreSQL и `PING` Redis. Сигнал `up` в Prometheus относится к успешности сбора метрик конкретного экземпляра. [Проверка gateway](../services/identity/src/main/kotlin/IdentityApplication.kt#L44) · [Проверка зависимостей](../services/common/src/main/kotlin/SelfReadinessController.kt#L14)

## 4. Балансировка и репликация из лабораторной №5

У каждого сервиса четыре экземпляра. Три основных экземпляра подключаются к primary PostgreSQL, четвёртый обслуживает зеркало и подключается к standby. Всего работает 12 процессов приложения и два узла PostgreSQL.

| Запрос | Как проходит | Где выполняется чтение или запись |
|---|---|---|
| Безопасное чтение на основном адресе | NGINX выбирает `*-1`, `*-2` или `*-3` в соотношении **2:1:1** | PostgreSQL primary, доменный кэш Redis для операций, на которых он настроен. |
| Безопасное чтение на `/mirror/` | Основной NGINX передаёт запрос в `mirror-web`, тот выбирает `*-mirror` | PostgreSQL standby. Доменный Redis-кэш зеркальных экземпляров отключён, чтобы результат отражал состояние реплики. |
| Изменения на обоих адресах | NGINX, который обслуживает выбранный адрес, направляет запрос напрямую на `*-1` нужного сервиса | PostgreSQL primary под writer-ролью. |
| GET или HEAD к `/files/…` | Направляется в `catalog-1` на обоих адресах | Primary. Обработчик скачивания может увеличить счётчик в БД. |

`mirror-web` задаёт `X-Forwarded-Prefix: /mirror`. Spring учитывает его при формировании `Location` и ссылок. Для вложенных чтений из зеркального контекста флаг `X-Read-Replica` направляет вызовы Catalog и Community на зеркало. Запросы актуальных ролей идут к основным экземплярам Identity, чтобы отзыв прав вступал в силу независимо от задержки WAL. [Маршрутизация и upstream](../docker/nginx/lab6.conf.template#L33) · [Внутренний роутинг](../docker/nginx/lab6.conf.template#L184) · [Счётчик скачиваний](../layers/domain/src/main/kotlin/file/FileDownloadService.kt#L23)

Реплика инициализируется с помощью `pg_basebackup` и запускается как `hot_standby`. Затем она асинхронно получает и применяет WAL, журнал изменений PostgreSQL. На primary настроен физический слот `mirror_slot`, который удерживает WAL, пока реплика его догоняет, в пределах настроенного лимита. После фиксации транзакции данные уже доступны в primary. Зеркало увидит изменение после применения соответствующей записи WAL. Catalog и `catalog-mirror` используют один SeaweedFS для файлов. [Инициализация реплики](../docker/postgres/replica.sh) · [Настройка слота](../docker/postgres/bootstrap-lab6.sh#L31) · [Стенд Compose](../compose.lab6.yaml)

У режима чтения три уровня защиты.

- На уровне HTTP экземпляр reader возвращает `405` при попытке выполнить изменение.
- На уровне PostgreSQL reader-роль не имеет прав на изменение таблиц. При проверке после отключения настройки транзакции read-only команда записи получила SQLSTATE `42501`.
- На уровне физической standby запись запрещена даже административной роли. Проверка получила SQLSTATE `25006`.

Приёмка временно ставит применение WAL на паузу и создаёт категорию через зеркало. Запись выполняет writer. Основной адрес сразу показывает новую категорию, зеркало возвращает `404`. После возобновления скрипт ждёт нужную позицию в журнале, LSN, и проверяет `200` на зеркале. **502,21 мс** в сохранённом прогоне — время от команды возобновления до подтверждённой видимости, включая команды Compose, опрос LSN и HTTP-проверку. [Защита read-only](../layers/api/src/main/kotlin/config/InstanceAccessFilter.kt#L13) · [Тест репликации](../scripts/check-lab6.py#L107) · [Измерение](lab6-results/acceptance.json)

## 5. Тайм-ауты, ограниченные повторы и идемпотентность

### Повторы между сервисами

`ServiceHttpClient` выполняет только GET. Установлены тайм-ауты 1 с на подключение и 2 с на чтение, до трёх попыток всего. Между попытками паузы 100 и 200 мс. Новый запрос делается после сетевой ошибки или `5xx`. Ответы `4xx`, включая `404`, обрабатываются сразу. Внутренний NGINX использует `proxy_next_upstream off`, поэтому число попыток задаёт вызывающий сервис. Readiness делает одну попытку на каждую проверяемую зависимость. [Код повторов](../services/common/src/main/kotlin/ServiceHttpClient.kt#L27) · [Настройки внутреннего прокси](../docker/nginx/lab6.conf.template#L192)

### Как повтор POST не создаёт вторую запись

Community поддерживает необязательный `Idempotency-Key` для форм `application/x-www-form-urlencoded` на двух маршрутах v2, `POST /api/v2/comments` и `POST /api/v2/collections`. Клиент может повторно отправить тот же запрос с тем же ключом, если потерял ответ. Область ключа включает имя аккаунта, публичный префикс и путь. Поэтому один ключ на основном адресе и на зеркале обрабатывается в двух отдельных областях.

1. `IdempotencyFilter` проверяет ключ, считывает тело формы (до 64 КиБ) и считает SHA-256 по исходным байтам тела и строке запроса при её наличии.
2. `IdempotencyExecutor` открывает транзакцию и резервирует пару `(scope, request_key)` в таблице `idempotency_requests`. Составной первичный ключ и блокировка PostgreSQL обеспечивают порядок при конкурентных запросах.
3. Первый успешный запрос сохраняет мутацию и ответ в одной транзакции. Сохраняются статус, тело и нужные заголовки, включая `Location`. При ошибке изменения и резервирование ключа откатываются.
4. Повтор с тем же отпечатком возвращает тот же результат и `Idempotency-Replayed: true`. Валидный запрос с изменённым телом или строкой запроса и тем же ключом получает `409 Conflict`.

Обработка идемпотентности работает после аутентификации. Для этих маршрутов OpenAPI пока не описывает заголовки идемпотентности. [Фильтр и транзакция](../services/common/src/main/kotlin/Idempotency.kt#L33) · [Таблица ключей](../sql/lab6-idempotency.sql)

### Что происходит при отказе Identity

Скрипт останавливает `identity-1`, `identity-2`, `identity-3` и отправляет авторизованный POST создания подборки. Community не может загрузить аккаунт и после трёх попыток возвращает `503 Service Unavailable` с `Retry-After: 1`. Ошибка возникает при аутентификации, поэтому запись в БД не появляется. Гостевой GET категорий остаётся доступен, потому что для запроса без токена не нужна проверка аккаунта. `/ready` выдаёт `503`. После запуска Identity POST завершается успешно, `/ready` снова возвращает `200`. История Prometheus показывает переход `1 → 0 → 1` для всех трёх остановленных экземпляров. [Обработчик 503](../layers/api/src/main/kotlin/security/BearerProblemHandler.kt#L26) · [Сценарий отказа](../scripts/check-lab6.py#L205) · [История доступности](lab6-results/availability-history.json)

## Запуск и демонстрация

Для запуска нужны Docker Compose v2, Python **3.12+**, OpenSSL и свободный порт 80. Рекомендуется около 8 ГБ памяти для Docker. Если порт занят стендом №5, остановите его командой `docker compose -f compose.lab5.yaml stop`. Лабораторная №6 использует отдельный Compose-проект и собственные volumes.

```sh
python3 scripts/setup-lab6.py
docker compose -f compose.lab6.yaml up -d --build --wait
python3 scripts/check-lab6.py
```

Скрипт приёмки создаёт временные данные, проверяет штатные сценарии через оба адреса, на время останавливает Identity и пересоздаёт `community-3`. После прогона результаты доступны в `build/lab6/`. Для быстрого просмотра балансировки и состояния стенда используйте команды ниже.

```sh
docker compose -f compose.lab6.yaml ps
curl -fsS http://localhost/ready
curl -fsS http://localhost/mirror/ready
for i in $(seq 1 8); do
  curl -fsS -D - -o /dev/null http://localhost/api/v2/categories |
    grep -i '^X-ModWeave-Instance:'
done
curl -fsS -D - -o /dev/null http://localhost/mirror/api/v2/categories |
  grep -i '^X-ModWeave-Instance:'
```

На основном адресе в заголовке `X-ModWeave-Instance` видны три экземпляра Catalog. На зеркале категории читает `catalog-mirror`. Для демонстрации трассировки откройте **Explore** в Grafana и выберите Loki. Подставьте `monitoring.request_id` из `build/lab6/acceptance.json` в запрос `{application="modweave"} |= "requestId=<ID запроса>"`, затем откройте `TraceID` из найденной записи. Имя пользователя Grafana берётся из `SERVICE_USER`, пароль из `GRAFANA_PASSWORD` в локальном `.env`. [Дашборд ModWeave — Lab 6](http://localhost/monitoring/d/modweave-lab6)

В сохранённом прогоне 29.11.2026 прошли **83 Gradle-теста и 494 проверки стенда**, в том числе все 39 операций OpenAPI на обоих адресах. Каждый сервис распределил 80 чтений как **40/20/20**. Запрос записи при отказе Identity завершился за **3,369 с**. Трассировка комментария содержала **40 span** всех трёх сервисов с общим request ID в серверных span. На чистом стенде 02.12.2026 повторно прошли 83 теста и 494 проверки. [Тесты Gradle](lab6-results/tests.log) · [Лог приёмки](lab6-results/acceptance.log) · [Сводка](lab6-results/acceptance.json)

**Известное ограничение.** Community передаёт все ID модов подборки в query-строке внутреннего GET, а затем применяет пагинацию к полученным опубликованным модам. В дополнительной проверке подборка из 240 модов с ID длиной 50 символов дала `414 URI Too Long` на обоих адресах даже при `page=0&size=10`. Подборка из 10 модов вернула `200`. Для исправления нужен межсервисный запрос с ограниченным объёмом данных за вызов и сохранением порядка элементов, фильтрации по видимости и правильного `totalElements`. [Код чтения подборки](../services/common/src/main/kotlin/RemoteQueries.kt#L41)

