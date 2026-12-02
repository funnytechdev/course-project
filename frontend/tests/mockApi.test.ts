import { createMockApi } from '../src/api/mockApi';
import { deepEqual, equal, rejects } from './assert';

// Создаём подмену и проверяем её собственными понятными функциями.
const api = createMockApi();
const file = new File(['synthetic resume'], 'candidate.txt', { type: 'text/plain' });

await rejects(() => api.me(), 'вход без пользователя должен отклоняться');
await api.login({ email: 'learner-a@example.invalid', password: 'synthetic-password' });
equal((await api.me()).email, 'learner-a@example.invalid', 'email пользователя сохраняется');
deepEqual((await api.listAnalyses()).items, [], 'новая история пуста');

// Ноль — корректная оценка и не должен заменяться значением по умолчанию.
const first = await api.createAnalysis({
  resumeFile: file,
  vacancyText: '  Go backend и PostgreSQL\n',
});
equal(first.vacancy_text, '  Go backend и PostgreSQL\n', 'исходные пробелы и перенос сохраняются');
const second = await api.createAnalysis({
  resumeFile: file,
  vacancyText: 'React frontend и Docker',
});
equal(first.result.score, 0, 'backend-запись получает ноль');
equal(second.result.score, 100, 'frontend-запись получает сто');
equal((await api.getAnalysis(first.analysis_id)).result.score, 0, 'get ищет по ID');
deepEqual(
  (await api.listAnalyses()).items.map((item: { analysis_id: string }) => item.analysis_id),
  ['2', '1'],
  'история возвращается от новой записи к старой',
);

// Следующий отказ потребляется один раз.
api.failNext('createAnalysis');
await rejects(
  () => api.createAnalysis({ resumeFile: file, vacancyText: 'synthetic retry' }),
  'управляемый отказ должен отклонить Promise',
);
equal((await api.listAnalyses()).items.length, 2, 'отказ не создаёт запись');

console.log('mock_api_tests=PASS');
