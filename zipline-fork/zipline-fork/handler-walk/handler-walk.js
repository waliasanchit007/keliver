/*
 * Copyright (C) 2026 Keliver contributors
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
/*
 * The native functions that ask the interrupt handler, or count towards it, with a handler that runs
 * a script. The groups follow NativeWorkTest.kt, with small values: under handler-walk.c the engine
 * asks at nearly every step. Each call runs again for each of its polls, and at that poll the script takes
 * away what the call works on. A case fails by a memory error (the address sanitizer) or by not
 * ending; the call itself may throw.
 */
const GROUPS = [
  // Names that start like a number, looked up over typed arrays that only a prototype chain holds.
  [`
    var name = '1x', over = Object.create(new Uint8Array(4)), bytes = new Uint8Array(4);
    var far = Object.create(Object.create(new Float64Array(4))), array = [1, 2, 3];
    var long = '1'.repeat(1500), longer = long + 'x', proxy = new Proxy(over, {});
    var receiver = {}, big = 3n ** 5000n;
    class Fields { ['1x'] = 1; static ['-1x'] = 2; }
  `, [
    ...['1x', '-1x', '1e999', '-0.0000012345678901234567', '1'.repeat(24), '9'.repeat(40)].flatMap(n => [
      `over['${n}']`, `'${n}' in over`, `over['${n}'] = 1`, `far['${n}']`, `'${n}' in far`,
      `far['${n}'] = 1`, `bytes['${n}'] = 1`, `delete bytes['${n}']`, `delete over['${n}']`,
      `Object.defineProperty(bytes, '${n}', { value: 1 })`,
      `Object.defineProperty(over, '${n}', { value: 1, configurable: true })`,
      `Object.getOwnPropertyDescriptor(bytes, '${n}')`,
    ]),
    'over[name]', 'name in over', 'over[name] = 1', 'over[name]++', 'over[long]', 'long in over',
    'over[long] = 1', 'over[longer]', 'longer in over', 'over[longer] = 1', 'far[longer]',
    'Reflect.get(over, name, receiver)', 'Reflect.set(over, name, 1, receiver)',
    'Reflect.has(proxy, name)', 'proxy[name]', 'proxy[name] = 1', 'Object.hasOwn(over, name)',
    'over[big]', 'big in over', 'over[big] = 1', 'delete over[big]', 'receiver[big] = 1',
    'array[long] = 1', 'array[big] = 1', 'Object.defineProperty(array, long, { value: 1 })',
    'array.length = long', 'bytes[0] = long', 'bytes[1] = longer', 'bytes.fill(long)',
    'over.name = 1', 'with (over) { name }', 'with (over) { name = 2 }',
    'new Fields()', '({ ...over, [name]: 1 })', 'var { [name]: y, ...rest } = over',
    'Object.assign(over, { [name]: 1, [longer]: 2 })', 'Object.assign(bytes, { [name]: 1 })',
    'JSON.parse(\'{"1x":1,"-1x":2,"__proto__":3}\')', 'withSuper()',
  ]],
  [`
    var n = 300, a = 'a'.repeat(n), aCopy = ['a'.repeat(n - 1), 'a'].join('');
    var ab = [a, 'b'].join(''), ba = ['b', a].join(''), map = new Map([[1, 1], [a, 2], [aCopy + 'x', 3]]);
    var spaces = ' '.repeat(n), digits = '1'.repeat(n), wide = '\\u0416'.repeat(n);
    var accents = 'e\\u0301'.repeat(n / 2), sigmas = '\\u03a3'.repeat(n / 16);
    var percent = '%41'.repeat(n / 4), many = 'ab'.repeat(n / 2), parts = [a, ab, { toString() { return ba; } }];
    var rope = a; for (var j = 0; j < 40; j++) rope += many + j;
  `, [
    `ab.indexOf('b')`, `ba.lastIndexOf('b')`, `ab.includes('b')`, 'a.indexOf(aCopy)',
    'a.startsWith(aCopy)', 'a.endsWith(aCopy)', `a.replace(aCopy, '')`, 'a === aCopy', 'a < aCopy',
    'a.slice(1)', 'a.repeat(2)', 'a.padStart(n + 9)', `ab.split('b')`, `many.split('b')`, `many.split('')`,
    `many.replaceAll('a', 'cc')`, `many.replaceAll('a', '$&$$')`, `many.replaceAll('a', x => x + a)`,
    `a.charAt.call(['a', a], 0)`, 'spaces.trim()', 'wide.toLowerCase()', 'a.toUpperCase()',
    'sigmas.toLowerCase()', 'accents.normalize()', `accents.normalize('NFKD')`, 'accents.localeCompare(accents)',
    'wide.isWellFormed()', 'wide.toWellFormed()', 'a.link(a)', 'map.get(a)', 'map.has(rope)',
    'map.set(a + 1, 1); map.delete(a + 1)', 'Number(digits)', 'parseInt(digits)', 'parseFloat(digits)',
    'encodeURIComponent(wide)', 'encodeURI(a)', 'decodeURIComponent(percent)', 'decodeURI(a)',
    'escape(wide)', 'unescape(percent)', 'JSON.stringify(a)', `JSON.parse('"' + a + '"')`,
    'JSON.rawJSON(digits)', 'RegExp.escape(a)', 'parts.join(rope)', 'String.raw({ raw: parts }, a, ab)',
    'a.concat(ab, rope)', 'rope + parts', 'rope.at(-1)', 'rope + rope === rope', 'rope < rope + 1',
    'Symbol(rope).description', 'Symbol.for(rope)', '({ [rope]: 1 })[rope]', 'rope == rope + 0',
    'Date.parse(rope)', 'new Date(a)', '+rope', `eval('1 + ' + digits)`, `Function('x', 'return ' + digits)`,
    `eval('/' + a + '/')`, `eval('var ' + a + ' = 1')`, 'String.fromCodePoint(...Array(n).fill(97))',
  ]],
  [`
    var text = 'a'.repeat(60) + 'b' + 'a'.repeat(60), short = 'a'.repeat(80), replacement = 'c$&$1$<x>';
    var twice = new RegExp('^(a*)b' + '(?=\\\\1)'.repeat(10)), twiceIgnoringCase = new RegExp(twice.source, 'i');
    var backwards = new RegExp('(?:' + '(?<=\\\\1b(a*))'.repeat(4) + ')$'), named = /(?<x>a)(?<y>b)?/gd;
    var each = /a/g, sticky = /a*b/y, unicode = /[\\u{61}-\\u{7a}]/gv, straight = new RegExp('a'.repeat(50) + 'b');
    class Own extends RegExp { exec(s) { return super.exec(s); } }
    var own = new Own('a', 'g');
  `, [
    'twice.exec(text)', 'twiceIgnoringCase.exec(text)', 'backwards.exec(text)', 'straight.exec(text)',
    'sticky.exec(short)', '/^a*b/.test(short)', `short.replace(/^a*b/, '')`, 'short.split(/a{9}/)',
    'text.split(each)', 'text.match(each)', '[...text.matchAll(named)]', 'named.exec(text)',
    'text.replace(named, replacement)', 'text.replace(each, x => x + short)', 'text.replaceAll(each, text)',
    'text.replace(each, short)', 'text.search(straight)', 'text.match(unicode)', 'text.replace(own, replacement)',
    'text.match(own)', 'text.split(own)', 'own.test(text)', 'twice.toString()', 'twice.source; twice.flags',
    `new RegExp(short + '|' + text)`, 'new RegExp(twice)', 'each.compile(short)', 'new RegExp(short.repeat(9))',
    `new RegExp('(?<a>' + short + ')\\\\k<a>')`, `new RegExp('[' + text + ']', 'v')`,
  ]],
  [`
    var a = 3n ** 3000n, b = 7n ** 800n, decimal = a.toString(), hex = '0x' + a.toString(16);
    var equal = a + 1n - 1n, holder = { big: a }, bigs = [a, b, equal], map = new Map([[a, 1], [b, 2]]);
    var longs = new BigInt64Array(8), local = function() { var c = a; c *= b; c++; c += decimal; return c; };
  `, [
    'a * b', 'a * -b', '(a * b) / a', '(a * b) % b', 'b ** 3n', 'a.toString()', 'a.toString(36)',
    'a.toString(16)', 'a.toLocaleString()', 'BigInt(decimal)', 'BigInt(hex)', 'a == decimal', 'decimal == a',
    'a < decimal', 'decimal >= a', 'a + b', 'a - b', '-a', '~a', 'a & b', 'a << 100n', 'a >> 100n',
    'BigInt.asUintN(6000, a)', 'BigInt.asIntN(6000, a)', 'a === equal', 'a < equal', 'map.get(equal)',
    'map.set(a + 1n, 1)', 'holder.big *= b', 'holder.big++', 'holder[a] = b', `'' + a + b`, 'bigs.join()',
    'bigs.sort()', 'bigs.includes(equal)', 'longs.fill(a)', 'longs[0] = a', 'BigInt(Number.MAX_VALUE)',
    'Number(a)', 'parseInt(a)', 'a == 1.5e300', `eval(decimal + 'n')`, 'String(a)', 'a + decimal', 'local()',
  ]],
  [`
    var n = 200, bytes = new Uint8Array(n), doubles = new Float64Array(n / 2), other = new Int8Array(n);
    for (var j = 0; j < n; j++) { bytes[j] = j * 7; doubles[j] = -j; }
    var plain = { length: 40, 1: { valueOf() { return 7; } } }, longs = new BigInt64Array(9);
    var buffer = new ArrayBuffer(n, { maxByteLength: 2 * n }), tracking = new Uint8Array(buffer);
    var last = new Uint8Array(n); last[n - 1] = 1;
    var base64 = bytes.toBase64(), hex = bytes.toHex(), view = new DataView(buffer), iterable = new Set([1, 2, 3]);
    class Bytes extends Uint8Array { static get [Symbol.species]() { return Int8Array; } }
    var species = new Bytes(n / 4), over = Object.create(new Uint8Array(4));
  `, [
    ...['bytes', 'tracking', 'doubles'].flatMap(t => [
      `${t}.sort()`, `${t}.sort((x, y) => x - y)`, `${t}.toSorted()`, `${t}.toSorted((x, y) => y - x)`,
      `${t}.fill(1)`, `${t}.fill(1, 1)`, `${t}.reverse()`, `${t}.toReversed()`, `${t}.slice(1)`,
      `${t}.copyWithin(1, 0)`, `${t}.set(last)`, `${t}.set(plain)`, `${t}.set(other)`, `${t}.indexOf(9)`,
      `${t}.lastIndexOf(9)`, `${t}.includes(9)`, `${t}.with(0, 1)`, `${t}.join()`, `${t}.join(hex)`,
      `${t}.map(x => x)`, `${t}.filter(x => x & 1)`, `${t}.reduce((x, y) => x + y)`, `${t}.findLast(x => x > 999)`,
      `${t}.subarray(1).fill(2)`, `[...${t}]`, `Object.keys(${t})`, `Object.entries(${t})`, `JSON.stringify(${t})`,
      `new Uint8Array(${t})`, `new Float64Array(${t})`, `new Int8Array(${t}.buffer)`, `Array.from(${t})`,
      `for (var x of ${t}) x`, `for (var x in ${t}) x`, `[].concat(${t})`, `[].slice.call(${t}, 1)`,
    ]),
    'species.slice(1)', 'species.map(x => x)', 'new Uint8Array(plain)', 'Uint8Array.from(plain)',
    'Uint8Array.from(iterable)', 'Uint8Array.from(plain, x => x)', 'new Uint8Array(iterable)', 'bytes.toBase64()',
    'bytes.toHex()', 'Uint8Array.fromBase64(base64)', 'Uint8Array.fromHex(hex)', 'bytes.setFromBase64(base64)',
    'tracking.setFromBase64(base64)', 'tracking.setFromHex(hex)', 'tracking.toBase64()', 'tracking.toHex()',
    'buffer.slice(0)', 'buffer.transfer(n + 1)', 'buffer.resize(0); buffer.resize(n)', 'longs.sort()',
    'new Uint8Array(n)', 'view.setInt8(0, hex)', `over['1x']`, 'Atomics.add(tracking, 0, plain)',
    '[].sort.call(tracking)', '[].fill.call(tracking, 3)',
  ]],
  [`
    var n = 60, a = Array(n).fill(1).map((x, j) => ({ j, toString() { return 's' + (j * 7) % n; } }));
    var b = a.slice(), numbers = b.map((x, j) => (j * 7) % n), empties = Array(n), nested = [a, [b, [numbers]]];
    var sparse = { length: n, 3: a, 50: b }, strings = numbers.map(String), wide = Object.create(a);
    var proxy = new Proxy(a, {}); empties[n - 1] = 2;
    function f() { return arguments.length; }
    class Items extends Array {}
    var items = Items.from(numbers);
  `, [
    ...['a', 'numbers', 'strings', 'items', 'proxy', 'sparse', 'wide', 'empties'].flatMap(t => [
      ...[
        ['shift'], ['unshift', '1'], ['pop'], ['push', '1, 2'], ['slice', '1'], ['concat', 'b'],
        ['splice', '1, 2, 1'], ['toSpliced', '1, 1'], ['with', '1, 1'], ['toReversed'], ['reverse'],
        ['toSorted'], ['sort'], ['sort', '(x, y) => x < y ? -1 : 1'], ['fill', '1'], ['copyWithin', '1, 0'],
        ['flat', '3'], ['flatMap', 'x => [x, x]'], ['join'], ['toString'], ['indexOf', '-1'],
        ['lastIndexOf', '-1'], ['includes', '-1'], ['map', 'x => x'], ['filter', 'x => x'],
        ['every', 'x => true'], ['some', 'x => false'], ['forEach', 'x => x'], ['reduce', '(x, y) => y'],
        ['reduceRight', '(x, y) => y'], ['find', 'x => false'], ['findLast', 'x => false'], ['at', '-1'],
      ].map(([method, args]) => `[].${method}.call(${t}${args ? ', ' + args : ''})`),
      `Array.from(${t})`, `Array.from(${t}, x => x)`, `f.apply(null, ${t})`, `JSON.stringify(${t})`,
      `Object.entries(${t})`, `Object.freeze(${t})`, `${t}.length = 2`, `Reflect.construct(f, ${t})`,
    ]),
    '[...a]', 'f(...a)', 'Array.of(...a)', 'nested.flat(9)', 'nested.join()', 'Math.max(...numbers)',
    'String.fromCharCode(...numbers)', 'new Set(a)', 'new Array(...a)', '[...a.entries()]', 'var [x, , ...y] = a',
    'for (var x of a) x', 'for (var x in wide) x', 'a.values().map(x => x).filter(x => x).drop(3).take(9).toArray()',
    'a.values().flatMap(x => [x]).reduce((x, y) => y)', 'Iterator.from(a).some(x => false)',
    'f.bind(null, ...a)(...b)', 'numbers.sort((x, y) => { a.length = 0; return x - y; })',
  ]],
  [`
    var n = 40, object = {}, names = [], values = new Set(), numbered = {};
    for (var j = 0; j < n; j++) { object['name' + j] = { j }; names.push('name' + j); values.add({ j }); numbered[j * 3] = j; }
    var entries = Object.entries(object), json = JSON.stringify(object), map = new Map(entries), others = new Set(values);
    var deep = {}, construct = function() {}, target = {}, weak = new WeakMap();
    for (var j = 0; j < 30; j++) deep = Object.create(deep, { ['own' + j]: { value: j, enumerable: true } });
    var bound = function() {}; bound = bound.bind(null, ...Array(100).fill(1));
    var fail = function() { return new Error('e').stack; };
    Object.defineProperty(fail, 'name', { value: 'n'.repeat(500) });
    var proxy = new Proxy(object, { ownKeys(t) { return Reflect.ownKeys(t); } }), plainProxy = new Proxy(object, {});
    var getters = {};
    names.forEach(k => Object.defineProperty(getters, k, { get() { return [k]; }, enumerable: true, configurable: true }));
    function* generate() { yield* names; }
  `, [
    ...['object', 'numbered', 'deep', 'proxy', 'plainProxy', 'getters', 'names'].flatMap(t => [
      `Object.keys(${t})`, `Object.values(${t})`, `Object.entries(${t})`, `Object.assign({}, ${t})`,
      `Object.assign(target, ${t})`, `Object.getOwnPropertyDescriptors(${t})`, `Object.isFrozen(${t})`,
      `Object.isSealed(${t})`, `Object.seal(${t})`, `Object.freeze(${t})`, `Reflect.ownKeys(${t})`,
      `for (var k in ${t}) k`, `for (var k in ${t}) break`, `JSON.stringify(${t})`, `({ ...${t} })`,
      `var { name1, ...rest } = ${t}`, `${t}.missing`, `'missing' in ${t}`, `${t} instanceof construct`,
      `Reflect.set(${t}, 'missing', 1, {})`, `Object.setPrototypeOf({}, ${t})`, `Object.setPrototypeOf(${t}, {})`,
      `delete ${t}.name3`, `Object.defineProperties(target, Object.getOwnPropertyDescriptors(${t}))`,
    ]),
    'Object.fromEntries(entries)', 'Object.fromEntries(map)', 'Object.groupBy(names, k => k)',
    'Map.groupBy(names, k => k)', 'JSON.parse(json)', 'JSON.parse(json, (k, v) => v)',
    'JSON.stringify(object, names)', 'JSON.stringify(object, null, 2)', 'JSON.stringify(object, (k, v) => v)',
    'fail()', 'construct.prototype.isPrototypeOf(deep)', 'new Map(map)', 'new Map(entries)', 'new Set(values)',
    'values.union(others)', 'values.intersection(others)', 'values.difference(others)',
    'values.symmetricDifference(others)', 'values.isSubsetOf(others)', 'values.isSupersetOf(others)',
    'values.isDisjointFrom(others)', 'values.forEach(x => x)', 'map.forEach(x => x)', 'for (var x of map) x',
    'for (var x of values) values.delete(x)', 'map.clear()', 'new Set(values).clear()', 'bound()', 'new bound()',
    'gc()', '[...generate()]', 'weak.set(object, map); weak.get(object)', 'map.set(object, 1)', 'map.delete(names[0])',
    'object.toString()', 'getters.name1', 'deep.own3', 'deep.own3 = 1', 'Object.create(deep, entries)',
    `deep.__lookupGetter__('missing')`, 'new (class extends construct { x = names; #y = map; })()',
    'try { null.x } catch (e) { e.stack }', `new AggregateError(names, 'm', { cause: map })`,
    'Promise.all(names)', 'Promise.resolve(object).then(x => x)', 'new Date(2020, 1, 1).toString()',
    `new Function(...names, 'return name1')`, `eval('[' + json + ']')`,
  ]],
];

const cases = GROUPS.flatMap(([setUp, calls]) => calls.map(call => ({ setUp, call })));
const evaluate = eval; // indirect: in the global scope
const base = new Set(Object.getOwnPropertyNames(globalThis));
const prototypes = new Map();
let watched = [];

function withSuper() {
  return { __proto__: over, get() { super['1x'] = 1; return super['1x']; } }.get();
}

function setUpCase(setUp) {
  evaluate(setUp);
  watched = Object.getOwnPropertyNames(globalThis).filter(k => !base.has(k));
  prototypes.clear();
  for (const k of watched) {
    const v = globalThis[k];
    if (Object(v) === v) prototypes.set(k, Object.getPrototypeOf(v));
  }
}

function attempt(f) {
  try { f(); } catch (e) { /* frozen, detached or without its prototype */ }
}

function forEachObject(f) {
  for (const k of watched) {
    const v = globalThis[k];
    if (Object(v) === v) f(v, k);
  }
}

function churn() { // so that memory that was freed is used again, and the collector has run
  const kept = [];
  for (let i = 0; i < 8; i++) kept.push({ i }, [i], 'x'.repeat(i * 9 + 1) + i);
  gc();
}

/** Replaces what the values are made of and puts it back: the call goes on as before. */
function touch() {
  forEachObject((v, k) => {
    const prototype = prototypes.get(k);
    attempt(() => Object.setPrototypeOf(v, ArrayBuffer.isView(prototype) ? new Uint8Array(4) : Object.create(prototype)));
    attempt(() => {
      if (Array.isArray(v)) { const copy = v.slice(); v.length = 0; v.push(...copy); }
      else if (v instanceof Map) { const copy = [...v]; v.clear(); copy.forEach(([x, y]) => v.set(x, y)); }
      else if (v instanceof Set) { const copy = [...v]; v.clear(); copy.forEach(x => v.add(x)); }
      else if (v instanceof RegExp) { const i = v.lastIndex; v.compile(v.source, v.flags); v.lastIndex = i; }
      else if (v instanceof ArrayBuffer && v.resizable) { const n = v.byteLength; v.resize(0); v.resize(n); }
      else if (typeof v === 'object') { v.touched = [k]; delete v.touched; }
    });
  });
  churn();
}

/** Takes the values' contents away. */
function empty() {
  forEachObject(v => {
    attempt(() => {
      if (Array.isArray(v)) v.length = 0;
      else if (v instanceof Map || v instanceof Set) v.clear();
      else if (v instanceof RegExp) v.compile('x');
      else if (v instanceof ArrayBuffer) v.resizable ? v.resize(0) : v.transfer();
      else if (ArrayBuffer.isView(v)) v.buffer.resizable ? v.buffer.resize(0) : v.buffer.transfer();
    });
    attempt(() => { for (const name of Reflect.ownKeys(v)) delete v[name]; });
    attempt(() => Object.setPrototypeOf(v, null));
  });
  churn();
}

/** Forgets the values: only the running call holds them. */
function forget() {
  for (const k of watched) globalThis[k] = null;
  churn();
}

function both() {
  empty();
  forget();
}

function runCase({ setUp, call }) {
  let runs = 0;
  for (const script of [touch, empty, forget, both]) {
    // touch() at every poll of one run (0), the others at one poll each: all of the first, then fewer.
    for (let k = script === touch ? 0 : 1; ; k = k < 40 ? k + 1 : Math.ceil(k * 1.3)) {
      note(`${call} (${script.name}, poll ${k})`);
      setUpCase(setUp);
      const f = evaluate(`(function() { ${call}; })`);
      arm(script, k);
      attempt(f);
      const polls = disarm();
      runs++;
      if (script === touch || polls < k) break;
    }
  }
  for (let k = 1; ; k = k < 40 ? k + 1 : Math.ceil(k * 1.3)) { // the handler says stop
    note(`${call} (stop, poll ${k})`);
    setUpCase(setUp);
    const polls = stop(evaluate(`(function() { ${call}; })`), k);
    churn();
    runs++;
    if (polls < k) break;
  }
  return runs;
}

CASE < 0 ? cases.length : runCase(cases[CASE]); // the script's value, for handler-walk.c
