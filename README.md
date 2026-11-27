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

## 4. Как проверить конфигурацию

```bash
docker compose --env-file .env config
```

Команда печатает итоговую конфигурацию без ошибок и предупреждений
о незаданных переменных.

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

В колонке состояния должно быть `Up ... (healthy)`.
Если ваша версия Compose не поддерживает ключ `--wait`, запустите сервис
без него и повторяйте `ps`, пока не появится `(healthy)`:

```bash
docker compose --env-file .env up -d db
docker compose --env-file .env ps
```

## 6. Как проверить, что база работает

```bash
docker compose --env-file .env ps --services
docker compose --env-file .env images
docker volume ls
docker compose --env-file .env ps
docker compose --env-file .env port db 5432
docker compose --env-file .env exec db psql -U edu_user -d edu_course -c "SELECT 1;"
```

Ожидаемо: сервис `db`; образ `postgres 16.4`; том `cv-match_postgres_data`;
состояние `healthy`; адрес `127.0.0.1:55432`; запрос возвращает `1`.

## 7. Как остановить

```bash
docker compose --env-file .env down
```

Данные сохраняются в томе. `docker compose --env-file .env down -v`
удаляет и том вместе с данными — только когда нужна пустая база
(например, после смены пароля в `.env`).

## 8. Типовые ошибки

| Симптом | Причина | Что сделать |
|---|---|---|
| `port is already allocated` | Порт 55432 занят другим контейнером или PostgreSQL | Остановить другой проект или задать другой `POSTGRES_PORT` в `.env` |
| `password authentication failed` | Пароль в `.env` изменён после первого запуска | `down -v` и повторный запуск (данные будут удалены) |
| `variable is not set` | Нет файла `.env` | `cp .env.example .env` |
| `the input device is not a TTY` (Git Bash) | Терминал без TTY | Добавить `-T` после `exec` |
| `bind: An attempt was made to access a socket in a way forbidden by its access permissions` (Windows) | Порт попал в диапазон, зарезервированный Windows (служба winnat / Hyper-V) | В PowerShell от администратора: `net stop winnat`, затем `net start winnat`; либо задать другой `POSTGRES_PORT` в `.env` |
| `.env` виден в `git status` | Нет правила в `.gitignore` | Проверить `.gitignore` и `git check-ignore -v .env` |

## 9. Ограничения по данным

Используются только синтетические значения курса. Реальные резюме
и персональные данные нельзя помещать в репозиторий, папку проекта,
логи и скриншоты.
