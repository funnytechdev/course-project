# Backend — занятия 2–4

Java 25, Spring Boot 4.1.3 (webmvc + jdbc/`JdbcClient`), `spring-security-crypto`
только ради BCrypt (без Spring Security), PostgreSQL 16. Сборка — Gradle 9.9.3
через wrapper (Groovy DSL). Внешний контракт совместим с эталоном курса
`after-lesson-04` по шести операциям. Расширения описаны в [публичном контракте](../contracts/public.openapi.json).

## Методы

| Метод | Ответ | Ошибки |
|---|---|---|
| `GET /health` (вне контракта) | 200 `{"status":"ok"}` | 503 `not_ready` |
| `POST /api/v1/auth/login` | 200 `User` + cookie `edu_session` | 400 `invalid_input`, 401 `invalid_login`, 413, 415, 429 `too_many_attempts` |
| `GET /api/v1/me` | 200 `User` | 401 `unauthorized` / `token_expired` |
| `POST /api/v1/auth/logout` | 204, cookie сброшен | 401 |
| `POST /api/v1/analyses` (multipart `resume_file`, `vacancy_text`) | 201 `Analysis` с результатом, `Location` | 400, 401, 413 `invalid_file` / `payload_too_large`, 415 `unsupported_media_type` / `unsupported_file`, 422 `empty_file`, 502 `dependency_failed` |
| `GET /api/v1/analyses` | 200 `{"items":[...]}` новые сверху | 401 |
| `GET /api/v1/analyses/{analysis_id}` | 200 `Analysis` | 400 `invalid_id`, 401, 403 `forbidden`, 404 `not_found` |

Любой ответ не из 2xx — в том числе 404/405/406/415 самого Spring и ошибки
контейнера Tomcat (битый URI, слишком большие заголовки) — имеет одно тело:

```json
{"error":{"code":"forbidden","message":"Analysis belongs to another user","field":null,"request_id":"9b1c…"}}
```

`code` и `message` — как в эталоне (новые коды перечислены в контракте), `field` и
`request_id` — добавленные поля. Значение `request_id` совпадает с `X-Correlation-Id` и
`X-Request-ID`. Приоритет у первого валидного заголовка в этом порядке, затем у нового UUID.
Ответы содержат `Cache-Control: no-store`. При `502 dependency_failed` заголовок
`X-Score-Failure` уточняет причину для экрана. См. [диагностику](../docs/lesson-05-report.md).

## Как устроено

```
src/main/java/edu/cvmatch/
  CvMatchApplication   запуск API; аргумент `seed` — подготовка пользователей и выход
  config/              CvMatchProperties (все пределы), BCrypt/Clock, WebConfig (перехватчик),
                       TomcatConfig (JSON вместо HTML-страницы ошибок Tomcat)
  web/                 RequestIdFilter, ApiException (каталог ошибок), ApiErrorWriter,
                       ApiExceptionHandler, JsonErrorController (/error), JsonErrorReportValve
  auth/                AuthController, LoginService, LoginAttemptLimiter, SessionService,
                       AuthInterceptor — единственная проверка доступа, AuthenticatedUser
  analysis/            AnalysisController (multipart), ResumeContent (тип по содержимому),
                       AnalysisService (403/404), HttpScoreCalculator (score-v1)
  user/, health/, db/  JDBC-репозитории, /health, SchemaInitializer
  seed/                SeedCommand
src/main/resources/
  application.properties   пределы и настройки (комментарии внутри)
  db/schema.sql            идемпотентная схема: users, analyses, sessions
probe/                     /usr/local/bin/probe — проверка /health, с -ds — контроль POST /score
```

- **Вход.** BCrypt (cost 10). Для несуществующего e-mail BCrypt сверяется с фиктивным
  хэшем — тот же 401 `invalid_login`, то же тело и то же время. 5 неудачных попыток за
  15 минут на аккаунт (или 100 с одного адреса) → 429 `too_many_attempts` и `Retry-After`;
  пока действует блокировка, пароль не проверяется. При входе сеанс из присланной
  cookie отзывается.
- **Сеансы.** В cookie — 32 случайных байта (base64url), в таблице `sessions` — только их
  SHA-256 и срок. Сеансы переживают перезапуск бэкенда. Истёкшие строки хранятся ещё сутки,
  чтобы отличать `token_expired` от `unauthorized`; поэтому cookie получает
  `Max-Age` = срок сеанса плюс эти сутки (`PT1H` → `90000`): браузер присылает истёкшую cookie и видит `token_expired`.
  Действителен ли сеанс, решает только сервер по `expires_at`.
- **Доступ.** `AuthInterceptor` зарегистрирован на `/api/v1/**`, кроме входа. Он срабатывает
  раньше, чем читается тело запроса: multipart разбирается лениво, уже в контроллере.
- **Файл.** Пределы — в `application.properties` (`cvmatch.upload.*` → `spring.servlet.multipart.*`).
  Сначала проверяется `Content-Length`, затем Tomcat сам обрывает разбор на пределе, а
  контроллер читает не больше `предел + 1` байт. Тип определяется по байтам: сигнатуры
  PDF/ZIP(DOCX)/DOC/RTF/картинок/архивов, NUL, невалидный UTF-8, управляющие символы → 415;
  пустой файл или только пробелы (включая NBSP и пробелы нулевой ширины) → 422.
  Имя файла, расширение и `Content-Type` части игнорируются. Текст резюме хранится в БД
  и наружу не отдаётся.
- **Схема.** `SchemaInitializer` выполняет `db/schema.sql` при каждом старте в одной
  транзакции под advisory lock — безопасно на существующем томе и при параллельном `seed`.

## Настройки

Через переменные окружения (их передаёт `compose.yaml`):
`POSTGRES_DB`, `POSTGRES_USER`, `POSTGRES_PASSWORD` (обязательны), `DB_HOST`/`DB_PORT`
(по умолчанию `db:5432`), `SESSION_TTL` (ISO-8601, по умолчанию `PT1H`),
`DS_BASE_URL` (в Compose `http://ds:8090`), `DS_TIMEOUT` (3s), `CORS_ORIGINS`, `SEED_PASSWORD` (только для `seed`),
`RESUME_MAX_BYTES` (предел файла резюме в байтах; тот же из `.env` получает фронтенд,
совпадение с контрактом проверяет `checks/lesson-03/config_check.py`).
Остальные пределы — свойства `cvmatch.*` в `application.properties`.

## Тесты

Тесты не требуют Docker-базы: MockMvc и встроенный Tomcat поднимают весь стек Spring
(фильтр, перехватчик, обработчики ошибок) с фейковыми репозиториями в памяти и
управляемыми часами (`src/test/java/edu/cvmatch/support`).

- `LectureNegativeCasesTest` — восемь негативных случаев лекции;
- `ApiBehaviourTest` — удачный путь, лимит попыток, выход, неверный id, 404, битый JSON,
  форма multipart, ошибки самого Spring, `X-Request-ID`, `/health`;
- `RealTomcatTest` — ошибки уровня контейнера и потоковые пределы multipart на настоящем Tomcat;
- `SessionLifecycleTest`, `SeedCommandTest` (перенос тестов эталона), `ResumeContentTest`.
- `ReadInvariantTest` — GET и список возвращают сохранённую оценку и не вызывают оценщик
  (аналог `checks/lesson-03/fault-lab/persistence.py`).

Тесты выполняются при `docker compose build`. Отдельно, без локальной Java
(в Git Bash на Windows добавьте `MSYS_NO_PATHCONV=1` и путь `"$(cygpath -w "$PWD")"`):

```bash
cd backend
docker run --rm -v "$PWD":/src -v cvmatch-gradle-cache:/root/.gradle -w /src \
  eclipse-temurin:25.0.5.1_2-jdk-noble sh ./gradlew --no-daemon test
```

С установленным JDK 25 — просто `./gradlew test`.
