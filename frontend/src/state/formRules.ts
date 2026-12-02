import type { UploadLimits } from '../config';

// Проверки формы до отправки. Они повторяют правила сервера, чтобы человек узнал
// о проблеме сразу, но сервер всё равно проверяет всё сам: здесь ничего не «разрешается».
// Все тексты — по формуле «что случилось + из-за чего + что сделать».

export type ResumeContentVerdict = 'text' | 'empty' | 'not-text';

const ascii = (value: string): number[] => Array.from(value, (char) => char.charCodeAt(0));

// Те же сигнатуры, что отклоняет сервер (backend/.../ResumeContent.java).
const SIGNATURES: readonly (readonly number[])[] = [
  ascii('%PDF-'),
  [0x50, 0x4b, 0x03, 0x04], // ZIP / DOCX / ODT
  [0x50, 0x4b, 0x05, 0x06],
  [0x50, 0x4b, 0x07, 0x08],
  [0xd0, 0xcf, 0x11, 0xe0, 0xa1, 0xb1, 0x1a, 0xe1], // OLE / DOC
  ascii('{\\rtf'),
  [0x89, 0x50, 0x4e, 0x47, 0x0d, 0x0a, 0x1a, 0x0a], // PNG
  [0xff, 0xd8, 0xff], // JPEG
  ascii('GIF87a'),
  ascii('GIF89a'),
  ascii('RIFF'),
  [0x1f, 0x8b], // gzip
  [0x37, 0x7a, 0xbc, 0xaf, 0x27, 0x1c], // 7z
  ascii('Rar!'),
  [0x7f, 0x45, 0x4c, 0x46], // ELF
];

// Пробелы, включая неразрывный и пробелы нулевой ширины: файл из них «без текста».
const BLANK = /^[\s​‌‍⁠﻿]*$/u;
// Управляющие символы C0/C1, кроме табуляции, переводов строки, \v и перевода страницы.
const CONTROL = /[\u0000-\u0008\u000e-\u001f\u007f-\u009f]/u;

export function isBlank(text: string): boolean {
  return BLANK.test(text);
}

// Порядок как на сервере: пусто → сигнатура/NUL → UTF-8 → управляющие символы → пробелы.
export function inspectResumeBytes(bytes: Uint8Array): ResumeContentVerdict {
  if (bytes.length === 0) return 'empty';
  for (const signature of SIGNATURES) {
    if (bytes.length >= signature.length && signature.every((byte, index) => bytes[index] === byte)) return 'not-text';
  }
  if (bytes.includes(0)) return 'not-text';
  let decoded: string;
  try {
    // ignoreBOM: false (по умолчанию) — ведущий BOM отбрасывается, как на сервере.
    decoded = new TextDecoder('utf-8', { fatal: true }).decode(bytes);
  } catch {
    return 'not-text';
  }
  if (CONTROL.test(decoded)) return 'not-text';
  return isBlank(decoded) ? 'empty' : 'text';
}

export function formatBytes(bytes: number): string {
  if (bytes < 1024) return `${bytes} байт`;
  // Округляем вверх: файл на байт больше предела не должен выглядеть «равным» пределу.
  return `${Math.ceil(bytes / 1024)} КБ`;
}

export function describeLimits(limits: UploadLimits): string {
  const formats = limits.resumeFormats.join(', ');
  return `Резюме — текстовый файл ${formats} в кодировке UTF-8, не больше ${formatBytes(limits.resumeMaxBytes)}.`;
}

function extensionOf(name: string): string {
  const dot = name.lastIndexOf('.');
  return dot <= 0 ? '' : name.slice(dot).toLowerCase();
}

// Быстрые проверки по имени и размеру — без чтения файла.
export function checkResumeMeta(file: { name: string; size: number }, limits: UploadLimits): string | null {
  const formats = limits.resumeFormats.join(', ');
  const extension = extensionOf(file.name);
  if (!limits.resumeFormats.includes(extension)) {
    const what = extension === '' ? 'Файл без расширения' : `Файлы ${extension}`;
    return `${what} не подходят: сравнить можно только обычный текст (${formats}). Сохраните резюме как ${limits.resumeFormats[0]} в кодировке UTF-8 и выберите его снова.`;
  }
  if (file.size === 0) {
    return 'Файл пустой, поэтому сравнивать нечего. Выберите файл, в котором есть текст резюме.';
  }
  if (file.size > limits.resumeMaxBytes) {
    return `Файл слишком большой: ${formatBytes(file.size)}, а можно не больше ${formatBytes(limits.resumeMaxBytes)}. Сократите резюме и выберите файл снова.`;
  }
  return null;
}

export function contentMessage(verdict: ResumeContentVerdict, limits: UploadLimits): string | null {
  if (verdict === 'empty') {
    return 'В файле нет текста — только пробелы или пустые строки, поэтому сравнивать нечего. Выберите файл с текстом резюме.';
  }
  if (verdict === 'not-text') {
    return `Файл не похож на обычный текст: так выглядят PDF, DOCX, картинки или текст не в UTF-8. Сохраните резюме как ${limits.resumeFormats[0]} в кодировке UTF-8 и выберите его снова.`;
  }
  return null;
}

// Полная проверка выбранного файла: имя и размер, затем содержимое (файл не больше предела).
export async function checkResumeFile(file: File, limits: UploadLimits): Promise<string | null> {
  const meta = checkResumeMeta(file, limits);
  if (meta !== null) return meta;
  const bytes = new Uint8Array(await file.arrayBuffer());
  return contentMessage(inspectResumeBytes(bytes), limits);
}

// Сервер считает символы Unicode (code points), а не UTF-16 единицы.
export function countChars(text: string): number {
  let count = 0;
  for (const _ of text) count += 1;
  return count;
}

export function vacancyError(text: string, touched: boolean, limits: UploadLimits): string | null {
  const length = countChars(text);
  if (length > limits.vacancyMaxChars) {
    const over = length - limits.vacancyMaxChars;
    return `Текст длиннее ${limits.vacancyMaxChars.toLocaleString('ru-RU')} символов на ${over.toLocaleString('ru-RU')}, поэтому его не примут. Сократите текст вакансии.`;
  }
  if (touched && isBlank(text)) {
    return 'Вставьте текст вакансии: без него не с чем сравнивать резюме.';
  }
  if (text.includes('\u0000')) {
    return 'В тексте есть недопустимый невидимый символ, поэтому его не примут. Скопируйте вакансию заново как обычный текст.';
  }
  return null;
}

export function emailError(email: string): string | null {
  const value = email.trim();
  if (value === '') return null;
  if (!value.includes('@')) return 'В адресе нет знака @, поэтому это не e-mail. Проверьте адрес.';
  return null;
}

export function passwordError(password: string): string | null {
  if (new TextEncoder().encode(password).length > 72) {
    return 'Пароль длиннее 72 байт, поэтому его не примут. Проверьте, что вставили именно пароль.';
  }
  return null;
}
