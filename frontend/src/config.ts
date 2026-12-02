// Настройки сборки. Источник значений один — корневой .env (см. .env.example):
// compose передаёт RESUME_MAX_BYTES и RESUME_FORMATS и в backend, и сюда
// (как VITE_RESUME_MAX_BYTES / VITE_RESUME_FORMATS). Значения ниже — запасные для запуска
// без compose (тесты через tsx, `npm run build` в образе) и совпадают с контрактом.

export type ApiMode = 'mock' | 'http';

export interface AppConfig {
  apiMode: ApiMode;
  // Пусто — тот же адрес, что у страницы (Vite proxy /api → backend).
  apiBaseUrl: string;
  resumeMaxBytes: number;
  // Расширения в нижнем регистре, с точкой: ['.txt'].
  resumeFormats: string[];
  vacancyMaxChars: number;
  // Только для mock: сколько «идёт анализ», чтобы посмотреть длинное ожидание.
  mockAnalysisMs: number;
}

type Env = Record<string, string | boolean | undefined>;

// Под tsx (тесты) import.meta.env не существует — тогда берутся запасные значения.
const env: Env = (import.meta as unknown as { env?: Env }).env ?? {};

export const DEFAULT_RESUME_MAX_BYTES = 131072;
export const DEFAULT_RESUME_FORMATS = ['.txt'];
// Предел из контракта (vacancy_text maxLength); сервер считает символы Unicode.
export const VACANCY_MAX_CHARS = 20000;

function text(name: string): string {
  const value = env[name];
  return typeof value === 'string' ? value.trim() : '';
}

function positiveInt(name: string, fallback: number): number {
  const raw = text(name);
  if (raw === '') return fallback;
  if (!/^[1-9][0-9]*$/.test(raw)) throw new Error(`${name} must be a positive integer, got "${raw}"`);
  return Number(raw);
}

export function parseFormats(raw: string): string[] {
  const formats = raw
    .split(',')
    .map((item) => item.trim().toLowerCase())
    .filter((item) => item !== '');
  for (const format of formats) {
    if (!/^\.[a-z0-9]+$/.test(format)) throw new Error(`VITE_RESUME_FORMATS: "${format}" is not an extension like .txt`);
  }
  return formats;
}

export function loadConfig(): AppConfig {
  const mode = text('VITE_API_MODE') || 'mock';
  if (mode !== 'mock' && mode !== 'http') throw new Error(`VITE_API_MODE must be mock or http, got "${mode}"`);
  const formatsRaw = text('VITE_RESUME_FORMATS');
  const formats = formatsRaw === '' ? DEFAULT_RESUME_FORMATS : parseFormats(formatsRaw);
  if (formats.length === 0) throw new Error('VITE_RESUME_FORMATS must list at least one extension');
  return {
    apiMode: mode,
    apiBaseUrl: text('VITE_API_BASE_URL').replace(/\/+$/, ''),
    resumeMaxBytes: positiveInt('VITE_RESUME_MAX_BYTES', DEFAULT_RESUME_MAX_BYTES),
    resumeFormats: formats,
    vacancyMaxChars: VACANCY_MAX_CHARS,
    mockAnalysisMs: text('VITE_MOCK_ANALYSIS_MS') === '' ? 1500 : positiveInt('VITE_MOCK_ANALYSIS_MS', 1500),
  };
}

// Ограничения формы, которые нужны store и экранам.
export interface UploadLimits {
  resumeMaxBytes: number;
  resumeFormats: string[];
  vacancyMaxChars: number;
}

export const DEFAULT_LIMITS: UploadLimits = {
  resumeMaxBytes: DEFAULT_RESUME_MAX_BYTES,
  resumeFormats: DEFAULT_RESUME_FORMATS,
  vacancyMaxChars: VACANCY_MAX_CHARS,
};
