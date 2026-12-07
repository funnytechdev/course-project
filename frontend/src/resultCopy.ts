// Общие подписи для сохранённых результатов в истории и на экране анализа.
export const resultCopy = {
  title: 'Результат',
  label: 'Учебный балл сопоставления',
  compare: 'Сравнить ещё раз',
  back: 'К истории',
  vacancy: 'Исходный текст вакансии',
  loading: 'Загружаем результат…',
  history: 'История анализов',
  loadHistory: 'Загружаем историю анализов…',
  refreshHistory: 'Обновляем историю…',
  cachedHistory: 'Ниже — список, загруженный раньше.',
  newestFirst: 'Ваши анализы — сначала новые',
  newAnalysis: 'Новый анализ',
  emptyTitle: 'Анализов пока нет',
  emptyBody: 'Загрузите резюме и вставьте текст вакансии. Здесь появится первое сравнение.',
  upload: 'Загрузить резюме',
  more: 'Показать ещё',
  unnamed: 'Вакансия без заголовка',
  invalid: 'В ответе сервера неполные или некорректные данные анализа. Попробуйте загрузить результат снова.',
  unavailable: 'Сервис оценки не ответил корректно. Анализ не сохранён. Повторите сравнение позже.',
  score: (value: number) => `${value} из 100`,
  source: (source: string) => {
    if (source === 'mock-v1') return 'Демонстрационный балл · mock-v1';
    if (source === 'random-v1') return 'Случайный учебный балл · random-v1';
    if (source === 'score-v1') return 'Сравнение текстов · score-v1';
    return `Источник · ${source}`;
  },
  explanation: (source: string) => {
    if (source === 'mock-v1') return 'Браузер показал тестовый балл для демонстрации экрана.';
    if (source === 'random-v1') return 'В этой версии балл выбирался случайно, независимо от содержания документов.';
    if (source === 'score-v1') return 'Модель сравнила текст выбранного резюме с текстом этой вакансии.';
    return 'Сохранённый учебный результат для этой пары документов.';
  },
};

const dates = new Intl.DateTimeFormat('ru-RU', { dateStyle: 'medium', timeStyle: 'short' });
export const formatDate = (iso: string) => dates.format(new Date(iso));
