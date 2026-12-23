import { ApiError, networkError } from '../src/api/apiError';
import { createMockApi, MockApiError } from '../src/api/mockApi';
import { CandidateStore, DRAFT_KEY, memoryStorage, PLACE_KEY, type StorageLike } from '../src/state/candidateStore';
import { SESSION_EXPIRED_MESSAGE } from '../src/state/failures';
import type { Analysis, CandidateApi } from '../src/types/candidate';
import { assert, equal } from './assert';

// Слой отказов store: 401 token_expired / 401 / 403 / 5xx / нет сети, возврат на место
// после входа и сохранение текста вакансии. Всё — на синтетических данных.

const EMAIL = 'learner-a@example.invalid';
const PASSWORD = 'synthetic-password';
const resume = () => new File(['Синтетическое резюме: TypeScript, React'], 'candidate.txt', { type: 'text/plain' });

const analysis = (id: string): Analysis => ({
  analysis_id: id,
  vacancy_text: `vacancy-${id}`,
  created_at: '2026-01-01T00:00:01.000Z',
  score_source: 'random-v1',
  result: { score: Number(id) },
});

const baseApi: CandidateApi = {
  login: async () => ({ user_id: '1', email: EMAIL }),
  me: async () => ({ user_id: '1', email: EMAIL }),
  logout: async () => undefined,
  createAnalysis: async () => analysis('7'),
  listAnalyses: async () => ({ items: [analysis('1')] }),
  getAnalysis: async (id: string) => analysis(id),
};

const fail = (status: number, code: string, extra: Partial<{ field: string; retryAfterSeconds: number }> = {}) =>
  new ApiError({ status, code, ...extra });

// Ждём, пока отработают микрозадачи (действия store, запущенные без await).
const settle = () => new Promise<void>((resolve) => setTimeout(resolve, 0));

async function loggedIn(api: CandidateApi, storage: StorageLike = memoryStorage()) {
  const store = new CandidateStore(api, { storage });
  await store.login(EMAIL, PASSWORD);
  await settle();
  return store;
}

// --- 401 token_expired на экране загрузки: вход с пояснением, затем возврат на место ---
{
  const storage = memoryStorage();
  let expired = true;
  const api: CandidateApi = {
    ...baseApi,
    createAnalysis: async () => {
      if (expired) throw fail(401, 'token_expired');
      return analysis('7');
    },
  };
  const store = await loggedIn(api, storage);
  store.openCreate();
  await store.chooseFile(resume());
  store.setVacancy('  Frontend-разработчик: React, TypeScript\n');
  const sent = await store.submitAnalysis();
  equal(sent, false, 'отправка с истёкшим пропуском не удалась');
  equal(store.screen, 'login', 'истёкший пропуск ведёт на вход');
  equal(store.user, null, 'пользователь сброшен до нового входа');
  equal(store.authNotice, SESSION_EXPIRED_MESSAGE, 'на входе объяснено, что сессия истекла');
  equal(store.authError, null, 'это пояснение, а не ошибка входа');
  equal(store.lastEmail, EMAIL, 'e-mail подставится в форму входа');
  equal(store.createState, 'idle', 'ожидание отправки снято');

  expired = false;
  await store.login(EMAIL, PASSWORD);
  await settle();
  equal(store.screen, 'create', 'после входа — снова экран загрузки');
  equal(store.vacancyText, '  Frontend-разработчик: React, TypeScript\n', 'текст вакансии сохранён без изменений');
  assert(store.resumeFile !== null, 'выбранный файл в той же вкладке не потерян');
  equal(store.canSubmit, true, 'можно сразу отправить снова');
  equal(await store.submitAnalysis(), true, 'повторная отправка проходит');
  equal(store.screen, 'detail', 'результат открыт');
  equal(storage.getItem(DRAFT_KEY), null, 'после отправки черновик удалён');
}

// --- 401 без пропуска на экране результата: вход, затем тот же результат ---
{
  let calls = 0;
  const api: CandidateApi = {
    ...baseApi,
    getAnalysis: async (id: string) => {
      calls += 1;
      if (calls === 1) throw fail(401, 'unauthorized');
      return analysis(id);
    },
  };
  const store = await loggedIn(api);
  await store.selectAnalysis('5');
  equal(store.screen, 'login', '401 без пропуска ведёт на вход');
  // Браузер выбрасывает cookie по Max-Age, поэтому истёкший сеанс часто приходит как «нет пропуска».
  equal(store.authNotice, SESSION_EXPIRED_MESSAGE, 'посреди работы «нет пропуска» объясняется как истёкшая сессия');
  await store.login(EMAIL, PASSWORD);
  await settle();
  equal(store.screen, 'detail', 'после входа — снова результат');
  equal(store.detail?.analysis_id, '5', 'та же запись');
}

// --- 403: остаёмся на месте с объяснением, сеанс не трогаем ---
{
  const api: CandidateApi = { ...baseApi, getAnalysis: async () => Promise.reject(fail(403, 'forbidden')) };
  const store = await loggedIn(api);
  await store.selectAnalysis('2');
  equal(store.screen, 'detail', '403 не уводит с экрана');
  equal(store.user?.user_id, '1', '403 не завершает сеанс');
  equal(store.detailState, 'error', 'у результата состояние ошибки');
  equal(store.detailFailureKind, 'forbidden', 'вид отказа — нет прав');
  assert(store.detailError?.includes('другому пользователю') === true, 'объяснено, почему нельзя открыть');
}

// --- 5xx и нет сети: разные сообщения, данные экрана сохраняются ---
{
  let mode: 'ok' | 'server' | 'network' = 'ok';
  const api: CandidateApi = {
    ...baseApi,
    listAnalyses: async () => {
      if (mode === 'server') throw fail(503, 'analysis_list_failed');
      if (mode === 'network') throw networkError(new TypeError('Failed to fetch'));
      return { items: [analysis('1')] };
    },
  };
  const store = await loggedIn(api);
  equal(store.items.length, 1, 'история загружена');
  mode = 'server';
  await store.loadHistory();
  equal(store.historyState, 'error', '5xx — ошибка истории');
  assert(store.historyError?.startsWith('У нас что-то сломалось') === true, '5xx — «у нас что-то сломалось»');
  equal(store.items.length, 1, 'ранее загруженный список не пропал (частичное состояние)');
  equal(store.screen, 'list', '5xx не уводит с экрана');
  mode = 'network';
  await store.loadHistory();
  assert(store.historyError?.startsWith('Нет связи с сервером') === true, 'нет сети — отдельное сообщение');
  assert(store.historyError?.includes('сломалось') === false, 'нет сети не выдаётся за сбой сервера');
}

// --- 413 / 415 / 422 и 400 с полем — сообщение у своего поля ---
{
  for (const [status, code] of [
    [413, 'invalid_file'],
    [413, 'payload_too_large'],
    [415, 'unsupported_file'],
    [422, 'empty_file'],
  ] as const) {
    const api: CandidateApi = { ...baseApi, createAnalysis: async () => Promise.reject(fail(status, code)) };
    const store = await loggedIn(api);
    await store.createAnalysis({ resumeFile: resume(), vacancyText: 'synthetic' });
    assert(store.createFieldErrors.resume_file !== undefined, `${status} ${code} — у поля файла`);
    equal(store.createError, null, `${status} ${code} — не общей ошибкой`);
    equal(store.screen, 'list', `${status} — экран не меняется`);
  }
  const api: CandidateApi = {
    ...baseApi,
    createAnalysis: async () => Promise.reject(fail(400, 'invalid_input', { field: 'vacancy_text' })),
  };
  const store = await loggedIn(api);
  await store.createAnalysis({ resumeFile: resume(), vacancyText: 'synthetic' });
  assert(store.createFieldErrors.vacancy_text !== undefined, 'error.field=vacancy_text — у поля вакансии');
  store.setVacancy('исправленный текст');
  equal(store.createFieldErrors.vacancy_text, undefined, 'ошибка поля уходит при правке');
}

// --- 429: время из Retry-After, вход недоступен до его конца ---
{
  let clock = 1_000_000;
  let loginCalls = 0;
  const api: CandidateApi = {
    ...baseApi,
    login: async () => {
      loginCalls += 1;
      throw fail(429, 'too_many_attempts', { retryAfterSeconds: 120 });
    },
  };
  const store = new CandidateStore(api, { storage: memoryStorage(), now: () => clock });
  await store.login(EMAIL, 'wrong-password');
  equal(store.loginFailureKind, 'rate-limited', 'вид отказа — лимит попыток');
  equal(store.loginWaitSeconds(), 120, 'ожидание взято из Retry-After');
  assert(store.authError?.includes('через 2 мин') === true, 'в тексте сказано, сколько ждать');
  equal(await store.login(EMAIL, PASSWORD), false, 'во время ожидания вход не отправляется');
  equal(loginCalls, 1, 'API не вызывался повторно');
  clock += 120_000;
  equal(store.loginWaitSeconds(), 0, 'после ожидания вход снова доступен');
}

// --- Текст вакансии переживает перезагрузку; файл нужно выбрать снова ---
{
  const storage = memoryStorage();
  const first = await loggedIn(baseApi, storage);
  first.openCreate();
  first.setVacancy('Вакансия: React, MobX, VKUI');
  // «Перезагрузка»: новый store с тем же sessionStorage, сеанс (cookie) ещё действует.
  const reloaded = new CandidateStore(baseApi, { storage });
  await reloaded.start();
  await settle();
  equal(reloaded.screen, 'create', 'после перезагрузки — тот же экран');
  equal(reloaded.vacancyText, 'Вакансия: React, MobX, VKUI', 'текст вакансии восстановлен');
  equal(reloaded.resumeFile, null, 'файл браузер не возвращает');
  equal(reloaded.needsFileAgain, true, 'экран просит выбрать файл снова');
  await reloaded.chooseFile(resume());
  equal(reloaded.needsFileAgain, false, 'после выбора файла просьба исчезает');

  // Другой пользователь в той же вкладке чужой черновик не получает.
  const other = new CandidateStore({ ...baseApi, me: async () => ({ user_id: '2', email: 'learner-b@example.invalid' }) }, { storage });
  await other.start();
  await settle();
  equal(other.vacancyText, '', 'черновик другого пользователя не показывается');
  equal(other.screen, 'list', 'и его место тоже');

  // Выход по кнопке стирает черновик и место.
  await reloaded.logout();
  equal(storage.getItem(DRAFT_KEY), null, 'выход удаляет черновик');
  equal(storage.getItem(PLACE_KEY), null, 'выход удаляет запомненное место');
}

// --- Старт: до ответа /me — только ожидание; истёкший пропуск — вход с пояснением ---
{
  let release!: () => void;
  const gate = new Promise<void>((resolve) => (release = resolve));
  const api: CandidateApi = {
    ...baseApi,
    me: async () => {
      await gate;
      throw fail(401, 'token_expired');
    },
  };
  const store = new CandidateStore(api, { storage: memoryStorage() });
  const started = store.start();
  equal(store.screen, 'starting', 'до ответа /me виден только экран проверки');
  equal(store.startState, 'loading', 'идёт проверка входа');
  release();
  await started;
  equal(store.screen, 'login', 'истёкший пропуск при старте — вход');
  equal(store.authNotice, SESSION_EXPIRED_MESSAGE, 'с пояснением про сессию');

  const fresh = new CandidateStore({ ...baseApi, me: async () => Promise.reject(fail(401, 'unauthorized')) }, { storage: memoryStorage() });
  await fresh.start();
  equal(fresh.screen, 'login', 'без пропуска — вход');
  equal(fresh.authNotice, null, 'первое открытие — без сообщений');

  const leftStorage = memoryStorage();
  leftStorage.setItem(PLACE_KEY, JSON.stringify({ owner: '1', value: { screen: 'create' } }));
  const returning = new CandidateStore({ ...baseApi, me: async () => Promise.reject(fail(401, 'unauthorized')) }, { storage: leftStorage });
  await returning.start();
  equal(returning.authNotice, SESSION_EXPIRED_MESSAGE, 'перезагрузка после истечения (cookie уже нет) — тоже пояснение');

  const offline = new CandidateStore({ ...baseApi, me: async () => Promise.reject(networkError()) }, { storage: memoryStorage() });
  await offline.start();
  equal(offline.screen, 'starting', 'без сети защищённый экран не показывается');
  assert(offline.startError?.startsWith('Нет связи') === true, 'и объяснено, что нет связи');
}

// --- Поздний отказ старого выбора не перезаписывает новый результат ---
{
  let rejectOld!: (error: unknown) => void;
  let calls = 0;
  const api: CandidateApi = {
    ...baseApi,
    getAnalysis: (id: string) => {
      calls += 1;
      if (calls === 1) return new Promise((_, reject) => (rejectOld = reject));
      return Promise.resolve(analysis(id));
    },
  };
  const store = await loggedIn(api);
  const old = store.selectAnalysis('1');
  await store.selectAnalysis('2');
  rejectOld(fail(500, 'analysis_lookup_failed'));
  await old;
  equal(store.detail?.analysis_id, '2', 'актуальный результат на месте');
  equal(store.detailError, null, 'устаревшая ошибка не показана');
}

// --- Mock отвечает теми же кодами, что сервер ---
{
  const api = createMockApi({ resumeMaxBytes: 32 });
  await api.login({ email: EMAIL, password: PASSWORD });
  const tooBig = new File(['x'.repeat(33)], 'big.txt');
  const pdf = new File(['%PDF-1.7 synthetic'], 'resume.txt');
  const blank = new File([' \n \n'], 'blank.txt');
  for (const [file, status] of [
    [tooBig, 413],
    [pdf, 415],
    [blank, 422],
  ] as const) {
    try {
      await api.createAnalysis({ resumeFile: file, vacancyText: 'synthetic' });
      assert(false, `ожидался отказ ${status}`);
    } catch (error) {
      assert(error instanceof MockApiError && error.status === status && error.field === 'resume_file', `mock: ${status} у resume_file`);
    }
  }
  api.expireSession();
  try {
    await api.listAnalyses();
    assert(false, 'ожидался 401');
  } catch (error) {
    assert(error instanceof MockApiError && error.code === 'token_expired', 'mock: истёкший сеанс — token_expired');
  }
  try {
    await api.me();
    assert(false, 'ожидался 401 после истечения');
  } catch (error) {
    assert(error instanceof MockApiError && error.code === 'unauthorized', 'mock: после истечения сеанса нет');
  }
}

for (const [reason, hint] of [
  ['timeout', 'дождаться'], ['invalid_response', 'прочитать'], ['unavailable', 'временно недоступен'],
  ['incomplete_response', 'неполный результат'], [null, 'не ответил корректно'],
  ['other', 'не ответил корректно'], ['network', 'проверьте историю'],
] as const) {
  const requestId = 'synthetic-request';
  const error = reason === 'network' ? networkError(undefined, requestId)
    : new ApiError({ status: 502, code: 'dependency_failed', scoreFailure: reason, requestId });
  const store = await loggedIn({ ...baseApi, createAnalysis: async () => { throw error; } });
  store.openCreate();
  await store.chooseFile(resume());
  store.setVacancy('Java');
  await store.submitAnalysis();
  assert(store.createError?.includes(hint) === true && store.createError.includes(requestId), 'причина и номер обращения');
  equal(store.createPhase, 'idle', 'ожидание завершено');
  equal(store.canSubmit, true, 'форма готова к ручному повтору');
}
console.log('failure_layer_tests=PASS');
