import { ApiError, asFieldName } from '../api/apiError';
import type { UploadLimits } from '../config';
import type { FieldName } from '../types/candidate';
import { formatBytes } from './formRules';
import { resultCopy } from '../resultCopy';

// Единый слой обработки отказов: любой отказ любого запроса превращается здесь в вид
// (что делать приложению) и текст (что сказать человеку). Экраны ничего не разбирают —
// они показывают то, что store положил в состояние операции.

export type Operation = 'start' | 'login' | 'logout' | 'list' | 'detail' | 'create';

export type FailureKind =
  | 'session-expired' // 401 token_expired: войти снова и вернуться на место
  | 'unauthenticated' // 401 без сеанса: на вход
  | 'invalid-login' // 401 на самом входе: неверные e-mail/пароль
  | 'rate-limited' // 429: ждать Retry-After
  | 'forbidden' // 403: остаться на месте с объяснением
  | 'not-found' // 404 / неверный номер
  | 'field' // ошибка конкретного поля (400 с field, 413/415/422 у файла)
  | 'invalid-request' // 400 без поля
  | 'server' // 5xx: «у нас что-то сломалось»
  | 'network' // запрос не дошёл
  | 'unknown';

export interface Failure {
  requestId: string | null;
  kind: FailureKind;
  message: string;
  field: FieldName | null;
  retryAfterSeconds: number | null;
}

const ACTION: Record<Operation, string> = {
  start: 'проверить вход',
  login: 'войти',
  logout: 'выйти',
  list: 'загрузить историю',
  detail: 'загрузить результат',
  create: 'отправить анализ',
};

export const SESSION_EXPIRED_MESSAGE =
  'Сессия истекла, поэтому нужно войти снова. После входа вернём вас туда, где вы были.';
const SIGN_IN_REQUIRED_MESSAGE = 'Чтобы продолжить, войдите. После входа вернём вас туда, где вы были.';

export function waitText(seconds: number): string {
  if (seconds < 60) return `${seconds} с`;
  const minutes = Math.ceil(seconds / 60);
  return `${minutes} мин`;
}

function fileMessage(error: ApiError, limits: UploadLimits): string {
  const format = limits.resumeFormats[0] ?? '.txt';
  switch (error.code) {
    case 'invalid_file':
    case 'payload_too_large':
      return `Файл слишком большой, поэтому сервер его не принял: можно не больше ${formatBytes(limits.resumeMaxBytes)}. Сократите резюме и выберите файл снова.`;
    case 'unsupported_file':
      return `Сервер не принял файл: внутри не обычный текст (так выглядят PDF, DOCX, картинки или текст не в UTF-8). Сохраните резюме как ${format} в кодировке UTF-8 и выберите его снова.`;
    case 'empty_file':
      return 'В файле нет текста, поэтому сравнивать нечего. Выберите файл, в котором есть текст резюме.';
    default:
      return 'Файл не удалось передать в нужном виде, поэтому сервер его не принял. Выберите файл заново и отправьте ещё раз.';
  }
}

function fieldMessage(field: FieldName, error: ApiError, limits: UploadLimits): string {
  switch (field) {
    case 'email':
      return 'Адрес e-mail записан неверно, поэтому войти нельзя. Проверьте адрес.';
    case 'password':
      return 'Пароль не подходит по длине: нужно от 1 до 72 байт. Проверьте пароль.';
    case 'vacancy_text':
      return `Текст вакансии не приняли: нужен непустой текст до ${limits.vacancyMaxChars.toLocaleString('ru-RU')} символов без служебных символов. Проверьте текст и отправьте снова.`;
    case 'resume_file':
      return fileMessage(error, limits);
  }
}

function scoreMessage(reason: string | null): string {
  switch (reason) {
    case 'timeout': return 'Не удалось дождаться оценки. Повторите позже.';
    case 'invalid_response': return 'Не удалось прочитать оценку. Анализ не сохранён. Данные остались в форме.';
    case 'unavailable': return 'Сервис оценки временно недоступен. Повторите позже или откройте историю.';
    case 'incomplete_response': return 'Получен неполный результат. Анализ не сохранён. Данные остались в форме.';
    default: return resultCopy.unavailable;
  }
}

export function describeFailure(error: unknown, operation: Operation, limits: UploadLimits): Failure {
  const base = { field: null, retryAfterSeconds: null, requestId: error instanceof ApiError ? error.requestId : null } as const;
  const action = ACTION[operation];

  if (!(error instanceof ApiError)) {
    // Не ответ сервера, а сбой внутри приложения (или подставной отказ в тестах).
    const message = error instanceof Error && error.message !== '' ? error.message : `Не удалось ${action}. Повторите.`;
    return { ...base, kind: 'unknown', message };
  }

  if (operation === 'create' && (error.isNetwork || /^http_5/.test(error.code) || error.code === 'bad_response')) {
    return { ...base, kind: 'network', message:
      'Связь с сервером прервалась. Неизвестно, сохранён ли анализ. Перед повтором проверьте историю.' };
  }
  if (error.isNetwork) {
    return {
      ...base,
      kind: 'network',
      message: `Нет связи с сервером, поэтому ${action} не удалось. Проверьте подключение к интернету и повторите.`,
    };
  }

  const { status, code } = error;
  if (code === 'invalid_analysis') return { ...base, kind: 'server', message: resultCopy.invalid };
  if (code === 'dependency_failed') return { ...base, kind: 'server', message: scoreMessage(error.scoreFailure) };

  if (status === 401) {
    if (operation === 'login') {
      return {
        ...base,
        kind: 'invalid-login',
        message: 'Не получилось войти: e-mail или пароль не подходят. Проверьте раскладку и Caps Lock и попробуйте снова.',
      };
    }
    if (code === 'token_expired') return { ...base, kind: 'session-expired', message: SESSION_EXPIRED_MESSAGE };
    return { ...base, kind: 'unauthenticated', message: SIGN_IN_REQUIRED_MESSAGE };
  }

  if (status === 429) {
    const seconds = error.retryAfterSeconds;
    const when = seconds === null ? 'немного позже' : `через ${waitText(seconds)}`;
    return {
      ...base,
      kind: 'rate-limited',
      retryAfterSeconds: seconds,
      message: `Слишком много неудачных попыток, поэтому вход временно закрыт для защиты аккаунта. Попробуйте ${when}.`,
    };
  }

  if (status === 403) {
    return {
      ...base,
      kind: 'forbidden',
      message: 'Этот анализ принадлежит другому пользователю, поэтому открыть его нельзя. Вернитесь к своей истории.',
    };
  }

  if (status === 404 || code === 'invalid_id') {
    return {
      ...base,
      kind: 'not-found',
      message: 'Такого анализа нет: возможно, он удалён или номер неверный. Вернитесь к истории и выберите запись.',
    };
  }

  if (status >= 500) {
    return {
      ...base,
      kind: 'server',
      message: `У нас что-то сломалось, поэтому ${action} не удалось. Повторите через минуту.`,
    };
  }

  // 413 / 415 / 422 при отправке анализа — всегда у поля файла.
  if (operation === 'create' && (status === 413 || status === 415 || status === 422)) {
    return { ...base, kind: 'field', field: 'resume_file', message: fileMessage(error, limits) };
  }

  const field = asFieldName(error.field);
  if (status === 400 && field !== null) {
    return { ...base, kind: 'field', field, message: fieldMessage(field, error, limits) };
  }
  if (status === 400 && operation === 'create' && error.field !== null) {
    // Лишняя или потерянная часть формы: просим выбрать файл заново.
    return { ...base, kind: 'field', field: 'resume_file', message: fileMessage(error, limits) };
  }

  if (status === 400) {
    return {
      ...base,
      kind: 'invalid-request',
      message: `Сервер не принял данные, поэтому ${action} не удалось. Проверьте заполненные поля и повторите.`,
    };
  }

  return {
    ...base,
    kind: 'unknown',
    message: `Не удалось ${action}: сервер ответил неожиданно. Повторите; если не поможет, обновите страницу.`,
  };
}
