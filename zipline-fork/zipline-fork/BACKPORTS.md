# Upstream QuickJS fixes in the fork's engine patch

`patches/quickjs-2026-06-04-backports.patch` is the QuickJS 2026-06-04 release plus fixes taken
from Bellard's repository (github.com/bellard/quickjs). This file records the triage of every
upstream commit from `04be246` to `a62efe5` (master, **last looked at 2026-12-27**) that touches the
engine files Zipline vendors (`quickjs.c`, `quickjs.h`, `libregexp`, `libunicode`, `cutils`, `dtoa`,
the atom and opcode tables). Each change in the patch is marked in the source with
`Keliver fork (NF2): backport of bellard/quickjs <sha>`, except the four size guards, the four
Map and Set fixes, the suspended limits, the interruption fixes and the deferred jobs (with the
`JS_RunGC` guard) that are the fork's own, marked `Keliver fork (NF2): not in bellard/quickjs`
("Keliver-only fixes", below).

**A look is due before each Keliver release:** triage the commits after the one named above, add
them to the table, and move the commit and the date. Look at Zipline's trunk
(github.com/cashapp/zipline) at the same time. Zipline was last looked at on 2026-12-27, from
1.28.0 up to `eb45ce3` (2026-12-17), and nothing was taken: dependency and CI updates, and a
heartbeat for the development server (`3bd6497`, `e958134`), which Keliver does not use.

The rules applied:

- **Taken:** fixes Kotlin/JS output or Zipline can reach (BigInt, which `Long` compiles to; the
  bytecode reader, which loads every guest; string conversion through the bridges), and every hunk
  that fixes a double free, a use after free, or a leak on an error or out-of-memory path, in code
  the 2026-06-04 release has. A host can set Zipline's `memoryLimit`, so allocation failures are
  reachable.
- **Partly:** only the hunks that meet that bar; the rest of the commit is listed with a reason.
- **Not needed:** a feature, a spec-conformance change, code the release does not have, or a
  path Zipline does not reach, with no memory-safety effect.
- **Out of scope:** changes the engine's shape, the bytecode format, the opcodes or the built-in
  atoms (`zipline-bytecode` reads the atom numbering), or needs a later feature (Intl, Temporal,
  NaN-boxing, `using`).

No taken hunk changes `BC_VERSION`, the opcodes, the built-in atoms or what the bytecode writer
emits; the reader changes only validate input, fix leaks, or set property flags after reading.

## The commits, newest first

| Commit | Verdict | Reason |
|---|---|---|
| a62efe5, fe8a8bd Intl | out of scope | Intl |
| 83a4ce6, 31bec68, 84add02 Temporal | out of scope | Temporal |
| 21d1c2c test262 | not needed | tests |
| 878348d legacy RegExp features | out of scope | feature |
| 05ea3cc BigInt comparison | **taken** | both hunks, relational and equality: `Long` as BigInt |
| e665695 Temporal | out of scope | Temporal |
| 916d17e, 41e5cae Intl | out of scope | Intl |
| 8509f00 content type in TypedArray.prototype.set | not needed | spec |
| 53d79c2 order of steps in Date.prototype.setYear | not needed | spec |
| 3ec3803 iterator closing | not needed | spec |
| 6daaa0f, 6c79a50 | not needed | no memory effect; tests |
| 0100e10 optimisation | not needed | performance |
| 7cef0c6 Promise.allSettled flag | not needed | spec |
| 84142c4 BigInt typed array from an empty non-BigInt one | not needed | spec |
| faeb394 `this` in groupBy | not needed | spec |
| 12bdf7c RegExp buffer boundaries | out of scope | feature |
| 377a45b, acb82c6 iterator helpers' return, Iterator.prototype.constructor | not needed | spec, no memory fix |
| 1cbb32a order of the Array length checks | not needed | spec |
| c7addb3, c11aabf follow-ups of 8922f5a | not needed | they fix code the release does not have |
| 585a4ab return() in spread calls | not needed | spec |
| 5e3c867 double free in js_iterator_zip | not needed | the release has no `Iterator.zip` |
| a02eef1 array iterator (#647) | **taken** | `next()` holds the array while it reads its length |
| dab790c immutable buffers | out of scope | feature |
| 1febd3c, 3fe7cd5 Proxy invariants and other conformance | not needed | spec |
| 8922f5a Map and Set rewritten | not needed as a whole | a rewrite with two follow-ups so far; what the release's code needed is fixed in place ("Keliver-only fixes", below) |
| 802848b `length` with a destructured rest parameter | not needed | spec |
| 3882abf, 88d5d76 quickjs-libc, documentation | not needed | not in Zipline |
| 0e04abf error type in ArrayBuffer.prototype.transfer | not needed | spec |
| 4133ff4 | **partly** (one hunk) | the leak in `js_object_isSealed`; the rest has no memory effect |
| 5e0646c indexOf and includes on an array that grows during the call | not needed | a wrong result only; every read is bounds-checked |
| 6d0b7e1 CreateDataProperty in the Array constructor | not needed | spec |
| a6eea6a, 4cbdf17 | not needed | no memory effect |
| 9984f4f, 96faa78, ef661c3, 55436af, b5fe2d4 | not needed | no memory effect |
| 9032e44 closure variable count | **taken** | the count is stored on 16 bits: more is a SyntaxError. Kotlin/JS output is far below it |
| 3cd97a8 | not needed | goes on with an exception pending; nothing is read or written out of bounds |
| fa8665b array methods poll the interrupt handler | **taken** | `every` and its siblings, `reduce`, `includes`, `indexOf`, `lastIndexOf` and `find` can be stopped by a host's `interruptHandler` on an array-like of any length |
| 2519774 size computations | not needed | not reachable at sizes a device can allocate; the ones a 32-bit host reaches are guarded ("Keliver-only fixes", below) |
| a6da4a3 | not needed | the same reason as e8b6919, below |
| 0a0f817 | not needed | no memory effect |
| 1eb3862 NaN-boxing | out of scope | NaN-boxing (e621135) not taken |
| 1eba383, 76feca5 `with` | not needed | Kotlin/JS emits no `with`; its loops already poll the interrupt handler |
| 7e59fe8, c4b449c, c9d81f5, fbc494b, 2f97a49, 8cf856b | not needed | no memory effect |
| dfe36a8 leaks | **taken** | leaks on error paths; adapted to the release's code |
| b833931 | **taken** | the prototype leaked on an error path |
| 557d843, d28175a | **taken** | a chain of bound functions, or of iterator helpers, throws "stack overflow" |
| b50e8fc | **taken** | a string that is an atom is no longer extended in place |
| 3579302 | **taken** | an exception was used as an object |
| 64049e7 | **taken** | the compiler checks the index before it emits it |
| e585640 intl DateTimeFormat OOM leaks | out of scope | Intl |
| 3cbe3f2 OOB in Intl.NumberFormat | out of scope | Intl |
| 681f105 intl buffer overflow | out of scope | Intl |
| 8120a9e temporal timezone validation | out of scope | Temporal |
| b19b2ec object spread with strings (#611) | not needed | `{..."ab"}`; Kotlin/JS emits no object spread |
| e5ac135 test_worker.js | not needed | test only |
| f2e4461 temporal date bound checks | out of scope | Temporal |
| 014389e quickjs-libc JSWaker | not needed | quickjs-libc, not in Zipline |
| 56d38b8 JS_GetTypedArrayBuffer with resizable buffers (#608) | not needed | API Zipline does not call |
| 813636e ArrayBuffer release callback called twice (#606) | **taken** | a double free: `JS_DetachArrayBuffer` and `transfer` released the data but kept the free function, so finalizing the detached buffer called it again. With the release's own buffers that call gets `NULL` and is harmless, and Zipline registers no external buffers; taken because it is a double free in code the release has. Both hunks (the second one's neighbour, immutable buffers, is not in the release and not needed) |
| 3cddd4c waitAsync polling in quickjs-libc | not needed | quickjs-libc |
| e36f864 malloc error handling in JS_DefineProperty (#604) | not needed | fixes the out-of-line getter/setter allocation, which the release does not have (it stores them inline) |
| 092277a iterator read twice in js_append_enumerate | not needed | observable only with a getter on `[Symbol.iterator]` during spread/for-of setup; spec order |
| 66fdddf ToIndex on maxByteLength | not needed | resizable ArrayBuffer option, spec |
| 3134fbd tests for Array iterator length | not needed | tests |
| e25861c invalid js_get_length32 (#597) | not needed | array-likes over 2^32 elements and proxy `ownKeys` over 2^31 give a truncated length; every read is a property get, so nothing reads out of bounds (the 32-bit wrap it leaves in `ownKeys` is guarded in "Keliver-only fixes" below) |
| 673c622 regexp after template/private field (#596) | not needed | parser; Kotlin/JS emits neither before a `/` |
| 88130c0 seal template objects when deserializing (#598) | **taken** | bytecode reader |
| af2e282 extensibility test for generic arrays (#593) | not needed | spec, non-extensible sparse arrays |
| b25da59 add_fast_array_element OOM (#576) | not needed | after an allocation failure `length` is one too large (reads are checked against the element count, so no overflow); the 2^31-element guard is unreachable in a phone's memory |
| f68db0e NULL object references in deserializer | **taken** | bytecode reader, a NULL dereference |
| 0943061 JS_DefinePropertyValueC + error handling | **partly** (2 of 25 hunks, and the helper) | a double free in `Promise.withResolvers` and a leak in `JS_AddIntrinsicTypedArrays`; every hunk below |
| 712e8c0 import-bytes | out of scope | feature (modules) |
| 5e741b8 exported ArrayBuffer helpers | not needed | API |
| 1d3ae04 immutable ArrayBuffer | out of scope | feature |
| 28e801a import-text | out of scope | feature |
| 1cc7446 sort same-value optimisation | not needed | spec (comparator call count) |
| e8b6919 var refs fit on 16 bits (#589) | not needed | a function capturing more than 65,535 variables, which Kotlin output does not produce; the truncated index lands on the wrong variable, not out of bounds; about 110 lines in the compiler (maintainer's decision, 2026-11-23) |
| c530305 symbol leak in JS_ValueToAtom (#590) | **partly** (one hunk) | the `JS_ValueToAtom` leak; the rest is a signature cleanup |
| 809cf73 arm64 NaN-boxing only on macOS | out of scope | NaN-boxing (e621135) not taken |
| 2833510 test262 update | not needed | tests |
| af0af7f DataView byteLength out of bounds | not needed | spec: the getters return 0 instead of throwing |
| de4c9e0, c3469d6, aac9bc5 Iterator.prototype.reduce/flatMap/concat | not needed | iterator helpers; Kotlin does not use them |
| 3c4c6ed slow Array truncation (#585) | not needed | performance; the release's loop re-reads the shape after each delete |
| ca2c752 removed warnings | not needed | no behaviour change |
| e621135 NaN-boxing on 64-bit targets | out of scope | changes `JSValue` |
| da278b8 error stack accessor | out of scope | feature, changes Error objects |
| 5febaaa JS_AutoInitProperty OOM (#580) | not needed | in the release a failed lazy initialisation leaves `undefined` and leaks the value being set (`JS_SetPropertyInternal`) or the initial value (`js_create_var_ref` failing): leaks after an allocation failure, no double free or use after free; the main change is retry behaviour |
| 552d5eb leak in JS_ToCStringLen2 (#587) | **taken** | the JNI and iOS bridges convert strings through it |
| 7852f3a negative BigInt vs negative float (#583) | **taken** | `Long` as BigInt |
| 0fa1e6a allow JS_SHORT_BIG_INT_BITS < JS_LIMB_BITS | not needed | short BigInts are limb-sized in the release (only NaN-boxing changes that) |
| ef5c6e3 BigInt decrement with 64-bit limbs | **taken** | `Long` as BigInt |
| 19d6bd8 module namespace names | not needed | ES modules; Zipline loads its own module format |
| 0808cbc nonextensible-applies-to-private | out of scope | proposal |
| 1ec58aa await return() in for-await | not needed | Kotlin emits no for-await |
| f8199dc template literal substitution | out of scope | removes the `concat` atom (renumbers the built-in atoms) and changes the compiled code |
| 888481d faster String.prototype.concat | not needed | performance |
| 1134912 Proxy ownKeys primitive result | not needed | spec |
| 44e85b1 os.chdir/std.setenv arity | not needed | quickjs-libc |
| 9a0197f sort writes back every element | not needed | spec (frozen arrays) |
| cd97c2b use after free in build_backtrace (#529) | **taken** | every thrown Error builds a backtrace. Adapted: the release stores the stack with `JS_DefinePropertyValue`, not upstream's later `object_data` (da278b8). The new early exits still leak the backtrace buffer after an allocation failure, as upstream's do |
| 79f58c1 leak in JS_ReadBigInt | **taken** | bytecode reader |
| 817509a infinite loop in unicode_script | **taken** | libunicode, `\p{Script=…}` after an allocation failure |
| 4490e58 intl use after free | out of scope | Intl (not in the release) |
| f2eb204 Atomics.waitAsync | out of scope | feature |
| cac7287 pretty printing of symbol names | not needed | `JS_PrintValue`, unused |
| 7d1c13c, b763a91 run-test262 / CI | not needed | not engine |
| e2dc3eb, adc9db3, c1b906c Intl.Locale / Temporal | out of scope | Intl/Temporal |
| c4f63e1, 0709d6b explicit resource management (`using`) | out of scope | removes `OP_dispose_scope` (opcodes) |
| 84e723f compilation fixes | not needed | for later features |
| 3ad6280, 40dd0a9, 7bb3e9e, 3e7f88c, ec87e1a, ba41893, 0684981 Promise.allKeyed, iterator chunking/includes/join/zip, Array.fromAsync | out of scope | features |
| 4d56487 removed memory leak | not needed | temporal.c only |
| c2eaa5f CI | not needed | not engine |
| a37f62a, ea3deb1, bcb9ad1 duration rounding, int128 | out of scope | Temporal |
| 9d01a96, 7377176, 9c4f6af warnings, Makefile, missing file | not needed | build/Temporal |
| 97f64ef Temporal and Intl | out of scope | about 86k lines |
| 7b1b755, 7cf7315, c2a11b8, c28c623, d81806f, bf81c10, a98785d, 52c9b6e, 7693ca9, 4b0addb API exports | not needed | API for Intl/Temporal |
| 55c5f0b class elements after a line terminator (#567) | not needed | parser edge case (`get`/`set`/`static` then a newline); Kotlin/JS output does not produce it |
| 535a7c2, ce0dbb7, efc48a3, 13876a2, fce112d, 1aa7429, 8e68fcf, df8de73, cfc9464, 4984249 spec conformance (defineProperties order, Proxy invariants, bind prototype, name inference, super assignment, module exports, Promise.try, Annex B, yield/await parsing, empty catch value) | not needed | test262 conformance in paths Kotlin output does not exercise |
| 27e2503, dbbb3dc test exclusions | not needed | tests |
| 8ac9d9b TypedArray.prototype.at | not needed | spec (which length a negative index is checked against after a resize); the read goes through `JS_GetPropertyInt64` either way, so nothing reads out of bounds |
| abf571a iterator helpers return/next | not needed | iterator helpers |
| 22f8302 JS_PrintValue comment | not needed | comment |
| 5b6356a ArrayBuffer.prototype.resize ToIndex | not needed | spec |
| 90ab6e2 JS_ToBigInt128 | not needed | API |
| 0d9e585 32-bit JS_ToBigInt64 | **taken** | for parity: unreachable on the release, where a short BigInt is as wide as a limb and every one-limb value is made short, so the one-limb branch never runs, on any host |
| a38171d run-test262 | not needed | not engine |
| 21cbd86 JS_ToInt64SatF, String.prototype.repeat | not needed | `repeat` with ±Infinity/NaN counts throws the right error; the helper hunk needs iterator helpers |
| c8ef889 leak in Atomics.store (#537) | not needed | a leak of the converted value when the array is detached or the index is out of bounds; no double free or use after free; Kotlin output does not use Atomics |
| d88b1ed iterator take/drop limits | not needed | iterator helpers |
| c17f7fc BigInt.asUintN (#557) | **taken** (replaces the fork's own fix) | `Long` as BigInt; upstream's code verbatim (maintainer's decision, 2026-11-23) |
| a479eff regexp unicode-set parsing (#520) | not needed | `v`-flag regexps; Kotlin's Regex does not emit `v` |
| 87dc7cb JS_NewSymbol | not needed | API |
| f835c1d test262 update | not needed | tests |

Between the 2026-06-04 tarball and `04be246` (outside the range): 445624b, 8f0c037, 088cf5e and
762e6fc (inlined equality and relational operators, and a typo fix to them), 42d08be (faster
slice/splice), 04be246 (run-test262). All performance work, not taken; the BigInt fixes were
checked against the tarball's code.

## The hunks of 0943061

`0943061` adds `JS_DefinePropertyValueC`, which defines a property without taking ownership of the
value, and moves most callers to it. Most hunks replace `JS_DefinePropertyValue(…,
JS_DupValue(ctx, v), …)` with `JS_DefinePropertyValueC(…, v, …)`: the same reference counts on
every path, so no fix. Others start checking a result that was ignored; there the value was
already freed by the failed call, so ignoring the error leaves an exception pending but frees
nothing twice and leaks nothing.

| Hunk (function) | In the release? | Taken? | Why |
|---|---|---|---|
| `JS_DefinePropertyValueC` added; `JS_DefinePropertyValue` calls it | yes | partly: the helper | `js_promise_withResolvers` needs it; `JS_DefinePropertyValue` is left as it was (the rewrite is equivalent) |
| `js_instantiate_prototype` | yes | no | equivalent rewrite |
| `js_op_define_class` (two calls) | yes | no | equivalent rewrite |
| `js_parse_with_clause` | yes | no | equivalent rewrite |
| `JS_SetConstructor2` (two calls) | yes | no | equivalent rewrite |
| `js_object_getOwnPropertyDescriptor` | yes | no | equivalent rewrite |
| `js_function_bind` (`length`, `name`) | yes | no | result now checked; the failed call had freed the value, no memory error |
| `js_error_constructor` (`message`, `cause`, `errors`) | yes | no | result now checked; no memory error |
| `js_error_constructor` (`SuppressedError`) | no | no | SuppressedError comes with `using` (out of scope) |
| `js_error_set_stack` | no | no | the stack accessor (da278b8, out of scope) |
| `js_aggregate_error_constructor` | yes | no | result now checked; no memory error |
| `js_iterator_constructor_getset` | yes | no | equivalent rewrite |
| `js_iterator_proto_set_toStringTag` | yes | no | equivalent rewrite |
| `js_string_constructor` (`length`) | yes | no | result now checked; no memory error |
| `js_regexp_exec` (two group hunks) | yes | no | equivalent rewrite: the release's error path frees its own reference and the failed call freed the duplicate |
| `JS_JSONStringify` | yes | no | equivalent rewrite |
| `js_create_desc` | yes | no | results now checked; no memory error |
| `js_proxy_revocable` | yes | no | results now checked; the release frees nothing twice (`obj` is never freed on its `fail` path) |
| `js_object_groupBy` | yes | no | equivalent rewrite |
| `js_new_suppressed_error` | no | no | `using` (out of scope) |
| `js_promise_withResolvers` | yes | **yes** | a **double free**: a failed `JS_DefinePropertyValue` had already freed the promise or resolving function, and the `exception:` label freed it again. Upstream's function verbatim |
| `js_promise_all_resolve_element` | yes | no | equivalent rewrite |
| `js_promise_allKeyed_resolve_element` | no | no | `Promise.allKeyed` (out of scope) |
| `JS_AddIntrinsicBaseObjects` (`globalThis`) | yes | no | equivalent rewrite |
| `js_atomics_wait_result` | no | no | a double free, but in `Atomics.waitAsync` (f2eb204, out of scope); the release's `Atomics.wait` has no such path |
| `JS_AddIntrinsicTypedArrays` | yes | **yes** | a **leak**: `Array.prototype.toString` was not freed when reading `%TypedArray%.prototype` failed during context creation |

## Keliver-only fixes

### Map and Set (from `1.28.0-keliver.3`)

Before the queue below, freeing a key or a value could run JavaScript at once: Zipline's
`FinalizationRegistry` called back when an object was freed, and that callback could use the same
Map or Set. It can also free an
iterator that holds the next record. Upstream rewrote this code (`8922f5a`, with two follow-ups
by 2026-12-27) and has no such registry; the fork keeps the release's code and orders its steps:

| Function | What it does now |
|---|---|
| `map_delete_record_internal` | finishes the record first and frees the key and the value last |
| `js_map_set` | stores the new value, then frees the old one |
| `js_map_clear` | holds the current record while it reads the next one, ends at the record that was the last when it began, and takes out records that a growing hash table put back; entries a callback adds stay |
| `js_map_forEach` | frees the callback's result before it reads the next record |

`QuickJsHardeningTest` runs them on every host.

Since the queue below, no callback runs while a record is being freed, so the queue is the general
fix. These orderings stay: they cost nothing and keep the code safe if anything else frees there.

### Finalization callbacks at a safe point (from `1.28.0-keliver.3`)

Zipline's `FinalizationRegistry` called the guest's callback from the engine's free routine, so it
ran in the middle of whatever was freeing the object: a property being replaced, an array being
shrunk, a collection. Now:

| Where | What it does now |
|---|---|
| `JS_EnqueueDeferredJob`, `JS_RunDeferredJobs`, `JS_HasDeferredJobs` (new, `quickjs.c`, `quickjs.h`) | a job lives in a list the runtime owns, linked through memory its owner gave, so queuing allocates nothing. Jobs run oldest first, and only at a safe point: no JavaScript on the stack, no collection under way, the runtime not being freed, the queue not already running. A job that reports an interruption ends the run and the rest wait for the next safe point. Jobs left when the runtime is freed are given back after every finalizer has run, and run no JavaScript |
| `JS_RunGC` | returns at once when a collection is already under way |
| `finalization-registry.c` | the free routine queues the callback; `runFinalizationCallbacks()` runs the queue. The queue entry comes from the engine's allocator with the finalizer, so callbacks waiting to run count against the memory limit. A pending or uncatchable exception stays as it was, what a callback throws or returns is dropped, and an interrupted callback keeps the guest interrupted. As before, an interrupted callback is not run again: if the interruption came before the registry forgot it, its entry stays |
| `quickjs-jni.cpp`, `QuickJs.kt`, `InboundCallChannel.kt` | run the queue when a host call returns: evaluate, compile, every inbound call and disconnect, the channels' setup, and `gc()`. On the JVM a pending Java exception is held while it runs and thrown again after |

The callbacks run in the order the old code ran them. `QuickJsHardeningTest` runs the cases on
every host: a callback that reads a value being replaced, one that collects garbage, one that
allocates past the threshold, an interrupted one, and callbacks after an evaluate, an inbound call,
a failed inbound call, a disconnect and `gc()`. `MemoryLimitTest` fills the queue past a small
limit and expects out of memory.

### Compiling without the memory limit (from `1.28.0-keliver.3`)

`JS_SuspendLimits` and `JS_RestoreLimits` (`quickjs.c`, `quickjs.h`) lift the memory limit and turn
automatic garbage collection off while the host compiles. The release's compiler does not survive a
failed allocation (`js_create_function` and what it frees on the way out, in several places), and
the fork gives guests no `eval`, so only the host compiles. With no collection, no finalization
callback runs in between. `MemoryLimitTest` runs out of memory at 1,000 different places in each of
four ways, and closes the engine each time.

### Interruptions (from `1.28.0-keliver.3`)

A host's time limit is its `interruptHandler`, and QuickJS makes the exception of an interruption
uncatchable for the script. These keep it so until the call ends:

| Where | What it does now |
|---|---|
| `JS_ThrowInterrupted` | the handler is asked again at the next poll, not 10,000 polls later. That stops the code around an interruption that ended early: one inside an async function, a Promise's executor or `Promise.all`, or in a finalization callback |
| `JS_CallInternal`, at `exception:` | an interruption stays uncatchable when its stack trace cannot be allocated. And if the handler's last answer was stop, it is asked again before a `catch` or `finally` block gets an exception: whatever native code has made of that interruption, the script does not catch it while the handler says stop. The exception is kept if the handler runs scripts of its own that throw |
| `JS_IteratorClose` | does not call the script's `return()` for an interruption, and keeps an interruption of `return()` itself |
| `Set.prototype.isDisjointFrom`, `isSupersetOf`, `Iterator.prototype.flatMap` | check the result of closing an iterator |
| `JS_IteratorNext`, `JS_TryGetPropertyInt64`, `JS_DeletePropertyInt64`, `Array.prototype.join`, `fill` | poll the handler: loops over a length the script chooses (`drop`, `reverse`, `slice`, `splice`, `sort`, `flat`, `concat`, `copyWithin`) end |
| `JS_GetPropertyInt64` | polls: `String.raw`, `Array.from`, `JSON.stringify` and the results of a pattern |
| `js_count_chars`, `js_poll_chars`, `js_count_step`, `js_count_runtime_work` (new) | native work brings the next poll closer: 16 characters or bytes gone over, or one link followed, count as one step of 10,000. The table below says where |
| `JS_AtomIsNumericIndex1`, `js_atof` | looking up a property (get, `in`, set, define, delete) never asks the handler, whose script could change the object being looked at. A name longer than 25 characters is not a number written as JavaScript writes it, so it is not converted; and text to number asks the handler only from 1,024 characters |
| `js_typed_array_sort` (without a comparator) | above 4,096 elements it sorts a copy and writes it back, because the handler may resize the buffer. So near the memory limit a sort can throw "out of memory" where it used to sort in place |
| `__js_poll_interrupts` | keeps an exception that is pending when a handler's script runs |
| `js_regexp_exec`, `js_regexp_replace` | hold the compiled pattern while it runs: the handler may run a script that replaces it |
| `lre_exec_backtrack` | polls at every instruction, for each character of a back reference and in the search for a saved capture |
| `lre_compile` (`re_poll`, new) | a long pattern takes the square of its length in places (alternatives, lookbehind, classes, names): each MiB moved or searched asks the handler |
| `unicode_normalize` (`sort_cc_run`, new) | a long run of combining marks is sorted in one pass, not in the square of its length; polls between its steps; a failed allocation frees its buffer and throws |
| `JSMapRecord` | keeps the key's hash, so that a lookup compares keys only when their hashes are equal |
| `JS_IsUncatchableException` (new) | for who takes an exception and throws it again: `JS_Throw` makes every exception catchable. `finalization-registry.c` uses it |
| `JS_IsFreeingRuntime` (new) | true once `JS_FreeRuntime` has begun; `finalization-registry.c` calls no JavaScript then |

**Every built-in function a script can call, by the work one call does.** The aim: no call runs
longer than about 2 seconds on a slow phone without asking the handler, and repeated calls add up
to a poll. "Polled" asks in the middle of the call. "Counted" finishes the step it is in, and the
handler is asked soon after.

| Group | Constant work | Grows with a length the script chooses: counted or polled |
|---|---|---|
| Object, Reflect, Proxy | `getPrototypeOf`, `preventExtensions`, one property by name | polled: own names, `keys`, `values`, `entries`, `assign`, spread, `freeze`, `seal`, `isFrozen`, `fromEntries`, `groupBy`, a proxy's `ownKeys`. Counted: names collected and sorted, prototype chains (reads, `in`, `instanceof`, `setPrototypeOf`), long names |
| Function, generators, Promise | calling, `next`, `then`, resolving | counted: argument lists (`apply`, spread, bound; at most 65,534), `toString`. Polled: iterating (`Promise.all` and the like) |
| Error | creating one | counted: the stack trace, which also ends at 16 MiB |
| Array, Iterator | `at`, `push`, `pop`, `isArray` | polled: whatever reads, writes, compares or calls back element by element, on arrays and array-likes, and iterator helpers. Counted: moving or copying the elements of a plain array (`shift`, `unshift`, `slice`, `reverse`, `with`, spread, `length = 0`) |
| String, Symbol | `at`, `charAt`, `charCodeAt`, `codePointAt`, `length`, joining two strings | polled: searches, `split`, `replace`, `trim`, case, `normalize`, `pad`, `repeat`, `isWellFormed`. Counted: copying, comparing, `localeCompare`, the HTML functions, a string used as a property name or a symbol's key |
| RegExp | flags, `lastIndex` | polled: compiling, matching, `replace`, `split`, `source`, `escape` |
| JSON | | polled: `parse` (each value), `stringify` (each value, and inside long strings), `rawJSON` |
| Number, Math, Boolean, Date | arithmetic, number to text, all of Date (`parse` reads 127 characters) | polled between steps: text to number (`Number`, `parseInt`, `parseFloat`). `Math.max` and the like: at most 65,534 arguments |
| Globals | `isNaN`, `isFinite` | polled: `encodeURI`, `decodeURI`, their component forms, `escape`, `unescape`. Counted: `gc()`, by the memory in use, as is a collection that starts by itself |
| BigInt | numbers of up to 64 bits | polled: `toString`, text to BigInt. Counted: arithmetic, shifts, comparing, `**`, `asIntN`, `asUintN` |
| Map, Set, WeakMap, WeakSet | `size`, `has` and `get` with a short key | polled: `forEach`, building from an iterable, `groupBy`, the Set operations with another collection. Counted: hashing and comparing long keys, entries that share a hash, growing the table, `clear`, copying a Set |
| ArrayBuffer, typed arrays, `Uint8Array` base64 and hex | `length`, `at`, `subarray`, a detach | polled: array-likes and iterables as a source, conversion between element types, callbacks, `join`, `sort`. Counted: allocating, `fill`, `set`, `slice`, `copyWithin`, `reverse`, `with`, searches, `resize`, `transfer`, base64 and hex |
| DataView, Atomics, FinalizationRegistry | all. `Atomics.wait` throws: Zipline does not allow it to block | |

**The third group, work that grows and is neither counted nor polled:**

- **Freeing memory.** When the last reference to a large structure goes away, all of it is freed at
  once. For 64 MB that is about 15 ms on a Mac (61 ms for four million objects), and it cannot add
  up: what is freed was counted when it was made.
- **Compiling JavaScript.** Only the host compiles; a guest has no `eval` and no `Function`
  constructor.

**Counted, but one run is finished first.** The longest time without asking, measured with inputs of
64 MB on an arm64 Mac (JVM). A slow phone takes about 12 times as long:

| | Mac | Slow phone, estimated |
|---|---|---|
| Copying a long string (`a.link(a)`) | 155 ms | 1.9 s |
| `JSON.parse` of one long string | 142 ms | 1.7 s |
| A long string as a new `Map` key | 136 ms | 1.6 s |
| Collecting and sorting a million number-like property names | 121 ms | 1.5 s |
| `normalize`, between two steps | 117 ms | 1.4 s |
| A garbage collection with four million objects | 106 ms | 1.3 s |
| Text to number | 85 ms | 1.0 s |
| A long string as a property name or symbol key | 72 ms | 0.9 s |
| base64 and hex | 71 ms | 0.9 s |
| BigInt multiplication, division and `**` near the largest size (a million bits) | 63 ms | 0.8 s |
| Copying a plain array of four million elements | 60 ms | 0.7 s |
| Everything else | under 50 ms | under 0.6 s |

These grow with the memory the engine may use, so a host that wants a shorter wait sets a lower
`memoryLimit`. The largest case was a heap of about 3 GB, freed after running out of memory: 0.6 s
on the Mac. Not measured: one lookup among long keys made to share a hash; it goes over those keys
once. The groups come from reading every function table of the engine, so a loop can still have been
missed. `NativeWorkTest` repeats a call from each group, on every host, and expects the handler to
be asked.

**What the counting costs on a phone.** `android/speed.js` on a Galaxy A12 (arm64), the fastest run
of each workload in ms:

| | `1.28.0-keliver.2` | `1.28.0-keliver.3` | |
|---|---|---|---|
| loop | 129 | 126 | −2 % |
| objects | 118 | 118 | 0 % |
| calls | 14 | 15 | +7 % |
| arrays | 69 | 75 | +9 % |
| array functions on array-likes | 45 | 49 | +9 % |
| iterators | 30 | 32 | +7 % |
| Map and Set | 50 | 43 | −14 % |
| strings | 88 | 79 | −10 % |
| JSON | 104 | 104 | 0 % |
| BigInt | 117 | 113 | −3 % |
| RegExp | 74 | 73 | −1 % |

The clock counts whole milliseconds, so one millisecond of the short ones is up to 7 %.

A handler may run a script, so no engine function may poll while it holds something that script can
free or change. `apply.sh check-handler` looks for that: it lowers most poll limits, so that about
950 calls ask the handler at nearly every step, runs a script there (and in a second run says stop)
and watches the memory with the address sanitizer. Three limits stay: a typed array of up to 4,096
elements is sorted in place without a poll, `normalize` asks every 1,024 characters, and compiling a
pattern every 1 MiB of work. The walk's inputs are too small for the polls behind these. Run it after
each edit of `quickjs.c`; where it is not clear that a poll is safe, count instead.

There is no guard in `JS_Throw` that keeps a pending interruption: one can stay pending after a normal
return (below), and would then swallow the next, unrelated exception.

Left as upstream has it: an interruption inside an async function or a Promise's executor ends there.
The promise is rejected, or may stay pending: the call that rejects it is interrupted too while the
handler says stop. That second exception stays pending until the next one replaces it, and nobody
sees it. Zipline never runs promise jobs in the engine, so nothing continues from there by
itself. `QuickJsHardeningTest` runs all of this on every host.

### Size guards

Upstream master (`a62efe5`) has none of these. Each guards an allocation sized `sizeof(X) * n`,
where a script controls `n`, against `size_t` wrapping on a 32-bit host (armeabi-v7a, x86: there
`JSValue` and `JSPropertyEnum` are 8 bytes, so any `n` over 2^29 wraps to a few bytes and the
loop that fills the table writes past it). Kotlin/JS output reaches none of them, and guest code
is signed; they went in because the release is immutable (maintainer's decision, 2026-11-23).
Found by reading the code. The `expand_fast_array` wrap was then reproduced on a 32-bit build (the
`host32` job, below): the unpatched release crashes with SIGSEGV on `size-guards.js`, where the fork
prints "out of memory" and goes on. The others were not reproduced.

| Function | Trigger on a 32-bit host | Guard |
|---|---|---|
| `js_proxy_get_own_property_names` | an `ownKeys` trap returning `{ length: 2 ** 29 + 1 }` (`Reflect.ownKeys`, `Object.keys`, `for…in`, …). Upstream's e25861c limits the length to 2^31 - 1, which does not prevent the wrap | a RangeError for a length over `JS_PROXY_OWNKEYS_MAX` (2^27) **on every host**, before allocating: 2^27 keys is a 1 GiB table, and the duplicate-key check after it is quadratic, so no result near that size ever finished anyway. Unguarded, a 64-bit host allocated 4 GiB for that length before failing. Tested on the JVM (`proxyOwnKeysWithAHugeLengthThrows`) |
| `JS_GetOwnPropertyNamesInternal` | any object with over 2^29 own keys, its count limited to 2^31 - 1 only: a typed array (`Object.keys(new Uint8Array(2 ** 29))`, a 512 MiB buffer) or another fast array, or a String object (`Object.getOwnPropertyNames(new String(s))` with `s` over 2^29 characters; strings go to 2^30 - 1) | the existing out-of-memory exit when the table cannot be addressed, on the total count; no change on 64-bit |
| `expand_fast_array` | `Array.prototype.toReversed.call({ length: 2 ** 29 + 1 })`, and `toSorted`, `toSpliced` and `with` (`js_allocate_fast_array` takes any length up to 2^31 - 1) | out of memory when the array cannot be addressed; no change on 64-bit. Run by `size-guards.js` (below) on every fork workflow run, in CI's `host32` job (a 32-bit build, against the unpatched control), and on a device by hand |
| `js_typed_array_sort` (with a comparator) | `new Uint8Array(2 ** 30).sort(f)`: the index table is 4 bytes per element | out of memory when the table cannot be addressed, checked before the copy of the array is allocated; no change on 64-bit |

**Where they run.** The Proxy cap is tested on every host (above). The 32-bit wraps need a 32-bit
host: `size-guards.js` (`toReversed`, `toSorted`, `toSpliced` and `with` on `{ length: 2 ** 29 + 1 }`,
under a 64 MiB memory limit, each case in its own process) must print `size-guards.expected`,
"InternalError: out of memory" on each line, on every build. On a 32-bit host that line comes from
the guard, and the unpatched release, the control, must print something else on every case (it
writes past an 8-byte table; a crash counts). One process per case is what makes the control prove
each line: run together, the control's crash on `toReversed` ended the process before the others.
That runs on every fork workflow run, in the `host32` job: `apply.sh qjs32host` builds qjs on Linux
with QuickJS's `CONFIG_M32` (`gcc -m32`, gcc-multilib), patched and unpatched, every file compiled
with a static assert that `size_t` is 4 bytes, and `apply.sh check-bigint32` runs `size-guards.js`
on both, and `bigint-ops.js` against Node (NaN-boxed values and 32-bit limbs, as on armeabi-v7a).
`check-bigint-device` runs the same on each ABI a device or emulator has, by hand. On a 64-bit ABI,
and in `check-bigint` on the Mac's qjs builds (CI's `apply.sh all`), the 4 GiB table fails on the
memory limit, patched or not, with the same line. The typed-array triggers are not in it: their
512 MiB and 1 GiB buffers fail on the limit first on every host.

Sites checked and left alone (the 2026-06-04 release's allocations sized by a count, and its
`js_get_length32` callers):

| Site | Why it cannot wrap |
|---|---|
| `build_arg_list` (CreateListFromArrayLike: `apply`, `Reflect.apply`, `Reflect.construct`, bound and proxied calls) | the length is limited to `JS_MAX_LOCAL_VARS` (65,534) before the allocation |
| `js_build_arguments`, `js_build_mapped_arguments`, the argument buffers of `js_call_c_function` and `js_call_bound_function`, `js_function_bind`, `js_iterator_concat`, `js_c_function_data_call` | an argument count, limited the same way (a call's arguments come from bytecode or from `build_arg_list`) |
| `js_typed_array_sort`'s copy of the array | the byte length, at most 2^31 - 1 (the ArrayBuffer limit) |
| `JS_ToUTF32String` | 4 bytes per character of a string of at most 2^30 - 1 |
| RegExp capture tables (`js_regexp_exec`, `js_regexp_replace`) | at most 255 captures (libregexp) |
| BigInt limbs (`js_bigint_new`, `js_bigint_extend`, `js_bigint_divrem`) | at most `JS_BIGINT_MAX_SIZE` limbs |
| `js_get_length32` in the spread fast path, `JS_WriteArray`, the array iterator, `GetSubstitution`, `RegExp.prototype[Symbol.replace]`, JSON's reviver | none sizes an allocation by the length |
| `JS_NewCFunctionData`, job arguments, `dump_byte_code` | sizes from the host or the engine, not a script |

Not checked: the bytecode reader's counts (it reads Zipline's own signed bundles) and the
engine's internal tables (atoms, shapes, the compiler's). Not guarded: `expand_fast_array`'s
`size * 3 / 2` (upstream's own XXX) overflows only past 1.4 billion elements, 11 GiB of array.
