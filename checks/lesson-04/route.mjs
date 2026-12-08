import assert from 'node:assert/strict';
import { readFile } from 'node:fs/promises';

const phase = process.argv[2];
const base = 'http://127.0.0.1:5173/api/v1';
const login = await fetch(base + '/auth/login', {
  method: 'POST',
  headers: { 'Content-Type': 'application/json' },
  body: JSON.stringify({ email: 'learner-a@example.invalid', password: process.env.SEED_PASSWORD }),
});
assert.equal(login.status, 200);
const cookie = login.headers.get('set-cookie').split(';')[0];
const request = (path, options = {}) => fetch(base + path, { ...options, headers: { cookie } });
const get = async (path) => {
  const res = await request(path);
  assert.equal(res.status, 200);
  return res.json();
};
const create = async (vacancy, status) => {
  const form = new FormData();
  form.append('resume_file', new Blob([await readFile('/testdata/resume.txt')]), 'synthetic.txt');
  form.append('vacancy_text', vacancy);
  const res = await request('/analyses', { method: 'POST', body: form });
  assert.equal(res.status, status);
  return res.json();
};
const vacancy = await readFile('/testdata/vacancy.txt', 'utf8');
const list = async () => (await get('/analyses')).items;
assert.equal((await get('/me')).email, 'learner-a@example.invalid');
const legacy = await get('/analyses/1');
assert.equal(legacy.score_source, 'random-v1');
assert.equal(legacy.result.score, 42);
const before = await list();
if (phase === 'offline') {
  assert.equal((await create(vacancy, 502)).error.code, 'dependency_failed');
  assert.deepEqual(await list(), before);
  assert.deepEqual(await get('/analyses/' + before[0].analysis_id), before[0]);
} else {
  if (phase === 'initial') {
    assert.deepEqual(before, [legacy]);
    for (const invalid of ['fixture-slow', 'fixture-missing']) {
      assert.equal((await create(invalid, 502)).error.code, 'dependency_failed');
      assert.deepEqual(await list(), before);
    }
  }
  const created = await create(vacancy, 201);
  assert.equal(created.score_source, 'score-v1');
  assert.equal(created.result.score, 0);
  assert.deepEqual(await get('/analyses/' + created.analysis_id), created);
  assert.deepEqual(await list(), [created, ...before]);
}
console.log('PASS', phase);
