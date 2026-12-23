import type {
  Analysis,
  AnalysisList,
  CandidateApi,
  CreateAnalysisInput,
  CreateAnalysisProgress,
  LoginInput,
  User,
} from '../types/candidate';
import { ApiError, networkError, parseRetryAfter } from './apiError';

// Настоящий сервер (contracts/public.openapi.json). Пропуск — HttpOnly-cookie edu_session,
// которую выставляет и сбрасывает сам сервер: JavaScript её не видит и не хранит,
// поэтому каждый запрос идёт с credentials. Здесь только транспорт и разбор ответа
// в ApiError; что делать с отказом, решает слой отказов в store.

export interface HttpApiOptions {
  // '' — тот же адрес, что у страницы (Vite proxy). Иной адрес требует CORS на сервере.
  baseUrl?: string;
  fetch?: typeof fetch;
  createXhr?: () => XMLHttpRequest;
}

interface ErrorBody {
  error?: { code?: unknown; message?: unknown; field?: unknown; request_id?: unknown };
}

function errorFrom(status: number, body: unknown, headers: { get(name: string): string | null }, id: string): ApiError {
  const detail = (body as ErrorBody | null)?.error;
  const text = (value: unknown) => (typeof value === 'string' && value !== '' ? value : null);
  return new ApiError({
    status,
    code: text(detail?.code) ?? `http_${status}`,
    message: text(detail?.message) ?? `HTTP ${status}`,
    field: text(detail?.field),
    requestId: text(detail?.request_id) ?? headers.get('X-Correlation-Id') ?? headers.get('X-Request-ID') ?? id,
    scoreFailure: headers.get('X-Score-Failure'),
    retryAfterSeconds: parseRetryAfter(headers.get('Retry-After')),
  });
}

function parseJson(text: string): unknown {
  if (text === '') return null;
  try {
    return JSON.parse(text);
  } catch {
    return null;
  }
}

function isRecord(value: unknown): value is Record<string, unknown> {
  return value !== null && typeof value === 'object' && !Array.isArray(value);
}

function parseAnalysis(value: unknown): Analysis {
  if (!isRecord(value) || typeof value.analysis_id !== 'string' || !/^[1-9]\d*$/.test(value.analysis_id) ||
      typeof value.vacancy_text !== 'string' || !value.vacancy_text.trim() ||
      typeof value.created_at !== 'string' || !Number.isFinite(Date.parse(value.created_at)) ||
      typeof value.score_source !== 'string' || !value.score_source.trim() || !isRecord(value.result)) {
    throw new ApiError({ status: 502, code: 'invalid_analysis' });
  }
  const score = value.result.score;
  if (typeof score !== 'number' || !Number.isInteger(score) || score < 0 || score > 100) {
    throw new ApiError({ status: 502, code: 'invalid_analysis' });
  }
  return { analysis_id: value.analysis_id, score_source: value.score_source, created_at: value.created_at,
    vacancy_text: value.vacancy_text, result: { score } };
}

// 2xx без ожидаемого JSON — тоже сбой сервера, а не «успех с пустыми данными».
function successBody<T>(status: number, body: unknown, headers: { get(name: string): string | null }): T {
  if (body === null || typeof body !== 'object') {
    throw new ApiError({ status: 502, code: 'bad_response', message: `Unexpected ${status} body`, requestId: headers.get('X-Request-ID') });
  }
  return body as T;
}

export function createHttpApi(options: HttpApiOptions = {}): CandidateApi {
  const baseUrl = (options.baseUrl ?? '').replace(/\/+$/, '');
  const doFetch = options.fetch ?? ((input: RequestInfo | URL, init?: RequestInit) => globalThis.fetch(input, init));
  const createXhr = options.createXhr ?? (typeof XMLHttpRequest === 'undefined' ? null : () => new XMLHttpRequest());
  // Тот же адрес — cookie уходит сама; другой адрес — только с явным include.
  const credentials: RequestCredentials = baseUrl === '' ? 'same-origin' : 'include';

  async function request<T>(method: string, path: string, body?: BodyInit, contentType?: string): Promise<T> {
    const id = crypto.randomUUID();
    const headers: Record<string, string> = { Accept: 'application/json', 'X-Correlation-Id': id };
    if (contentType !== undefined) headers['Content-Type'] = contentType;
    let response: Response;
    try {
      response = await doFetch(`${baseUrl}${path}`, { method, headers, body, credentials, cache: 'no-store',
        signal: AbortSignal.timeout(15000) });
    } catch (error) {
      throw networkError(error, id);
    }
    let text: string;
    try {
      text = await response.text();
    } catch (error) {
      throw networkError(error, id);
    }
    const parsed = parseJson(text);
    if (!response.ok) throw errorFrom(response.status, parsed, response.headers, id);
    if (response.status === 204) return undefined as T;
    return successBody<T>(response.status, parsed, response.headers);
  }

  // Отправка анализа через XMLHttpRequest: fetch не сообщает, сколько файла уже ушло,
  // а экрану нужно отличать «отправляем файл» от «файл получен, ждём анализ».
  function upload(form: FormData, progress?: CreateAnalysisProgress): Promise<Analysis> {
    if (createXhr === null) {
      return request<Analysis>('POST', '/api/v1/analyses', form).then((analysis) => {
        progress?.onUploaded?.();
        return analysis;
      });
    }
    return new Promise<Analysis>((resolve, reject) => {
      const xhr = createXhr();
      const id = crypto.randomUUID();
      xhr.open('POST', `${baseUrl}/api/v1/analyses`);
      xhr.timeout = 15000;
      xhr.withCredentials = credentials === 'include';
      xhr.setRequestHeader('Accept', 'application/json');
      xhr.setRequestHeader('X-Correlation-Id', id);
      xhr.upload.onprogress = (event) => {
        if (event.lengthComputable && event.total > 0) progress?.onUploadProgress?.(event.loaded / event.total);
      };
      xhr.upload.onload = () => progress?.onUploaded?.();
      xhr.onerror = xhr.ontimeout = xhr.onabort = () => reject(networkError(undefined, id));
      xhr.onload = () => {
        const headers = { get: (name: string) => xhr.getResponseHeader(name) };
        const parsed = parseJson(xhr.responseText);
        if (xhr.status < 200 || xhr.status >= 300) {
          reject(errorFrom(xhr.status, parsed, headers, id));
          return;
        }
        try {
          resolve(successBody<Analysis>(xhr.status, parsed, headers));
        } catch (error) {
          reject(error);
        }
      };
      xhr.send(form);
    });
  }

  return {
    login: (input: LoginInput) =>
      request<User>('POST', '/api/v1/auth/login', JSON.stringify({ email: input.email, password: input.password }), 'application/json'),
    me: () => request<User>('GET', '/api/v1/me'),
    logout: () => request<void>('POST', '/api/v1/auth/logout'),
    createAnalysis: async (input: CreateAnalysisInput, progress?: CreateAnalysisProgress) => {
      if (typeof File === 'undefined' || !(input.resumeFile instanceof File)) {
        throw new ApiError({ status: 400, code: 'invalid_input', field: 'resume_file' });
      }
      const form = new FormData();
      form.append('resume_file', input.resumeFile, input.resumeFile.name);
      form.append('vacancy_text', input.vacancyText);
      return parseAnalysis(await upload(form, progress));
    },
    listAnalyses: async (): Promise<AnalysisList> => {
      const list = await request<unknown>('GET', '/api/v1/analyses');
      if (!isRecord(list) || !Array.isArray(list.items)) throw new ApiError({ status: 502, code: 'invalid_analysis' });
      return { items: list.items.map(parseAnalysis) };
    },
    getAnalysis: async (analysisId: string) =>
      parseAnalysis(await request<unknown>('GET', `/api/v1/analyses/${encodeURIComponent(analysisId)}`)),
  };
}
