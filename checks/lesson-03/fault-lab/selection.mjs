// Isolated teaching example, not a finished MobX store or UI.
// Локальные проверки не зависят от встроенных модулей среды.
const assert = {
  equal(actual, expected) {
    if (!Object.is(actual, expected)) throw new Error(`Ожидалось ${String(expected)}, получено ${String(actual)}`);
  },
  deepEqual(actual, expected) {
    if (JSON.stringify(actual) !== JSON.stringify(expected)) throw new Error('Структуры не совпали');
  },
  notEqual(actual, expected) {
    if (Object.is(actual, expected)) throw new Error(`Значения не должны совпадать: ${String(actual)}`);
  },
};
const deferred = () => {
  let resolve, reject;
  const promise = new Promise((yes,no) => { resolve=yes; reject=no; });
  return {promise,resolve,reject};
};

async function exercise(guarded) {
  let generation=0;
  let current=null;
  let error=null;
  const a=deferred(), b=deferred(), a2=deferred();
  async function select(promise) {
    const own=++generation;
    current=null;
    try {
      const value=await promise;
      if (!guarded || own===generation) current=value;
    } catch (e) {
      if (!guarded || own===generation) error=e.message;
    }
  }
  const first=select(a.promise), second=select(b.promise), third=select(a2.promise);
  a2.resolve({id:'A',revision:2}); await third;
  b.reject(new Error('stale B failure')); await second;
  a.resolve({id:'A',revision:1}); await first;
  return {current,error};
}
const broken=await exercise(false);
assert.notEqual(broken.current.revision,2);
assert.notEqual(broken.error,null);
const fixed=await exercise(true);
assert.deepEqual(fixed,{current:{id:'A',revision:2},error:null});
console.log('PASS: stale A–B–A and stale rejection reproduced; generation guard verified.');
