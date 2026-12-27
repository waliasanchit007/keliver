// Compares two builds of the engine on a device: run it with each build's run-js (`apply.sh
// qjs-android`), one after the other and more than once. Prints each workload's fastest and median
// time of 30 runs, in milliseconds. A minute or so on a slow phone.
const workloads = {
  loop() { let s = 0; for (let i = 0; i < 1000000; i++) s = (s + i * 3) | 0; return s; },
  objects() { let o; for (let i = 0; i < 100000; i++) { o = { a: i, b: { c: i } }; o.a += o.b.c; } return o.a; },
  calls() { function fib(n) { return n < 2 ? n : fib(n - 1) + fib(n - 2); } return fib(23); },
  arrays() {
    const a = []; for (let i = 0; i < 80000; i++) a.push(i);
    const t = a.reduce((x, y) => x + y, 0); a.every(x => x >= 0); a.indexOf(-1); a.includes(-1); a.lastIndexOf(-1);
    return t;
  },
  arrayLikes() {
    const o = { length: 50000 }; for (let i = 0; i < 50000; i++) o[i] = i;
    [].indexOf.call(o, -1); [].includes.call(o, -1); return [].every.call(o, () => true);
  },
  iterators() { const a = Array(100000).fill(1); let t = 0; for (const v of a) t += v; return t; },
  maps() {
    const m = new Map(); for (let i = 0; i < 40000; i++) m.set('k' + (i % 5000), i);
    let t = 0; m.forEach(v => { t += v; }); for (let i = 0; i < 5000; i++) m.delete('k' + i); return t;
  },
  strings() { let s = ''; for (let i = 0; i < 100000; i++) s += 'ab' + (i & 7); return s.length + s.indexOf('b8'); },
  json() {
    const a = []; for (let i = 0; i < 4000; i++) a.push({ id: i, name: 'item ' + i, tags: ['x', 'y'] });
    return JSON.stringify(JSON.parse(JSON.stringify(a))).length;
  },
  bigints() { let a = 0n; for (let i = 0; i < 150000; i++) { a = BigInt.asIntN(64, a * 31n + 7n); if (a < 0n) a = -a; } return a; },
  patterns() { let n = 0; for (let i = 0; i < 15000; i++) if (/([a-z]+)-(\d+)/.test('some text item-' + i)) n++; return n; },
};

for (const [name, run] of Object.entries(workloads)) {
  const times = [];
  for (let i = 0; i < 34; i++) {
    const start = Date.now();
    run();
    if (i >= 4) times.push(Date.now() - start);
  }
  times.sort((x, y) => x - y);
  print(name.padEnd(12), times[0].toFixed(2).padStart(9), times[times.length >> 1].toFixed(2).padStart(9));
}
