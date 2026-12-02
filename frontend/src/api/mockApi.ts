import { DEFAULT_RESUME_MAX_BYTES, VACANCY_MAX_CHARS } from '../config';
import { countChars, inspectResumeBytes, isBlank } from '../state/formRules';
import type {
  Analysis,
  AnalysisList,
  CandidateApi,
  CreateAnalysisInput,
  CreateAnalysisProgress,
  LoginInput,
  User,
} from '../types/candidate';
import { ApiError } from './apiError';

// Тесты импортируют тип контракта отсюда.
export type { CandidateApi } from '../types/candidate';

// Синтетическая Promise-подмена сервера. Отвечает теми же статусами и кодами, что
// настоящий бэкенд (contracts/public.openapi.json), чтобы экраны и слой отказов можно
// было проверить без backend. Пропуск в mock — просто память приложения (переменная),
// поэтому после перезагрузки страницы вход нужно повторить.

export class MockApiError extends ApiError {
  constructor(init: ConstructorParameters<typeof ApiError>[0]) {
    super(init);
    this.name = 'MockApiError';
  }
}

export type MockOperation = keyof CandidateApi;

export interface MockApiOptions {
  // Учебный пароль подмены: подходит для любого e-mail.
  password?: string;
  // Задержка каждого ответа; для «отправки файла» и «анализа» — отдельно.
  delayMs?: number;
  analysisDelayMs?: number;
  resumeMaxBytes?: number;
  now?: () => Date;
}

export interface MockApi extends CandidateApi {
  // Следующий вызов операции отклоняется один раз (по умолчанию — как сбой сервера 500).
  failNext(operation: MockOperation, error?: ApiError): void;
  // Следующий защищённый запрос получит 401 token_expired, как после SESSION_TTL.
  expireSession(): void;
}

export const MOCK_PASSWORD = 'synthetic-password';
const MAX_FAILURES = 5;
const LOCKOUT_SECONDS = 900;

interface StoredAnalysis extends Analysis {
  owner: string;
}

const sleep = (ms: number) => (ms > 0 ? new Promise<void>((resolve) => setTimeout(resolve, ms)) : Promise.resolve());

// Детерминированная синтетическая оценка: frontend → 100, backend → 0, иначе по хешу текста.
function syntheticScore(vacancyText: string): number {
  const text = vacancyText.toLowerCase();
  if (text.includes('frontend')) return 100;
  if (text.includes('backend')) return 0;
  let hash = 0;
  for (const char of text) hash = (hash * 31 + (char.codePointAt(0) ?? 0)) % 1_000_003;
  return hash % 101;
}

const copy = (analysis: StoredAnalysis): Analysis => ({
  analysis_id: analysis.analysis_id,
  vacancy_text: analysis.vacancy_text,
  created_at: analysis.created_at,
  score_source: analysis.score_source,
  result: { score: analysis.result.score },
});

export function createMockApi(options: MockApiOptions = {}): MockApi {
  const password = options.password ?? MOCK_PASSWORD;
  const delayMs = options.delayMs ?? 0;
  const analysisDelayMs = options.analysisDelayMs ?? 0;
  const resumeMaxBytes = options.resumeMaxBytes ?? DEFAULT_RESUME_MAX_BYTES;
  const now = options.now ?? (() => new Date());

  const users = new Map<string, User>();
  const failures = new Map<string, number>();
  const analyses: StoredAnalysis[] = [];
  const pendingFailures = new Map<MockOperation, ApiError>();
  let session: User | null = null;
  let expired = false;
  let nextId = 1;
  let createdTick = 0;

  const takeFailure = (operation: MockOperation) => {
    const failure = pendingFailures.get(operation);
    if (failure !== undefined) {
      pendingFailures.delete(operation);
      throw failure;
    }
  };

  const requireSession = (): User => {
    if (expired) {
      expired = false;
      session = null;
      throw new MockApiError({ status: 401, code: 'token_expired', message: 'Session expired; sign in again' });
    }
    if (session === null) {
      throw new MockApiError({ status: 401, code: 'unauthorized', message: 'Valid session required' });
    }
    return session;
  };

  const userFor = (email: string): User => {
    const key = email.trim().toLowerCase();
    let user = users.get(key);
    if (user === undefined) {
      user = { user_id: String(users.size + 1), email: email.trim() };
      users.set(key, user);
    }
    return user;
  };

  return {
    async login(input: LoginInput): Promise<User> {
      await sleep(delayMs);
      takeFailure('login');
      const email = input.email.trim();
      if (!email.includes('@')) {
        throw new MockApiError({ status: 400, code: 'invalid_input', message: 'Invalid email', field: 'email' });
      }
      const passwordBytes = new TextEncoder().encode(input.password).length;
      if (passwordBytes === 0 || passwordBytes > 72) {
        throw new MockApiError({ status: 400, code: 'invalid_input', message: 'Invalid password', field: 'password' });
      }
      const key = email.toLowerCase();
      if ((failures.get(key) ?? 0) >= MAX_FAILURES) {
        throw new MockApiError({
          status: 429,
          code: 'too_many_attempts',
          message: 'Too many failed login attempts; retry later',
          retryAfterSeconds: LOCKOUT_SECONDS,
        });
      }
      if (input.password !== password) {
        failures.set(key, (failures.get(key) ?? 0) + 1);
        throw new MockApiError({ status: 401, code: 'invalid_login', message: 'Invalid login' });
      }
      failures.delete(key);
      session = userFor(email);
      expired = false;
      return { ...session };
    },

    async me(): Promise<User> {
      await sleep(delayMs);
      takeFailure('me');
      return { ...requireSession() };
    },

    async logout(): Promise<void> {
      await sleep(delayMs);
      takeFailure('logout');
      requireSession();
      session = null;
    },

    async createAnalysis(input: CreateAnalysisInput, progress?: CreateAnalysisProgress): Promise<Analysis> {
      await sleep(delayMs);
      takeFailure('createAnalysis');
      // Как на сервере: пропуск проверяется раньше, чем разбирается форма.
      const owner = requireSession();
      progress?.onUploadProgress?.(1);
      progress?.onUploaded?.();
      await sleep(analysisDelayMs);
      // Порядок проверок как на сервере: размер файла → содержимое → текст вакансии.
      if (input.resumeFile.size > resumeMaxBytes) {
        throw new MockApiError({ status: 413, code: 'invalid_file', message: 'resume file too large', field: 'resume_file' });
      }
      const verdict = inspectResumeBytes(new Uint8Array(await input.resumeFile.arrayBuffer()));
      if (verdict === 'not-text') {
        throw new MockApiError({ status: 415, code: 'unsupported_file', message: 'Not plain UTF-8 text', field: 'resume_file' });
      }
      if (verdict === 'empty') {
        throw new MockApiError({ status: 422, code: 'empty_file', message: 'Resume has no text', field: 'resume_file' });
      }
      const vacancy = input.vacancyText;
      if (isBlank(vacancy) || vacancy.includes('\u0000') || countChars(vacancy) > VACANCY_MAX_CHARS) {
        throw new MockApiError({
          status: 400,
          code: 'invalid_input',
          message: 'vacancy_text must contain 1–20000 UTF-8 characters',
          field: 'vacancy_text',
        });
      }
      // Время создания строго растёт, даже если два вызова попали в одну миллисекунду.
      createdTick = Math.max(createdTick + 1, now().getTime());
      const stored: StoredAnalysis = {
        analysis_id: String(nextId++),
        vacancy_text: vacancy,
        created_at: new Date(createdTick).toISOString(),
        score_source: 'random-v1',
        result: { score: syntheticScore(vacancy) },
        owner: owner.user_id,
      };
      analyses.push(stored);
      return copy(stored);
    },

    async listAnalyses(): Promise<AnalysisList> {
      await sleep(delayMs);
      takeFailure('listAnalyses');
      const user = requireSession();
      const items = analyses
        .filter((analysis) => analysis.owner === user.user_id)
        .sort((a, b) => b.created_at.localeCompare(a.created_at) || Number(b.analysis_id) - Number(a.analysis_id))
        .map(copy);
      return { items };
    },

    async getAnalysis(analysisId: string): Promise<Analysis> {
      await sleep(delayMs);
      takeFailure('getAnalysis');
      const user = requireSession();
      if (!/^[1-9][0-9]*$/.test(analysisId)) {
        throw new MockApiError({ status: 400, code: 'invalid_id', message: 'Invalid analysis id', field: 'analysis_id' });
      }
      const found = analyses.find((analysis) => analysis.analysis_id === analysisId);
      if (found === undefined) throw new MockApiError({ status: 404, code: 'not_found', message: 'Analysis not found' });
      if (found.owner !== user.user_id) {
        throw new MockApiError({ status: 403, code: 'forbidden', message: 'Analysis belongs to another user' });
      }
      return copy(found);
    },

    failNext(operation: MockOperation, error?: ApiError): void {
      pendingFailures.set(
        operation,
        error ?? new MockApiError({ status: 500, code: 'synthetic_failure', message: `Synthetic ${operation} failure` }),
      );
    },

    expireSession(): void {
      expired = true;
    },
  };
}
