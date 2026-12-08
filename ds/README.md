# Учебная модель

Compose запускает поставляемый курсом образ `edu-ds-score:1.0.0`. Backend передаёт два текста на `POST http://ds:8090/score` и записывает результат с источником `score-v1`. Образ загружается отдельно по инструкции в [README проекта](../README.md).

В [схеме из поставки](score/openapi.json) описаны `/health` и `/score`. Полный контракт вызова модели находится в [contracts/ds.openapi.json](../contracts/ds.openapi.json).
