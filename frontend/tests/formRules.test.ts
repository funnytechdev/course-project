import { DEFAULT_LIMITS, parseFormats } from '../src/config';
import { describeFailure } from '../src/state/failures';
import {
  checkResumeFile,
  checkResumeMeta,
  countChars,
  describeLimits,
  emailError,
  inspectResumeBytes,
  vacancyError,
} from '../src/state/formRules';
import { ApiError } from '../src/api/apiError';
import { assert, equal } from './assert';

// Проверки формы повторяют правила сервера (ResumeContent.java, контракт) и говорят
// с человеком без кодов: «что случилось + из-за чего + что сделать».

const bytes = (...values: number[]) => new Uint8Array(values);
const utf8 = (text: string) => new TextEncoder().encode(text);

equal(inspectResumeBytes(utf8('Резюме: Java, SQL')), 'text', 'обычный UTF-8 текст');
equal(inspectResumeBytes(bytes(0xef, 0xbb, 0xbf, ...utf8('Резюме'))), 'text', 'BOM в начале допустим');
equal(inspectResumeBytes(new Uint8Array()), 'empty', 'пустой файл');
equal(inspectResumeBytes(utf8(' \n\t ​')), 'empty', 'только пробелы, NBSP и нулевая ширина');
equal(inspectResumeBytes(utf8('%PDF-1.7 synthetic')), 'not-text', 'PDF по сигнатуре, даже с именем .txt');
equal(inspectResumeBytes(bytes(0x50, 0x4b, 0x03, 0x04, 0x14)), 'not-text', 'DOCX/ZIP');
equal(inspectResumeBytes(utf8('{\\rtf1 synthetic}')), 'not-text', 'RTF');
equal(inspectResumeBytes(bytes(0x41, 0x00, 0x42)), 'not-text', 'байт NUL');
equal(inspectResumeBytes(bytes(0xc3, 0x28)), 'not-text', 'неверный UTF-8 (например, cp1251)');
equal(inspectResumeBytes(utf8('text\u0007bell')), 'not-text', 'управляющий символ');
equal(inspectResumeBytes(utf8('line\vfeed\f')), 'text', '\\v и \\f допустимы, как на сервере');

const limits = DEFAULT_LIMITS;
assert(describeLimits(limits).includes('128 КБ') && describeLimits(limits).includes('.txt'), 'ограничения видны словами');
assert(checkResumeMeta({ name: 'cv.pdf', size: 10 }, limits)?.includes('.pdf') === true, 'чужое расширение названо');
assert(checkResumeMeta({ name: 'cv.TXT', size: 10 }, limits) === null, 'расширение без учёта регистра');
assert(checkResumeMeta({ name: 'cv.txt', size: 0 }, limits)?.startsWith('Файл пустой') === true, 'пустой файл до чтения');
const tooBig = checkResumeMeta({ name: 'cv.txt', size: 131073 }, limits);
assert(tooBig?.includes('129 КБ') === true && tooBig.includes('128 КБ') === true, 'размер и предел в тексте');
equal(checkResumeMeta({ name: 'cv.txt', size: 131072 }, limits), null, 'ровно предел — можно');
equal(await checkResumeFile(new File(['%PDF-1.4'], 'cv.txt'), limits) !== null, true, 'содержимое проверяется при выборе');
equal(await checkResumeFile(new File(['Резюме'], 'cv.txt'), limits), null, 'хороший файл проходит');

equal(countChars('😀a'), 2, 'символы считаются как на сервере (code points)');
equal(vacancyError('', false, limits), null, 'пустое поле до потери фокуса — без ошибки');
assert(vacancyError('   ', true, limits)?.startsWith('Вставьте текст вакансии') === true, 'пустое после фокуса — с действием');
equal(vacancyError('x'.repeat(20000), true, limits), null, '20 000 символов — можно');
assert(vacancyError('x'.repeat(20001), false, limits)?.includes('на 1') === true, 'превышение видно сразу при вводе');
assert(emailError('learner') !== null && emailError('learner@example.invalid') === null, 'e-mail без @');

// Тексты отказов не содержат кодов и технических слов.
const codes = ['token_expired', 'unauthorized', 'forbidden', 'invalid_file', 'unsupported_file', 'empty_file', 'HTTP', '413', '500'];
for (const [status, code, operation] of [
  [401, 'token_expired', 'list'],
  [401, 'invalid_login', 'login'],
  [403, 'forbidden', 'detail'],
  [413, 'invalid_file', 'create'],
  [415, 'unsupported_file', 'create'],
  [422, 'empty_file', 'create'],
  [429, 'too_many_attempts', 'login'],
  [500, 'analysis_store_failed', 'create'],
  [0, 'network_unavailable', 'list'],
] as const) {
  const message = describeFailure(new ApiError({ status, code }), operation, limits).message;
  for (const token of codes) assert(!message.includes(token), `в тексте «${message}» нет «${token}»`);
  assert(message.includes(',') || message.includes(':'), `в тексте «${message}» есть причина`);
}

equal(parseFormats(' .TXT, .md ').join(' '), '.txt .md', 'форматы из настроек');

console.log('form_rules_tests=PASS');
