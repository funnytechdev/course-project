# Занятие 2 — методы сервера и авторизация: отчёт

Бэкенд курса написан на Java вместо Go. Принцип: **внешний контракт совместим с
эталоном `after-lesson-02`** (на нём строятся занятия 3–5 — фронтенд и модель),
а внутреннее устройство и качество — по требованиям лекций. Где лекция требует
больше, чем допускает контракт, контракт не ломается, а расхождение записано
ниже как сознательное ограничение.

## 1. Что реализовано

**Стек** (версии проверены 28.11.2026 по официальным источникам: Maven Central,
services.gradle.org, Docker Hub): Java 25 (Eclipse Temurin 25.0.5.1_2, JDK для сборки,
JRE для запуска), Spring Boot 4.1.3 — последний выпуск ветки 4.1.x (webmvc, jdbc с
`JdbcClient`), `spring-security-crypto` 7.1.3 только для BCrypt, без Spring Security,
драйвер PostgreSQL 42.7.14, Gradle 9.9.3 (wrapper, Groovy DSL, контрольная сумма
дистрибутива закреплена). Образы в Dockerfile закреплены по digest.

**Шесть методов контракта** — те же пути, поля и формы ответов, что в эталоне:
`POST /api/v1/auth/login`, `GET /api/v1/me`, `POST /api/v1/auth/logout`,
`POST` и `GET /api/v1/analyses`, `GET /api/v1/analyses/{analysis_id}`. Плюс `GET /health`
(200 / 503 `not_ready`) вне контракта, как в эталоне.

**Вход (требование 1).** BCrypt cost 10. Если пользователя нет, пароль всё равно
сверяется с фиктивным BCrypt-хэшем той же стоимости: одинаковые статус, тело и время
ответа для «нет пользователя» и «неверный пароль». Лимит неудачных попыток: 5 за
15 минут на аккаунт (e-mail без учёта регистра и пробелов) и 100 — на адрес клиента;
дальше 429 `too_many_attempts` с `Retry-After` в секундах, пароль во время блокировки
не проверяется, удачный вход сбрасывает счётчик. При входе сеанс из присланной
cookie отзывается (защита от фиксации сеанса).

**Сеансы.** Cookie `edu_session` (HttpOnly, SameSite=Lax, Path=/, Max-Age = сроку
сеанса) несёт 32 случайных байта; в таблице `sessions` хранится только SHA-256 и срок.
Сеансы переживают перезапуск бэкенда. Истёкшие записи хранятся ещё сутки, чтобы
отличать «истёк» от «не существует».

**Доступ (требование 2).** Один `AuthInterceptor` на `/api/v1/**`, кроме входа.
Нет cookie или неизвестная → 401 `unauthorized`; истёкшая → 401 `token_expired`
(cookie сбрасывается); чужой анализ → 403 `forbidden`; нет записи → 404 `not_found`;
неверный id → 400 `invalid_id`. Перехватчик срабатывает до чтения тела: multipart
разбирается лениво, уже в контроллере, поэтому анонимная загрузка отклоняется без разбора.

**Файл (требование 3).** Пределы — в настройках сервера (`cvmatch.upload.*` →
`spring.servlet.multipart.*`: файл 128 КиБ, тело 512 КиБ) и в контракте
(`x-max-file-bytes`, `x-max-request-bytes`, описания). Проверка до чтения целиком:
сначала `Content-Length`, затем Tomcat обрывает потоковый разбор на пределе
(проверено и для chunked-тела без длины), контроллер читает не больше «предел + 1» байт.
Тип — по содержимому: сигнатуры PDF, ZIP/DOCX/ODT, OLE/DOC, RTF, PNG/JPEG/GIF/RIFF,
gzip/7z/rar, ELF, байт NUL, невалидный UTF-8 и управляющие символы → 415
`unsupported_file`; имя, расширение и `Content-Type` части не учитываются. Пустой файл
или одни пробелы (включая NBSP и пробелы нулевой ширины) → 422 `empty_file`.
Сообщения 415/422 — словами пользователя.

**Ошибки (требование 4).** Одно тело у всех ответов не из 2xx:
`{"error":{"code","message","field","request_id"}}`. Так отвечают и наши обработчики,
и собственные 404/405/406/415 Spring (`ApiExceptionHandler`), и `/error`
(`JsonErrorController`), и ошибки самого Tomcat до Spring — битый percent-encoding,
`%2F`, слишком большие заголовки (`JsonErrorReportValve` вместо HTML-страницы Tomcat).
В каждом ответе `X-Request-ID` (равен `request_id`, попадает в логи) и
`Cache-Control: no-store`. Все предсказуемые вводы покрыты тестами и `smoke.sh`;
500 остаётся только для отказа базы или повреждённых данных в ней.

**Инфраструктура.** Из эталона перенесены `.edu/seed.json`, `checks/`, `contracts/`,
`testdata/`, `compose.yaml` (защита `db`). Бэкенд в compose — на `127.0.0.1:8080` с той же
защитой: `read_only`, `cap_drop: [ALL]`, `no-new-privileges`, `tmpfs /tmp`, healthcheck
через `/usr/local/bin/probe`. Схема применяется приложением при каждом старте —
идемпотентно, в одной транзакции под advisory lock (и, как в эталоне, через
`docker-entrypoint-initdb.d` на пустом томе). `docker compose run --rm backend seed` —
как в эталоне: один скрытый ввод пароля (или `SEED_PASSWORD`), 12–72 байта,
общий BCrypt-хэш для learner-a и learner-b.

**Тесты** (выполняются при `docker compose build`, без базы — MockMvc и встроенный
Tomcat с фейковыми репозиториями и управляемыми часами): 82 теста. Восемь негативных
случаев лекции (`LectureNegativeCasesTest`); удачный путь, лимит попыток 429, окно
блокировки, logout, неверный id 400, 404, битый JSON 400, форма multipart, ошибки Spring,
`X-Request-ID`, `/health` (`ApiBehaviourTest`); ошибки контейнера и потоковые пределы на
настоящем Tomcat (`RealTomcatTest`); жизненный цикл сеанса (`SessionLifecycleTest`, перенос
`TestSessionLifecycle`); seed (`SeedCommandTest`, перенос `TestSeedUsesOneSharedTrainingPassword`
и отказы); распознавание содержимого (`ResumeContentTest`, перенос
`TestScoreOnlyInputRejectsWhitespaceResume`).

**Коллекция и документы.** `checks/lesson-02/requests.http` (IntelliJ HTTP Client, пароли — в
игнорируемом `http-client.private.env.json`), `checks/lesson-02/smoke.sh` (curl, два cookie
jar, `read -s`, секреты не печатаются), корневой `README.md` (9 разделов), `backend/README.md`,
дополненный `contracts/public.openapi.json` (версия 1.1.0, только добавления).

## 2. Ответ сервера в восьми случаях лекции

Тела ниже сняты с работающего стека; `request_id` у каждого запроса свой.

| # | Случай | Запрос | Статус | Тело / заголовки |
|---|---|---|---|---|
| 1 | Неверный пароль | `POST /auth/login` с существующим e-mail | **401** | `{"error":{"code":"invalid_login","message":"Invalid login","field":null,"request_id":"…"}}` — совпадает с ответом для несуществующего пользователя во всём, кроме `request_id` |
| 2 | Без токена | `GET /me` без cookie (так же все защищённые методы) | **401** | `{"error":{"code":"unauthorized","message":"Valid session required","field":null,"request_id":"…"}}` |
| 3 | Истёкший токен | `GET /me` с cookie, срок сеанса прошёл | **401** | `{"error":{"code":"token_expired","message":"Session expired; sign in again","field":null,"request_id":"…"}}`, `Set-Cookie: edu_session=; Max-Age=0` |
| 4 | Чужой анализ | learner-b: `GET /analyses/{id}` анализа learner-a | **403** | `{"error":{"code":"forbidden","message":"Analysis belongs to another user","field":null,"request_id":"…"}}`; в списке learner-b этой записи нет |
| 5 | Файл больше предела | `resume_file` 200 КиБ (предел 128 КиБ) | **413** | `{"error":{"code":"invalid_file","message":"resume file too large","field":"resume_file","request_id":"…"}}`; тело больше 512 КиБ → 413 `payload_too_large` |
| 6 | Неподдерживаемый тип | PDF (`%PDF-1.7…`) с именем `resume.txt` и `Content-Type: text/plain` | **415** | `{"error":{"code":"unsupported_file","message":"Загрузите резюме текстовым файлом: обычный текст в кодировке UTF-8 (PDF, DOCX и картинки не поддерживаются).","field":"resume_file","request_id":"…"}}` |
| 7 | Файл без текста | пустой файл или только пробелы/переводы строк | **422** | `{"error":{"code":"empty_file","message":"В файле резюме нет текста. Загрузите файл, в котором есть текст резюме.","field":"resume_file","request_id":"…"}}` |
| 8 | Повторный запуск того же анализа | тот же `POST /analyses` ещё раз | **201** | новая запись: `{"analysis_id":"6",…,"result":{"score":72}}` после `{"analysis_id":"5",…}`, `Location: /api/v1/analyses/6` |

Случай 8 в варианте лекции должен возвращать уже существующую задачу (идемпотентный
повтор). Здесь он сознательно создаёт новую запись — см. раздел 4; тест
`repeatedAnalysisCreatesNewRecord` фиксирует именно это поведение.

Дополнительно (тоже проверяется тестами и `smoke.sh`): 5 неудачных входов → 429
`too_many_attempts`, `Retry-After: 900`; неверный id → 400 `invalid_id`; нет записи → 404
`not_found`; битый JSON → 400 `invalid_input`; неизвестный путь → 404 `not_found`, неверный
метод → 405 `method_not_allowed` с `Allow` (оба — от Spring, в том же теле); битый URI →
400 `invalid_request` (от Tomcat, в том же теле).

## 3. Отличия от эталона `after-lesson-02`

| Что | Эталон (Go) | Здесь | Почему |
|---|---|---|---|
| Чужой анализ | 404 (`absent and other owner indistinguishable`) | 403 `forbidden` | требование лекции; 404 остаётся для отсутствующей записи |
| Проверка типа файла | суффикс `.txt` в имени → иначе 415 | по содержимому; имя и `Content-Type` не важны | требование лекции; `resume.md` с текстом теперь принимается, PDF с именем `.txt` — нет |
| Пустой файл | 413 `invalid_file` (0 байт), 400 `invalid_input` (пробелы) | 422 `empty_file` в обоих случаях | требование лекции |
| Истёкший сеанс | 401 `unauthorized`, как и отсутствующий | 401 `token_expired` | требование лекции; статус тот же |
| Лимит попыток входа | нет | 429 `too_many_attempts` + `Retry-After` | требование лекции |
| Несуществующий пользователь | BCrypt не вызывается → ответ заметно быстрее | BCrypt по фиктивному хэшу | одинаковое время, нельзя перебирать e-mail |
| Тело ошибки | `{"error":{"code","message"}}` | + `field`, `request_id`; заголовок `X-Request-ID` | требование лекции; поля добавлены, не изменены |
| 404/405 фреймворка | текст `404 page not found` от Go mux | то же JSON-тело | требование лекции |
| Сеансы | в памяти процесса, теряются при перезапуске | в PostgreSQL, хранится SHA-256 токена | переживают перезапуск; утечка таблицы не даёт входа; нужны для `token_expired` |
| Схема БД | только `docker-entrypoint-initdb.d` (пустой том) | ещё и при каждом старте приложения | работает на старом томе; добавлена таблица `sessions` |
| `Content-Type` входа | ровно `application/json` | `application/json` с любыми параметрами (`; charset=utf-8`) | меньше ложных 415; код ответа тот же |
| Тело входа > 8 КиБ | 400 `invalid_input` | 413 `payload_too_large` | точнее; новый код у того же метода |
| `/me` после удаления пользователя | 500 `user_lookup_failed` | 401 `unauthorized`, сеанс отзывается | предсказуемый случай не должен давать 500 |
| NUL в `vacancy_text` | ошибка вставки в PostgreSQL → 500 | 400 `invalid_input` | то же |
| Ответ 201 | без `Location` | `Location: /api/v1/analyses/{id}` | добавленный заголовок |
| Бэкенд в compose | без ограничений, без healthcheck | `read_only`, `cap_drop ALL`, `no-new-privileges`, `tmpfs /tmp`, healthcheck через probe | по заданию, как у `db` |
| `created_at` | RFC 3339 с наносекундами Go | RFC 3339 (`ISO_INSTANT`), микросекунды PostgreSQL | один формат `date-time` |
| `seed` | README эталона говорит о двух вводах, код и тест — об одном | один ввод, как в коде и тесте эталона | поведение повторено по коду и тестам |

Всё, что добавлено к контракту, описано в `contracts/public.openapi.json` (версия 1.1.0).
Пути, методы, поля запросов, схемы ответов и существующие коды эталона не менялись;
`checks/lesson-02/contract_check.py` проходит без изменений.

## 4. Сознательные ограничения

Общая причина — **совместимость с контрактом курса для занятий 3–5**: фронтенд
(занятие 3) и подключение модели (занятия 4–5) строятся на контракте эталона —
ровно шесть методов, синхронное создание с результатом в ответе 201, схемы
`Analysis`/`Result` без дополнительных полей.

| Не сделано | Чего требует лекция | Почему нельзя сейчас |
|---|---|---|
| Отложенная задача: 202, метод состояния, идемпотентный повтор | `POST` отвечает 202 и ссылкой на задачу, повтор с тем же ключом возвращает ту же задачу | контракт: `POST /analyses` → 201 с `result`, «No automatic retries or idempotency guarantee»; метод состояния — седьмой метод. Поэтому случай 8 создаёт новую запись |
| Токен обновления | короткий access + долгий refresh | нужен отдельный метод обновления; в контракте только cookie-сеанс |
| Регистрация | метод создания пользователя | лишний метод; пользователи создаются `seed` |
| Удаление резюме | `DELETE` анализа и хранимого текста | лишний метод |
| Состояния «принят / разобран» | поле состояния у анализа | без отложенной обработки запись появляется только готовой; `Analysis` в контракте закрыт (`additionalProperties: false`) |
| Хранение файла на диске | файл в хранилище, в БД — ссылка | текст хранится в БД, как в эталоне; файл вообще не пишется на диск (multipart держится в памяти) |
| Поддержка PDF/DOCX | извлечение текста из документов | контракт и модель (занятие 4) принимают обычный текст; такие файлы получают понятный 415 |
| Осмысленная оценка | оценка моделью | контракт фиксирует `score_source: random-v1`; сервис модели подключается на занятии 4 через `ScoreCalculator` |

Прочие ограничения реализации:

- `request_id` у каждого ответа свой, поэтому тела «неверный пароль» и «нет пользователя»
  совпадают во всём, кроме него (тест и `smoke.sh` сравнивают без `request_id`).
- 403 для чужого анализа подтверждает, что запись с таким id существует; при
  последовательных id это позволяет узнать их количество. Так требует лекция.
- Счётчик неудачных входов хранится в памяти одного процесса и обнуляется при
  перезапуске; для нескольких экземпляров его нужно вынести в общее хранилище.
- Cookie без `Secure`, потому что стенд работает по http на `127.0.0.1`
  (включается `cvmatch.session.cookie-secure=true`).

## 5. Как проверено

На чистой сборке текущего коммита (Docker 29.9, Compose 5.7, Windows 11 + Git Bash):

| Шаг | Результат |
|---|---|
| `docker compose --env-file .env build` | `BUILD SUCCESSFUL`, все 82 теста зелёные |
| `docker compose --env-file .env up -d --wait` | `db` и `backend` — `(healthy)` |
| `docker compose --env-file .env run --rm backend seed` | `Training users prepared; no values printed.`; без терминала — `interactive terminal required`, код 1 |
| `docker compose --env-file .env exec -T backend /usr/local/bin/probe` | `probe=ok operation=health` |
| `bash checks/lesson-02/smoke.sh` | `Итог: пройдено 37, ошибок 0`, код 0 |
| `python3 checks/lesson-02/contract_check.py` | `contract check: PASS` |
| ручные проверки | `SESSION_TTL=PT3S` → `token_expired`; загрузка 3 МиБ с длиной и chunked → 413 в JSON |
