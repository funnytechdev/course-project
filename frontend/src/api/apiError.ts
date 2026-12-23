import type { FieldName } from '../types/candidate';

// Единый вид отказа для обеих реализаций CandidateApi.
// status = 0 — ответ не получен. Сервер мог уже сохранить результат.
export class ApiError extends Error {
  readonly status: number;
  readonly code: string;
  readonly field: string | null;
  readonly requestId: string | null;
  readonly scoreFailure: string | null;
  readonly retryAfterSeconds: number | null;

  constructor(init: {
    status: number;
    code: string;
    message?: string;
    field?: string | null;
    requestId?: string | null;
    scoreFailure?: string | null;
    retryAfterSeconds?: number | null;
  }) {
    // message — техническое описание (для логов), а не текст для пользователя:
    // тексты для экранов строит слой отказов (state/failures.ts).
    super(init.message ?? init.code);
    this.name = 'ApiError';
    this.status = init.status;
    this.code = init.code;
    this.field = init.field ?? null;
    this.requestId = init.requestId ?? null;
    this.scoreFailure = init.scoreFailure ?? null;
    this.retryAfterSeconds = init.retryAfterSeconds ?? null;
  }

  get isNetwork(): boolean {
    return this.status === 0;
  }
}

export const NETWORK_ERROR_CODE = 'network_unavailable';

export function networkError(cause?: unknown, requestId?: string): ApiError {
  const detail = cause instanceof Error ? cause.message : 'request did not reach the server';
  return new ApiError({ status: 0, code: NETWORK_ERROR_CODE, message: detail, requestId });
}

const FIELDS: readonly FieldName[] = ['email', 'password', 'resume_file', 'vacancy_text'];

export function asFieldName(value: string | null): FieldName | null {
  return value !== null && (FIELDS as readonly string[]).includes(value) ? (value as FieldName) : null;
}

// Retry-After: целое число секунд (так отвечает наш сервер) или HTTP-дата.
export function parseRetryAfter(raw: string | null, now: number = Date.now()): number | null {
  if (raw === null || raw.trim() === '') return null;
  const value = raw.trim();
  if (/^[0-9]+$/.test(value)) return Math.max(1, Number(value));
  const at = Date.parse(value);
  if (Number.isNaN(at)) return null;
  return Math.max(1, Math.ceil((at - now) / 1000));
}
