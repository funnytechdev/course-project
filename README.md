# CV Match — рабочее окружение

## 1. Что здесь есть и чего нет

Состояние после занятия 2: запускаются база PostgreSQL 16.4 (сервис `db`)
и бэкенд на Java 25 / Spring Boot 4.1 (сервис `backend`, порт `127.0.0.1:8080`).

Бэкенд реализует шесть методов публичного контракта
[`contracts/public.openapi.json`](contracts/public.openapi.json):
вход, текущий пользователь, выход, создание анализа (загрузка резюме
и текст вакансии), список и просмотр своих анализов. Оценка пока случайная
(`random-v1`), как в эталоне курса. Подробности — в [`backend/README.md`](backend/README.md),
отчёт по занятию — в [`docs/lesson-02-report.md`](docs/lesson-02-report.md).

Чего здесь ещё нет: фронтенда (`frontend/`, занятие 3), сервиса модели
(`ds/`), регистрации, обновления токена, отложенной обработки анализа.

| Путь | Что это |
|---|---|
| `backend/` | Java-сервис: исходники, тесты, Gradle wrapper, Dockerfile |
| `contracts/` | OpenAPI-контракты: публичный API и сервис модели |
| `checks/lesson-02/` | проверка контракта, `smoke.sh`, коллекция `requests.http` |
| `testdata/` | синтетические резюме и вакансия |
| `docs/` | отчёт по занятию |

## 2. Что нужно установить

Git, Docker Desktop с Docker Compose, curl и Python 3 (только для проверки
контракта). Java и Gradle ставить не нужно: сборка и тесты идут внутри Docker.
Команды выполняются в Bash (в Windows — Git Bash). Проверка:

```bash
git --version
docker --version
docker compose version
docker info
curl --version
python3 --version   # в Windows может называться py -3 или python
```

Все команды завершаются без ошибок. Для коллекции запросов нужен IntelliJ IDEA
со встроенным HTTP Client (необязательно — то же проверяет `smoke.sh`).

## 3. Как создать локальные настройки

Из корня рабочей копии:

```bash
cp .env.example .env
```

Файл `.env` не попадает в Git. В нём можно поменять пароль базы
(`POSTGRES_PASSWORD`) и внешний порт базы (`POSTGRES_PORT`, если 55432 занят).
Имена переменных менять нельзя — их читает `compose.yaml`.
Необязательная переменная `SESSION_TTL` (по умолчанию `PT1H`) задаёт срок
жизни сеанса — укорачивайте её только чтобы вручную посмотреть ответ
`token_expired`.

Если эти переменные уже заданы в текущей сессии терминала, Compose возьмёт
их вместо значений из `.env`. Перед запуском уберите их:

```bash
unset POSTGRES_DB POSTGRES_USER POSTGRES_PASSWORD POSTGRES_PORT SESSION_TTL SCORE_SOURCE
```

## 4. Как проверить конфигурацию

```bash
docker compose --env-file .env config --quiet
docker compose --env-file .env config --services
docker compose --env-file .env config --volumes
python3 checks/lesson-02/contract_check.py
```

Ожидаемо: первая команда ничего не выводит (код возврата 0), затем
`db` и `backend`, затем `postgres_data`, затем
`contract check: PASS (shape only; runtime remains a separate check)`.
Полный `config` без `--quiet` не публикуйте — он печатает пароль.

## 5. Как собрать и запустить

```bash
docker compose --env-file .env build
docker compose --env-file .env up -d --wait --wait-timeout 120
docker compose --env-file .env ps
```

`build` собирает бэкенд и **прогоняет все тесты** (MockMvc и встроенный Tomcat
с фейковыми репозиториями, без базы): если тест упал, образ не собирается.
Первая сборка скачивает зависимости и идёт несколько минут.
`up --wait` возвращает управление, когда оба сервиса в состоянии `(healthy)`:
у `db` это `pg_isready`, у `backend` — `/usr/local/bin/probe` (запрос `GET /health`).
Схема базы применяется бэкендом при каждом старте (идемпотентно), поэтому
работает и на томе, оставшемся от занятия 1.

## 6. Как подготовить пользователей и проверить работу

Два учебных пользователя — `learner-a@example.invalid` и `learner-b@example.invalid` —
создаются командой (она один раз спросит пароль в скрытом вводе; пароль
общий для обоих, 12–72 байта, никуда не печатается):

```bash
docker compose --env-file .env run --rm backend seed
```

Ожидаемо: `Training users prepared; no values printed.` Повторный запуск
меняет пароль. Без терминала команда откажет (`interactive terminal required`);
для автоматизации можно передать пароль через переменную:
`SEED_PASSWORD=... docker compose --env-file .env run --rm -e SEED_PASSWORD backend seed`.

Проверка состояния и всех сценариев:

```bash
MSYS_NO_PATHCONV=1 docker compose --env-file .env exec -T backend /usr/local/bin/probe
curl -s http://127.0.0.1:8080/health
bash checks/lesson-02/smoke.sh
```

Ожидаемо: `probe=ok operation=health`, `{"status":"ok"}`, а `smoke.sh` спросит
пароли learner-a и learner-b (скрытый ввод), проверит коды ответов всех
сценариев занятия (вход, лимит попыток, отказ без токена и с истёкшим токеном,
чужой анализ, слишком большой файл, бинарный файл, файл без текста, повторный
анализ, выход) и закончит строкой `Итог: пройдено N, ошибок 0` с кодом 0.
`MSYS_NO_PATHCONV=1` нужен только в Git Bash на Windows, в других системах не мешает.

Коллекция для IntelliJ HTTP Client — [`checks/lesson-02/requests.http`](checks/lesson-02/requests.http).
Пароли для неё положите в `checks/lesson-02/http-client.private.env.json`
(образец — `http-client.private.env.json.example`; файл в `.gitignore`)
и выберите окружение `local`.

## 7. Как остановить

```bash
docker compose --env-file .env down
```

Контейнеры удаляются, том `postgres_data` с пользователями, сеансами
и анализами сохраняется.
`docker compose --env-file .env down -v` удаляет и том вместе с данными —
только осознанно, когда нужна пустая база (например, после смены пароля
в `.env`) и причина ошибки уже найдена в `logs db`.

## 8. Типовые ошибки

| Симптом | Причина | Что сделать |
|---|---|---|
| `required variable POSTGRES_DB is missing a value` | Нет файла `.env` или в нём нет переменной | `cp .env.example .env` |
| `no such service: DB` | Имя сервиса набрано не в том регистре | Использовать `db` и `backend` |
| `build` падает на `:test` | Не прошёл тест бэкенда | Прочитать вывод `FAILED` над ошибкой, исправить код, собрать снова |
| `backend` в `unhealthy` или перезапускается | База недоступна или неверный пароль в `.env` | `docker compose --env-file .env logs backend` |
| `exec: "C:/Program Files/Git/usr/local/bin/probe": ... no such file` | Git Bash подменил путь `/usr/local/bin/probe` | Добавить `MSYS_NO_PATHCONV=1` перед командой |
| `seed failed: interactive terminal required` | `run` запущен без терминала (`-T`, перенаправление ввода) | Запустить в обычном терминале или передать `SEED_PASSWORD` |
| `seed failed: training password length invalid` | Пароль короче 12 или длиннее 72 байт | Ввести пароль другой длины (кириллица — 2 байта на букву) |
| `401 invalid_login` при правильном пароле | `seed` не запускался или запускался с другим паролем | Повторить `seed` |
| `429 too_many_attempts` | 5 неудачных входов за 15 минут | Подождать столько секунд, сколько в `Retry-After` |
| `401 token_expired` | Сеанс старше `SESSION_TTL` | Войти заново |
| `port is already allocated` (8080 или 55432) | Порт занят другим процессом | Остановить его или задать другой `POSTGRES_PORT`; порт 8080 занят — освободить его |
| `bind: An attempt was made to access a socket in a way forbidden by its access permissions` (Windows) | Порт попал в диапазон, зарезервированный Windows (winnat / Hyper-V) | В PowerShell от администратора: `net stop winnat`, затем `net start winnat` |
| `password authentication failed` | Пароль в `.env` изменён после первого запуска | Проверить `logs db`; затем `down -v` и повторный запуск (данные будут удалены) |
| Запуск идёт с чужими значениями | Переменные экспортированы в оболочке | Выполнить `unset` из раздела 3 |
| `.env` или `http-client.private.env.json` виден в `git status` | Нет правила в `.gitignore` | Проверить `git check-ignore -v -- .env` |

## 9. Ограничения по данным

Используются только синтетические значения курса: резюме и вакансии из
`testdata/`, пользователи `@example.invalid`, учебные пароли. Реальные резюме
и персональные данные нельзя помещать в репозиторий, папку проекта, базу,
логи и скриншоты. Текст резюме хранится в базе (как в эталоне) и никогда не
возвращается API. Пароли, cookie `edu_session`, `.env` и
`http-client.private.env.json` не публикуются и не попадают в Git.
