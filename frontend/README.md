# Frontend / занятие 03

Это синтетический starter для автономного интерфейса. В занятии не запускаются
backend, PostgreSQL, DS и LLM; `frontend` работает на Promise-подменах.

Проверка из корня копии:

```bash
docker compose --env-file .env run --rm --no-deps --entrypoint npm frontend run typecheck
docker compose --env-file .env run --rm --no-deps --entrypoint npm frontend run build
```

Файлы `frontend/tests/` содержат примеры границ для следующего шага; этот starter проверяет только конфигурацию и сборку. Не запускайте Node/npm на host и не добавляйте `node_modules/` или `dist/` в Git.
