# CV Match — рабочее окружение

## 1. Что здесь есть и чего нет

Сейчас запускается только база данных PostgreSQL 16.4 (сервис `db`).
Приложения пока нет: каталоги `backend/` (будущий Java-сервис),
`frontend/` (React + VKUI) и `ds/` (сервис модели) содержат только README.
Dockerfile и код приложения появятся на следующих занятиях.

## 2. Что нужно установить

Git, Docker Desktop с Docker Compose. Команды выполняются в Bash
(в Windows — Git Bash). Проверка версий:

```bash
git --version
docker --version
docker compose version
docker info
```

Все четыре команды завершаются без ошибок.

## 3. Как создать локальные настройки

Из корня рабочей копии:

```bash
cp .env.example .env
```

Файл `.env` не попадает в Git. В нём можно поменять пароль
(`POSTGRES_PASSWORD`) и внешний порт (`POSTGRES_PORT`, если 55432 занят).
Имена переменных менять нельзя — их читает `compose.yaml`.

Если эти переменные уже заданы в текущей сессии терминала, Compose возьмёт
их вместо значений из `.env`. Перед запуском уберите их:

```bash
unset POSTGRES_DB POSTGRES_USER POSTGRES_PASSWORD POSTGRES_PORT
```

## 4. Как проверить конфигурацию

```bash
docker compose --env-file .env config --quiet
docker compose --env-file .env config --services
docker compose --env-file .env config --images
docker compose --env-file .env config --volumes
```

Ожидаемо: первая команда ничего не выводит (код возврата 0), затем
`db`, `postgres:16.4`, `postgres_data`. Полный `config` без `--quiet`
не публикуйте — он печатает пароль.

## 5. Как запустить базу

Выполните команды из корня рабочей копии:

```bash
docker compose --env-file .env up -d --wait --wait-timeout 120 db
```

Команда возвращает управление, когда сервис перешёл в состояние `(healthy)`.
Для проверки состояния:

```bash
docker compose --env-file .env ps
```

В колонке состояния должно быть `Up ... (healthy)`. Статус `Up` без
`(healthy)` означает, что контейнер запущен, но база ещё не готова.
Если ваша версия Compose не поддерживает ключ `--wait`, запустите сервис
без него и повторяйте `ps` каждые несколько секунд, пока не появится `(healthy)`:

```bash
docker compose --env-file .env up -d db
docker compose --env-file .env ps
```

## 6. Как проверить, что база работает

```bash
docker compose --env-file .env ps
docker compose --env-file .env port db 5432
docker compose --env-file .env exec -T db sh -c 'PGPASSWORD="$POSTGRES_PASSWORD" psql -h 127.0.0.1 -U "$POSTGRES_USER" -d "$POSTGRES_DB" -tAc "SELECT 1;"'
```

Ожидаемо: состояние `(healthy)`; адрес начинается с `127.0.0.1:`;
последняя команда выводит одну строку `1`. Пароль берётся из переменных
внутри контейнера и в вывод не попадает.

Если состояние стало `unhealthy`, смотрите журнал:

```bash
docker compose --env-file .env logs db
```

## 7. Как остановить

```bash
docker compose --env-file .env down
```

Контейнер удаляется, том `postgres_data` с данными сохраняется.
`docker compose --env-file .env down -v` удаляет и том вместе с данными —
только осознанно, когда нужна пустая база (например, после смены пароля
в `.env`) и причина ошибки уже найдена в `logs db`.

## 8. Типовые ошибки

| Симптом | Причина | Что сделать |
|---|---|---|
| `required variable POSTGRES_DB is missing a value` | Нет файла `.env` или в нём нет переменной | `cp .env.example .env` |
| `no such service: DB` | Имя сервиса набрано не в том регистре | Использовать `db` во всех командах |
| `SELECT 1` не проходит при статусе `Up` | База ещё инициализируется | Дождаться `(healthy)` в `ps`, затем повторить запрос |
| `port is already allocated` | Порт 55432 занят другим контейнером или PostgreSQL | Остановить другой проект или задать другой `POSTGRES_PORT` в `.env` |
| `bind: An attempt was made to access a socket in a way forbidden by its access permissions` (Windows) | Порт попал в диапазон, зарезервированный Windows (служба winnat / Hyper-V) | В PowerShell от администратора: `net stop winnat`, затем `net start winnat`; либо задать другой `POSTGRES_PORT` в `.env` |
| `password authentication failed` | Пароль в `.env` изменён после первого запуска | Проверить `logs db`; затем `down -v` и повторный запуск (данные будут удалены) |
| Запуск идёт с чужими значениями | Переменные экспортированы в оболочке | Выполнить `unset` из раздела 3 |
| `.env` виден в `git status` | Нет правила в `.gitignore` | Проверить `.gitignore` и `git check-ignore -v -- .env` |

## 9. Ограничения по данным

Используются только синтетические значения курса. Реальные резюме
и персональные данные нельзя помещать в репозиторий, папку проекта,
логи и скриншоты.
