# Frontend — занятия 3–4

React 18 + VKUI 6 + MobX 6, сборка Vite 6, TypeScript 5.7. Версии закреплены
`package-lock.json` из материалов курса и не обновлялись. Node/npm на хосте не нужны:
всё выполняется в образе `frontend` (Node 22, закреплён по digest в `Dockerfile`).

Экраны: вход → история → новый анализ (загрузка резюме и текст вакансии) → результат.
Их состояния описаны до вёрстки в [`../docs/lesson-03-states.md`](../docs/lesson-03-states.md).

## Устройство

```
src/
  types/candidate.ts      контракт CandidateApi (поля как в contracts/public.openapi.json)
  resultCopy.ts           тексты оценки и истории, пояснения источников
  api/apiError.ts         ApiError: status (0 = нет сети), code, field, request_id, Retry-After
  api/mockApi.ts          createMockApi, MockApiError, failNext, expireSession — Promise-подмена
                          с теми же статусами и кодами, что у сервера; реэкспорт CandidateApi
  api/httpApi.ts          настоящий сервер: fetch с credentials, разбор тела ошибки,
                          загрузка через XMLHttpRequest (видно, когда файл уже отправлен)
  state/failures.ts       единый слой отказов: вид отказа + текст для человека
  state/formRules.ts      проверки формы до отправки (те же правила, что у сервера)
  state/candidateStore.ts CandidateStore: Screen, AsyncState и текст ошибки на операцию,
                          sessionVersion/selectionVersion, черновик и место в sessionStorage
  components/             LoginPanel, CreateAnalysisPanel, HistoryPanel, AnalysisDetailPanel,
                          ErrorMessage (role="alert") / Pending (role="status")
  app/App.tsx             выбор экрана по store.screen; старт — GET /me
  config.ts               настройки сборки (VITE_*)
tests/                    проверки API, состояния экранов, формы и обработки ошибок
```

`data-testid`: `email`, `password`, `login`, `resume-file`, `vacancy`, `create`,
`analysis-{id}`, а также `new-analysis`, `logout`, `score`.

## Настройки

Значения задаются в корневом `.env` (образец — `.env.example`) и передаются compose:

| Переменная | По умолчанию | Что делает |
|---|---|---|
| `VITE_API_MODE` | `http` в compose, `mock` без настроек | `http` — настоящий backend, `mock` — подмена в браузере |
| `VITE_API_BASE_URL` | пусто | пусто — тот же адрес через прокси Vite. Для другого origin задайте `CORS_ORIGINS` на backend, см. [запуск](../README.md) |
| `API_PROXY_TARGET` | `http://backend:8080` | куда прокси Vite отправляет `/api` и `/health`; в браузер не попадает |
| `RESUME_MAX_BYTES` → `VITE_RESUME_MAX_BYTES` | `131072` | предел файла; то же значение получает backend |
| `RESUME_FORMATS` → `VITE_RESUME_FORMATS` | `.txt` | допустимые расширения (сервер принимает только UTF-8 текст) |
| `VITE_MOCK_ANALYSIS_MS` | `1500` | только mock: сколько «идёт анализ», чтобы посмотреть длинное ожидание |

Совпадение пределов во всех местах проверяет `checks/lesson-03/config_check.py`
(см. корневой README, раздел 4). Предел текста вакансии — 20 000 символов, из контракта.

## Пропуск

На настоящем сервере пропуск — HttpOnly-cookie `edu_session`, которую выставляет и
сбрасывает сервер; JavaScript её не видит и не хранит. Все запросы идут на тот же адрес
(`127.0.0.1:5173`, прокси Vite), поэтому cookie уходит сама (`credentials: same-origin`).
В mock пропуск — просто переменная в памяти страницы: после перезагрузки нужно войти снова
(учебный пароль подмены — `synthetic-password`, подходит любой e-mail со знаком @).

## Проверки

Из корня репозитория:

```bash
docker compose --env-file .env build frontend
docker compose --env-file .env run --rm --no-deps --entrypoint npm frontend run typecheck
docker compose --env-file .env run --rm --no-deps --entrypoint npm frontend run test:api
docker compose --env-file .env run --rm --no-deps --entrypoint npm frontend run test:store
docker compose --env-file .env run --rm --no-deps --entrypoint npm frontend run test
docker compose --env-file .env run --rm --no-deps --entrypoint npm frontend run build
```

Ожидаемо: `typecheck` без вывода, `mock_api_tests=PASS`, `candidate_store_tests=PASS`,
`npm test` — пять строк `…=PASS` (два теста архива и `failure_layer_tests`,
`http_api_tests`, `form_rules_tests`), `build` — `✓ built in …`. Backend для этого не нужен.
Предупреждения `"use client" … was ignored` при сборке идут от пакета иконок VKUI и безвредны.

Запустить только интерфейс на подмене, без backend и базы:

```bash
VITE_API_MODE=mock docker compose --env-file .env up -d --wait frontend
```

и открыть http://localhost:5173/. Не запускайте Node/npm на хосте и не добавляйте
`node_modules/` или `dist/` в Git.
