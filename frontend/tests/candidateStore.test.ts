import { CandidateStore } from '../src/state/candidateStore';
import type { CandidateApi } from '../src/api/mockApi';
import { assert, equal } from './assert';

// Отложенный Promise позволяет проверить защиту от позднего ответа.
const deferred = <T>() => {
  let resolve!: (value: T) => void;
  let reject!: (error: unknown) => void;
  const promise = new Promise<T>((resolvePromise, rejectPromise) => {
    resolve = resolvePromise;
    reject = rejectPromise;
  });
  return { promise, resolve, reject };
};

const api: CandidateApi = {
  login: async () => ({ user_id: '1', email: 'learner-a@example.invalid' }),
  me: async () => ({ user_id: '1', email: 'learner-a@example.invalid' }),
  logout: async () => undefined,
  createAnalysis: async () => ({
    analysis_id: '1',
    vacancy_text: 'synthetic',
    created_at: '2026-01-01T00:00:01.000Z',
    score_source: 'random-v1',
    result: { score: 0 },
  }),
  listAnalyses: async () => ({ items: [] }),
  getAnalysis: async (analysisId: string) => ({
    analysis_id: analysisId,
    vacancy_text: `vacancy-${analysisId}`,
    created_at: '2026-01-01T00:00:01.000Z',
    score_source: 'random-v1',
    result: { score: Number(analysisId) },
  }),
};

const store = new CandidateStore(api);
await store.login('learner-a@example.invalid', 'synthetic-password');
equal(store.screen, 'list', 'успешный вход открывает историю');
await store.selectAnalysis('1');
store.compareAgain();
equal(store.screen, 'create', 'повтор открывает форму');
equal(store.vacancyText, 'vacancy-1', 'повтор использует текст выбранной записи');
equal(store.needsFileAgain, true, 'для повтора нужен файл');
equal(store.canSubmit, false, 'без повторного выбора файла нет отправки');

const logoutFailureStore = new CandidateStore({
  ...api,
  logout: async () => {
    throw new Error('synthetic logout failure');
  },
});
await logoutFailureStore.login('learner-a@example.invalid', 'synthetic-password');
await logoutFailureStore.logout();
equal(logoutFailureStore.screen, 'list', 'при отказе logout экран сохраняется');
equal(logoutFailureStore.user?.user_id, '1', 'при отказе logout пользователь сохраняется');
equal(logoutFailureStore.authError, 'synthetic logout failure', 'отказ logout виден пользователю');

const lateHistory = deferred<Awaited<ReturnType<CandidateApi['listAnalyses']>>>();
const logoutPending = deferred<void>();
const logoutRaceStore = new CandidateStore({
  ...api,
  listAnalyses: () => lateHistory.promise,
  logout: () => logoutPending.promise,
});
await logoutRaceStore.login('learner-a@example.invalid', 'synthetic-password');
const pendingHistory = logoutRaceStore.loadHistory();
const pendingLogout = logoutRaceStore.logout();
logoutPending.resolve();
await pendingLogout;
lateHistory.resolve({
  items: [{
    analysis_id: 'late',
    vacancy_text: 'late',
    created_at: '2026-01-01T00:00:03.000Z',
    score_source: 'random-v1',
    result: { score: 1 },
  }],
});
await pendingHistory;
equal(logoutRaceStore.screen, 'login', 'успешный logout закрывает экран');
equal(logoutRaceStore.items.length, 0, 'поздняя история не возвращает данные после logout');

// Два выбора завершаются в обратном порядке.
const first = deferred<Awaited<ReturnType<CandidateApi['getAnalysis']>>>();
const second = deferred<Awaited<ReturnType<CandidateApi['getAnalysis']>>>();
let calls = 0;
const raceApi: CandidateApi = {
  ...api,
  getAnalysis: () => {
    calls += 1;
    return calls === 1 ? first.promise : second.promise;
  },
};
const raceStore = new CandidateStore(raceApi);
await raceStore.login('learner-a@example.invalid', 'synthetic-password');
const oldRequest = raceStore.selectAnalysis('1');
const newRequest = raceStore.selectAnalysis('2');
second.resolve({
  analysis_id: '2',
  vacancy_text: 'new',
  created_at: '2026-01-01T00:00:02.000Z',
  score_source: 'random-v1',
  result: { score: 100 },
});
await newRequest;
first.resolve({
  analysis_id: '1',
  vacancy_text: 'old',
  created_at: '2026-01-01T00:00:01.000Z',
  score_source: 'random-v1',
  result: { score: 0 },
});
await oldRequest;
equal(raceStore.detail?.analysis_id, '2', 'поздний старый ответ игнорируется');

// Повторная отправка во время ожидания не создаёт второй вызов.
const pending = deferred<Awaited<ReturnType<CandidateApi['createAnalysis']>>>();
let createCalls = 0;
const createApi: CandidateApi = {
  ...api,
  createAnalysis: async () => {
    createCalls += 1;
    return pending.promise;
  },
};
const createStore = new CandidateStore(createApi);
await createStore.login('learner-a@example.invalid', 'synthetic-password');
const payload = {
  resumeFile: new File(['synthetic resume'], 'candidate.txt', { type: 'text/plain' }),
  vacancyText: 'synthetic',
};
const firstSubmit = createStore.createAnalysis(payload);
const secondSubmit = await createStore.createAnalysis(payload);
equal(secondSubmit, false, 'второй submit отклоняется до вызова API');
equal(createCalls, 1, 'API вызван только один раз');
pending.resolve({
  analysis_id: '1',
  vacancy_text: 'synthetic',
  created_at: '2026-01-01T00:00:01.000Z',
  score_source: 'random-v1',
  result: { score: 0 },
});
await firstSubmit;
assert(createStore.detail !== null, 'успешный submit показывает detail');

console.log('candidate_store_tests=PASS');
