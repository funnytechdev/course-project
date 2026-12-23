# CV Match — рабочее окружение

## 1. Что здесь есть и чего нет

После занятия 5 приложение использует четыре сервиса Docker Compose.
См. [отчёт о сквозной проверке](docs/lesson-05-report.md) и [границы MVP](product/mvp-brief.md).

| Сервис | Что это | Адрес |
|---|---|---|
| `db` | PostgreSQL 16.4 | `127.0.0.1:55432` |
| `ds` | Учебная модель `edu-ds-score:1.0.0` | `http://ds:8090` внутри Compose |
| `backend` | Java 25 / Spring Boot 4.1 — шесть методов публичного контракта [`contracts/public.openapi.json`](contracts/public.openapi.json) | `127.0.0.1:8080` |
| `frontend` | React 18 + VKUI 6 + MobX 6 на Vite: вход, загрузка резюме, история, результат | http://localhost:5173/ |

Фронтенд обращается к бэкенду через прокси Vite на том же адресе (`/api`, `/health`),
поэтому пропуск — HttpOnly-cookie сервера — работает без CORS. Может работать и без
бэкенда, на синтетической подмене (`VITE_API_MODE=mock`).
Новые сравнения получают балл от модели (`score-v1`). В истории старых записей указан источник случайного балла (`random-v1`). [Отчёт по экрану результата](docs/lesson-04-report.md).

Подробности: [`backend/README.md`](backend/README.md), [`frontend/README.md`](frontend/README.md),
отчёты — [`docs/lesson-02-report.md`](docs/lesson-02-report.md),
[`docs/lesson-03-report.md`](docs/lesson-03-report.md), таблицы состояний экранов —
[`docs/lesson-03-states.md`](docs/lesson-03-states.md).

Для сравнения нужен текст вакансии и файл резюме в формате TXT (UTF-8).

| Путь | Что это |
|---|---|
| `backend/` | Java-сервис: исходники, тесты, Gradle wrapper, Dockerfile |
| `frontend/` | React-приложение, тесты, Dockerfile |
| `contracts/` | OpenAPI-контракты: публичный API и сервис модели |
| `checks/lesson-02/` | проверка контракта, `smoke.sh`, коллекция `requests.http` |
| `checks/lesson-03/` | проверка совпадения пределов загрузки, учебная `fault-lab` |
| `testdata/` | синтетические резюме и вакансия |
| `docs/` | отчёты, таблицы состояний, протокол проверки на человеке |

## 2. Что нужно установить

Git, Docker Desktop с Docker Compose и curl. Java, Gradle, Node/npm и Python ставить
не нужно: сборка, тесты и проверки идут внутри Docker. Команды выполняются в Bash
(в Windows — Git Bash). Проверка:

```bash
git --version
docker --version
docker compose version
docker info
curl --version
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

| Переменная | Что задаёт |
|---|---|
| `RESUME_MAX_BYTES`, `RESUME_FORMATS` | предел и формат файла резюме — **один источник** для backend и frontend; должны совпадать с контрактом (проверка в разделе 4) |
| `VITE_API_MODE` | `http` — настоящий backend, `mock` — подмена в браузере |
| `VITE_API_BASE_URL` | пусто — тот же адрес, что у страницы |
| `API_PROXY_TARGET` | куда прокси Vite отправляет `/api` и `/health` (`http://backend:8080`) |
| `DB_HOST`, `DB_PORT` | адрес PostgreSQL для backend в сети Compose, по умолчанию `db:5432`. `POSTGRES_PORT` относится только к хосту |
| `DS_BASE_URL`, `DS_IMAGE`, `DS_TIMEOUT` | адрес без пути `http://ds:8090`, локальный образ `edu-ds-score:1.0.0`, лимит одной попытки `3s` |
| `CORS_ORIGINS` | список точных origin через запятую, без пути и звёздочек. По умолчанию пуст |
| `SESSION_TTL` (необязательно) | срок сеанса, по умолчанию `PT1H`; укорачивайте только чтобы вручную посмотреть «сессия истекла» |

Если `.env` создан на занятии 2, допишите в него новые строки из `.env.example`
(начиная с `RESUME_MAX_BYTES`), иначе `config` сообщит `RESUME_MAX_BYTES is required`.

Если эти переменные уже заданы в текущей сессии терминала, Compose возьмёт
их вместо значений из `.env`. Перед запуском уберите их:

```bash
unset POSTGRES_DB POSTGRES_USER POSTGRES_PASSWORD POSTGRES_PORT SESSION_TTL \
  DB_HOST DB_PORT DS_BASE_URL DS_IMAGE DS_TIMEOUT CORS_ORIGINS \
  RESUME_MAX_BYTES RESUME_FORMATS VITE_API_MODE VITE_API_BASE_URL API_PROXY_TARGET
```

## 4. Как проверить конфигурацию

```bash
docker compose --env-file .env config --quiet
docker compose --env-file .env config --services
docker compose --env-file .env config --volumes
MSYS_NO_PATHCONV=1 docker run --rm -v "$(pwd -W 2>/dev/null || pwd)":/repo:ro -w /repo \
  python:3.15.2-slim-trixie python -I checks/lesson-02/contract_check.py
MSYS_NO_PATHCONV=1 docker run --rm -v "$(pwd -W 2>/dev/null || pwd)":/repo:ro -w /repo \
  python:3.15.2-slim-trixie python -I checks/lesson-03/config_check.py
```

Ожидаемо: первая команда ничего не выводит (код возврата 0), затем `db`, `frontend`,
`backend`, `ds` (в любом порядке), затем `postgres_data`, затем
`contract check: PASS (shape only; runtime remains a separate check)` и
`config check: PASS (resume <= 131072 bytes, formats .txt everywhere)`.
Полный `config` без `--quiet` не публикуйте — он печатает пароль.
`pwd -W` даёт путь в виде Windows для Docker Desktop (в других системах сработает `pwd`).

## 5. Как собрать и запустить

Для полного стека нужен образ из поставки курса. Если вы получили архив, импортируйте его с помощью `docker load -i /путь/к/архиву.tar`. Перед запуском сверьте ID образа со значением из `.edu/seed.json` эталона.

```bash
expected=sha256:c11a7d648fe7ef800620dd83dcb12a18811d3d319f8256d085e4d292c863848a
test "$(docker image inspect --format '{{.Id}}' edu-ds-score:1.0.0)" = "$expected" &&
docker compose --env-file .env config --quiet &&
docker compose --env-file .env up -d --build --wait --wait-timeout 180 db ds backend frontend &&
docker compose --env-file .env ps &&
docker compose --env-file .env exec -T backend probe &&
docker compose --env-file .env exec -T backend probe -ds
```

`build` собирает бэкенд и **прогоняет все его тесты** (MockMvc и встроенный Tomcat
с фейковыми репозиториями, без базы), а фронтенд — проверяет, что он собирается:
если тест или сборка упали, образ не собирается. Первая сборка скачивает зависимости
и идёт несколько минут. `up --wait` возвращает управление, когда все четыре сервиса
в состоянии `(healthy)`: `db` — `pg_isready`, `backend` — `/usr/local/bin/probe`
(`GET /health`), `ds` — ответ модели на `/health`, `frontend` — ответ dev-сервера на `/`.

`probe` проверяет API и БД. `probe -ds` отдельно отправляет контрольную пару из
[score-controls.json](testdata/score-controls.json) и ожидает `probe=ok operation=score expected=100`.
Без поставки модели доступны вход, история и детали. Для этого запустите
`docker compose --env-file .env up -d --build --wait db backend frontend` и выполните seed из раздела 6.

Для прямого доступа к API задайте в `.env` значения `VITE_API_BASE_URL=http://127.0.0.1:8080`
и `CORS_ORIGINS=http://127.0.0.1:5173`, пересоздайте backend и frontend через `up -d --wait backend frontend`
и откройте http://127.0.0.1:5173/. Используйте одно имя хоста для cookie SameSite=Lax.
Для возврата к прокси очистите оба значения и повторите запуск.

### Изолированная приёмка

Скрипты создают собственные проекты с пустыми томами, выполняют seed и удаляют тестовые ресурсы.
Для Chromium нужен доступ к реестру Microsoft и PyPI при первой сборке. Команды запускаются из корня.

```bash
bash checks/lesson-04/check.sh
bash checks/lesson-05/check.sh fixture
# Только с проверенным образом курса
bash checks/lesson-05/check.sh course
MSYS_NO_PATHCONV=1 docker run --rm -v "$(pwd -W 2>/dev/null || pwd):/repo:ro" -w /repo \
  python:3.15.2-slim-trixie python -I checks/lesson-05/mvp_brief_check.py
```

`fixture` использует управляемые ответы Python. `course` сверяет ID и завершается с кодом 2
при отсутствии поставки. Для остановки и восстановления DS вручную добавьте `--manual`
после выбранного режима и выполните напечатанные команды во втором Git Bash из того же каталога.
Сценарий оставляет форму открытой и нажимает «Повторить» после восстановления.

Проверки фронтенда (backend и база для них не нужны):

```bash
docker compose --env-file .env run --rm --no-deps --entrypoint npm frontend run typecheck
docker compose --env-file .env run --rm --no-deps --entrypoint npm frontend run test:api
docker compose --env-file .env run --rm --no-deps --entrypoint npm frontend run test:store
docker compose --env-file .env run --rm --no-deps --entrypoint npm frontend run test
docker compose --env-file .env run --rm --no-deps --entrypoint npm frontend run build
```

Ожидаемо: `typecheck` без вывода, `mock_api_tests=PASS`, `candidate_store_tests=PASS`,
`npm test` — пять строк `…=PASS`, `build` — `✓ built in …`.

Учебная лаборатория `checks/lesson-03/fault-lab` — только в Docker: Python — официальным
образом `python`, Node — образом `frontend`:

```bash
MSYS_NO_PATHCONV=1 docker run --rm -v "$(pwd -W 2>/dev/null || pwd)/checks/lesson-03/fault-lab":/lab:ro -w /lab \
  python:3.15.2-slim-trixie python -I persistence.py
MSYS_NO_PATHCONV=1 docker compose --env-file .env run --rm --no-deps \
  -v "$(pwd -W 2>/dev/null || pwd)/checks/lesson-03/fault-lab":/lab:ro -w /lab --entrypoint node frontend selection.mjs
```

Ожидаемо: `OK` и `PASS: stale A–B–A and stale rejection reproduced; generation guard verified.`
Свои аналоги: тест бэкенда `ReadInvariantTest` (GET не пересчитывает оценку) и проверки
`sessionVersion`/`selectionVersion` в `frontend/tests`.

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

Проверка сервера:

```bash
MSYS_NO_PATHCONV=1 docker compose --env-file .env exec -T backend /usr/local/bin/probe
curl -s http://127.0.0.1:8080/health
curl -s http://127.0.0.1:5173/health
bash checks/lesson-02/smoke.sh
```

Ожидаемо: `probe=ok operation=health`, дважды `{"status":"ok"}` (второй — через прокси
фронтенда), а `smoke.sh` спросит пароли learner-a и learner-b (скрытый ввод), проверит
все сценарии занятия 2 и закончит строкой `Итог: пройдено N, ошибок 0` с кодом 0.
`MSYS_NO_PATHCONV=1` нужен только в Git Bash на Windows, в других системах не мешает.

Проверка интерфейса в браузере — откройте **http://localhost:5173/**:

1. Сначала на мгновение видно «Проверяем, выполнен ли вход…», затем форма входа.
2. Войдите как `learner-a@example.invalid` → «История анализов», пусто, кнопка «Загрузить резюме».
3. «Новый анализ»: ограничения файла видны до выбора; выберите PDF — ошибка у поля файла;
   выберите `testdata/resume.txt`, вставьте `testdata/vacancy.txt` → «Сравнить» →
   «Отправляем файл…», «Файл получен. Сравниваем…» → результат.
4. Обновите страницу результата. «К истории» открывает список, выбор записи возвращает тот же балл. Нажмите «Сравнить ещё раз», измените вакансию или подберите другое резюме, выберите TXT и нажмите «Сравнить».
5. Начните новый анализ, вставьте вакансию и обновите страницу: текст на месте, экран просит
   выбрать файл снова.
6. «Выйти» → форма входа.

Посмотреть «сессия истекла» вручную:

```bash
SESSION_TTL=PT1M docker compose --env-file .env up -d --wait backend
```

войдите, подождите больше минуты и выполните любое действие: вход с пояснением
«Сессия истекла…», после входа — то же место с сохранённым текстом. Вернуть как было:
`docker compose --env-file .env up -d --wait backend`.

Коллекция для IntelliJ HTTP Client — [`checks/lesson-02/requests.http`](checks/lesson-02/requests.http).
Пароли для неё положите в `checks/lesson-02/http-client.private.env.json`
(образец — `http-client.private.env.json.example`; файл в `.gitignore`)
и выберите окружение `local`. Протокол проверки на человеке —
[`docs/lesson-03-user-test.md`](docs/lesson-03-user-test.md).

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
| `RESUME_MAX_BYTES is required` | `.env` от занятия 2 без новых строк | Дописать строки из `.env.example` (раздел 3) |
| `config check: FAIL: resume size limit differs` | Предел в `.env.example` не совпадает с контрактом или запасными значениями | Привести к одному значению во всех названных местах |
| `no such service: DB` | Имя сервиса набрано не в том регистре | Использовать `db`, `backend`, `frontend` |
| `build` падает на `:test` | Не прошёл тест бэкенда | Прочитать вывод `FAILED` над ошибкой, исправить код, собрать снова |
| `build` падает на `npm run build` | Ошибка сборки фронтенда | `run --rm --no-deps --entrypoint npm frontend run typecheck` покажет место |
| `backend` в `unhealthy` или перезапускается | База недоступна или неверный пароль в `.env` | `docker compose --env-file .env logs backend` |
| На странице «У нас что-то сломалось, поэтому проверить вход не удалось» | Фронтенд в режиме `http`, а backend не запущен | `docker compose --env-file .env up -d --wait` или режим `VITE_API_MODE=mock` |
| Страница пишет «неверных настроек сборки» | В `.env` недопустимое `VITE_API_MODE` или `RESUME_*` | Исправить значение и `up -d frontend` |
| `exec: "C:/Program Files/Git/usr/local/bin/probe": ... no such file` | Git Bash подменил путь `/usr/local/bin/probe` | Добавить `MSYS_NO_PATHCONV=1` перед командой |
| `docker run -v` монтирует пустой каталог | Git Bash передал путь вида `/c/Users/...` | Использовать `$(pwd -W)` и `MSYS_NO_PATHCONV=1`, как в разделе 4 |
| `seed failed: interactive terminal required` | `run` запущен без терминала (`-T`, перенаправление ввода) | Запустить в обычном терминале или передать `SEED_PASSWORD` |
| `seed failed: training password length invalid` | Пароль короче 12 или длиннее 72 байт | Ввести пароль другой длины (кириллица — 2 байта на букву) |
| «e-mail или пароль не подходят» при правильном пароле | `seed` не запускался или запускался с другим паролем | Повторить `seed` |
| «Слишком много неудачных попыток» (429) | 5 неудачных входов за 15 минут | Подождать столько, сколько показано на экране |
| «Сессия истекла» | Сеанс старше `SESSION_TTL` | Войти заново — приложение вернёт на место |
| `port is already allocated` (5173, 8080 или 55432) | Порт занят другим процессом | Остановить его или задать другой `POSTGRES_PORT`; 5173 и 8080 — освободить |
| `bind: An attempt was made to access a socket in a way forbidden by its access permissions` (Windows) | Порт попал в диапазон, зарезервированный Windows (winnat / Hyper-V) | В PowerShell от администратора: `net stop winnat`, затем `net start winnat` |
| `password authentication failed` | Пароль в `.env` изменён после первого запуска | Проверить `logs db`; затем `down -v` и повторный запуск (данные будут удалены) |
| Запуск идёт с чужими значениями | Переменные экспортированы в оболочке | Выполнить `unset` из раздела 3 |
| `.env` или `http-client.private.env.json` виден в `git status` | Нет правила в `.gitignore` | Проверить `git check-ignore -v -- .env` |

## 9. Ограничения по данным

Используются только синтетические значения курса: резюме и вакансии из
`testdata/`, пользователи `@example.invalid`, учебные пароли. Реальные резюме
и персональные данные нельзя помещать в репозиторий, папку проекта, базу,
логи, скриншоты и записи экрана. Текст резюме хранится в базе (как в эталоне) и
никогда не возвращается API. Браузер хранит в `sessionStorage` вкладки только
черновик текста вакансии и последний экран (до выхода по кнопке или закрытия вкладки);
пароль, cookie и файл резюме туда не попадают. Пароли, cookie `edu_session`, `.env`,
`node_modules/`, `dist/` и `http-client.private.env.json` не публикуются и не попадают в Git.
