import { ApiError, parseRetryAfter } from '../src/api/apiError';
import { createHttpApi } from '../src/api/httpApi';
import { assert, deepEqual, equal } from './assert';

// Транспорт настоящего сервера на подставном fetch: адреса, cookie-режим и разбор
// тела ошибки {error:{code,message,field,request_id}} в ApiError.

interface Call {
  url: string;
  init: RequestInit;
}

function fakeFetch(respond: (call: Call) => Response | Promise<Response>) {
  const calls: Call[] = [];
  const fetchImpl = async (input: RequestInfo | URL, init?: RequestInit) => {
    const call = { url: String(input), init: init ?? {} };
    calls.push(call);
    return respond(call);
  };
  return { calls, fetch: fetchImpl as typeof fetch };
}

const json = (status: number, body: unknown, headers: Record<string, string> = {}) =>
  new Response(JSON.stringify(body), { status, headers: { 'Content-Type': 'application/json', ...headers } });

async function failure(action: () => Promise<unknown>): Promise<ApiError> {
  try {
    await action();
  } catch (error) {
    assert(error instanceof ApiError, 'отказ приходит как ApiError');
    return error as ApiError;
  }
  throw new Error('Проверка не пройдена: ожидался отказ');
}

// Успешный вход: тот же адрес, cookie отправляется браузером (same-origin), тело — JSON.
{
  const { calls, fetch } = fakeFetch(() => json(200, { user_id: '1', email: 'learner-a@example.invalid' }));
  const api = createHttpApi({ fetch });
  const user = await api.login({ email: 'learner-a@example.invalid', password: 'synthetic-password' });
  equal(user.user_id, '1', 'пользователь из ответа');
  equal(calls[0].url, '/api/v1/auth/login', 'путь из контракта, базовый адрес пуст');
  equal(calls[0].init.method, 'POST', 'метод POST');
  equal(calls[0].init.credentials, 'same-origin', 'cookie сеанса отправляется (тот же адрес)');
  deepEqual(JSON.parse(String(calls[0].init.body)), { email: 'learner-a@example.invalid', password: 'synthetic-password' }, 'тело входа');
}

// Другой базовый адрес — credentials: include.
{
  const { calls, fetch } = fakeFetch(() => json(200, { items: [] }));
  const api = createHttpApi({ baseUrl: 'http://127.0.0.1:8080/', fetch });
  await api.listAnalyses();
  equal(calls[0].url, 'http://127.0.0.1:8080/api/v1/analyses', 'базовый адрес без двойного слеша');
  equal(calls[0].init.credentials, 'include', 'для другого адреса cookie включается явно');
}

// Тело ошибки сервера разбирается целиком.
{
  const { fetch } = fakeFetch(() =>
    json(401, { error: { code: 'token_expired', message: 'Session expired; sign in again', field: null, request_id: 'req-1' } }),
  );
  const error = await failure(() => createHttpApi({ fetch }).me());
  equal(error.status, 401, 'статус');
  equal(error.code, 'token_expired', 'код');
  equal(error.requestId, 'req-1', 'request_id');
  equal(error.isNetwork, false, 'это ответ сервера, а не сеть');
}

// error.field и 429 с Retry-After.
{
  const { fetch } = fakeFetch(() =>
    json(400, { error: { code: 'invalid_input', message: 'bad', field: 'vacancy_text', request_id: 'r' } }),
  );
  equal((await failure(() => createHttpApi({ fetch }).listAnalyses())).field, 'vacancy_text', 'поле ошибки');
  const limited = fakeFetch(() =>
    json(429, { error: { code: 'too_many_attempts', message: 'later' } }, { 'Retry-After': '900' }),
  );
  equal((await failure(() => createHttpApi({ fetch: limited.fetch }).login({ email: 'a@b', password: 'p' }))).retryAfterSeconds, 900, 'Retry-After в секундах');
}

// Нет сети: fetch отклоняется — статус 0, отдельный вид отказа.
{
  const { fetch } = fakeFetch(() => Promise.reject(new TypeError('Failed to fetch')));
  const error = await failure(() => createHttpApi({ fetch }).me());
  equal(error.isNetwork, true, 'нет сети распознаётся');
  equal(error.status, 0, 'статус 0');
}

// Ответ не JSON (страница прокси, пустое тело) — всё равно ApiError со статусом.
{
  const { fetch } = fakeFetch(() => new Response('<html>Bad gateway</html>', { status: 502 }));
  const error = await failure(() => createHttpApi({ fetch }).listAnalyses());
  equal(error.status, 502, 'статус 502 сохранён');
  equal(error.code, 'http_502', 'код по статусу');
  const ok = fakeFetch(() => new Response('not json', { status: 200 }));
  equal((await failure(() => createHttpApi({ fetch: ok.fetch }).me())).code, 'bad_response', '2xx без JSON — сбой, а не пустой успех');
}

// logout: 204 без тела.
{
  const { calls, fetch } = fakeFetch(() => new Response(null, { status: 204 }));
  await createHttpApi({ fetch }).logout();
  equal(calls[0].url, '/api/v1/auth/logout', 'путь выхода');
}

// createAnalysis без XMLHttpRequest (Node) — multipart через fetch с полями контракта.
{
  const { calls, fetch } = fakeFetch(() =>
    json(201, { analysis_id: '9', vacancy_text: 'v', created_at: '2026-01-01T00:00:00Z', score_source: 'random-v1', result: { score: 0 } }),
  );
  let uploaded = false;
  const created = await createHttpApi({ fetch }).createAnalysis(
    { resumeFile: new File(['synthetic'], 'cv.txt'), vacancyText: 'v' },
    { onUploaded: () => (uploaded = true) },
  );
  equal(created.result.score, 0, 'ноль — корректная оценка');
  equal(uploaded, true, 'сигнал «файл передан» приходит');
  const body = calls[0].init.body;
  assert(body instanceof FormData, 'тело — multipart/form-data');
  const form = body as FormData;
  equal((form.get('resume_file') as File).name, 'cv.txt', 'часть resume_file с именем файла');
  equal(form.get('vacancy_text'), 'v', 'часть vacancy_text');
  equal(calls[0].init.headers !== undefined && 'Content-Type' in (calls[0].init.headers as Record<string, string>), false, 'границу multipart выставляет браузер');
  equal(calls[0].url, '/api/v1/analyses', 'путь создания');
}

equal(parseRetryAfter('0'), 1, 'Retry-After не меньше секунды');
{
  const record = { analysis_id: '1', vacancy_text: 'v', created_at: '2026-01-01T00:00:00Z', score_source: 'score-v1' };
  for (const result of [undefined, {}, { score: null }, { score: '0' }, { score: 101 }, { score: 2.5 }]) {
    const invalid = { ...record, result };
    const detailApi = createHttpApi({ fetch: fakeFetch(() => json(200, invalid)).fetch });
    const listApi = createHttpApi({ fetch: fakeFetch(() => json(200, { items: [invalid] })).fetch });
    equal((await failure(() => detailApi.getAnalysis('1'))).code, 'invalid_analysis', 'битый detail');
    equal((await failure(() => listApi.listAnalyses())).code, 'invalid_analysis', 'битая запись истории');
    equal((await failure(() => detailApi.createAnalysis({ resumeFile: new File(['x'], 'r.txt'), vacancyText: 'v' }))).code,
      'invalid_analysis', 'битый ответ создания');
  }
}
equal(parseRetryAfter('abc'), null, 'нечитаемый Retry-After игнорируется');

{
  const { calls, fetch } = fakeFetch(() => json(502, { error: { code: 'dependency_failed' } },
    { 'X-Score-Failure': 'timeout', 'X-Correlation-Id': 'response-id' }));
  const api = createHttpApi({ fetch });
  const error = await failure(() => api.me());
  equal(error.scoreFailure, 'timeout', 'категория из заголовка');
  equal(error.requestId, 'response-id', 'идентификатор из заголовка');
  await failure(() => api.listAnalyses());
  const ids = calls.map(call => new Headers(call.init.headers).get('X-Correlation-Id'));
  assert(ids.every(id => id?.length === 36) && ids[0] !== ids[1], 'разные UUID на каждый запрос');
}
console.log('http_api_tests=PASS');
