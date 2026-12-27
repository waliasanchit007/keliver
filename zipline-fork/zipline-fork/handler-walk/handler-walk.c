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
 * Runs handler-walk.js on the fork's engine, built with the address sanitizer and with an interrupt
 * handler that is asked at nearly every step (`apply.sh check-handler`). The handler runs a script, which
 * is what a host's handler may do, so what a native function still uses must outlive it.
 *
 *   handler-walk <handler-walk.js> [case]    every case, or the one with that number
 *
 * Each case runs in its own process. Exit status: 0 when all of them passed.
 */
#include <signal.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <sys/wait.h>
#include <time.h>
#include <unistd.h>
#include "common/global-gc.h"
#include "quickjs/quickjs.h"

#define CASE_SECONDS 120
#define SLOW_SECONDS 5
#define MAX_JOBS 6

void __sanitizer_set_death_callback(void (*callback)(void));

static JSValue handler = JS_UNDEFINED;
static int64_t polls, run_at, stop_at;
static int in_handler;
static char note[512];

static void print_note(void) { fprintf(stderr, "handler-walk: in %s\n", note); }

static void on_alarm(int signal) {
  print_note();
  _exit(3);
}

static int on_poll(JSRuntime *rt, void *opaque) {
  JSContext *ctx = opaque;
  if (stop_at != 0) return ++polls >= stop_at;
  if (in_handler || JS_IsUndefined(handler)) return 0;
  polls++;
  /* run_at 0: at each of the first polls, then now and then, and not for ever. */
  if (run_at != 0 ? polls != run_at : (polls > 200 && (polls % 61 != 0 || polls > 20000))) return 0;
  in_handler = 1;
  JSValue f = JS_DupValue(ctx, handler);
  JSValue result = JS_Call(ctx, f, JS_UNDEFINED, 0, NULL);
  JS_FreeValue(ctx, f);
  if (JS_IsException(result)) {
    JSValue e = JS_GetException(ctx);
    const char *s = JS_ToCString(ctx, e);
    fprintf(stderr, "handler-walk: the handler's script failed: %s\n", s ? s : "?");
    print_note();
    _exit(1);
  }
  JS_FreeValue(ctx, result);
  in_handler = 0;
  return 0;
}

/* arm(f, k): run f at poll k from now, or at every poll when k is 0. disarm(): the polls since. */
static JSValue js_arm(JSContext *ctx, JSValueConst this_val, int argc, JSValueConst *argv) {
  if (JS_ToInt64(ctx, &run_at, argv[1])) return JS_EXCEPTION;
  JS_FreeValue(ctx, handler);
  handler = JS_DupValue(ctx, argv[0]);
  polls = 0;
  return JS_UNDEFINED;
}

static JSValue js_disarm(JSContext *ctx, JSValueConst this_val, int argc, JSValueConst *argv) {
  JSValue f = handler;
  handler = JS_UNDEFINED;
  JS_FreeValue(ctx, f);
  return JS_NewInt64(ctx, polls);
}

/* stop(f, k): calls f with a handler that says stop from poll k until f has returned. The polls. */
static JSValue js_stop(JSContext *ctx, JSValueConst this_val, int argc, JSValueConst *argv) {
  int64_t k;
  if (JS_ToInt64(ctx, &k, argv[1])) return JS_EXCEPTION;
  polls = 0;
  stop_at = k;
  JSValue v = JS_Call(ctx, argv[0], JS_UNDEFINED, 0, NULL);
  stop_at = 0;
  JS_FreeValue(ctx, JS_IsException(v) ? JS_GetException(ctx) : v);
  return JS_NewInt64(ctx, polls);
}

static JSValue js_note(JSContext *ctx, JSValueConst this_val, int argc, JSValueConst *argv) {
  const char *s = JS_ToCString(ctx, argv[0]);
  if (!s) return JS_EXCEPTION;
  snprintf(note, sizeof(note), "%s", s);
  JS_FreeCString(ctx, s);
  return JS_UNDEFINED;
}

static char *read_file(const char *path, size_t *len) {
  FILE *f = fopen(path, "rb");
  if (!f) return NULL;
  if (fseek(f, 0, SEEK_END) != 0) { fclose(f); return NULL; }
  long n = ftell(f);
  if (n < 0 || fseek(f, 0, SEEK_SET) != 0) { fclose(f); return NULL; }
  char *buf = malloc((size_t) n + 1);
  if (!buf || fread(buf, 1, (size_t) n, f) != (size_t) n) { fclose(f); free(buf); return NULL; }
  buf[n] = '\0';
  fclose(f);
  *len = (size_t) n;
  return buf;
}

/* Runs case i, or only counts the cases when i is negative. Returns -1 when the script threw. */
static int64_t run(const char *src, size_t len, int64_t i) {
  JSRuntime *rt = JS_NewRuntime();
  JSContext *ctx = JS_NewContext(rt);
  JSValue global = JS_GetGlobalObject(ctx);
  JS_AddGlobalThisGc(ctx);
  JS_SetPropertyStr(ctx, global, "arm", JS_NewCFunction(ctx, js_arm, "arm", 2));
  JS_SetPropertyStr(ctx, global, "disarm", JS_NewCFunction(ctx, js_disarm, "disarm", 0));
  JS_SetPropertyStr(ctx, global, "stop", JS_NewCFunction(ctx, js_stop, "stop", 2));
  JS_SetPropertyStr(ctx, global, "note", JS_NewCFunction(ctx, js_note, "note", 1));
  JS_SetPropertyStr(ctx, global, "CASE", JS_NewInt64(ctx, i));
  JS_FreeValue(ctx, global);
  JS_SetInterruptHandler(rt, on_poll, ctx);
  int64_t result = -1;
  JSValue v = JS_Eval(ctx, src, len, "handler-walk.js", JS_EVAL_TYPE_GLOBAL);
  if (JS_IsException(v) || JS_ToInt64(ctx, &result, v)) {
    JSValue e = JS_GetException(ctx);
    const char *s = JS_ToCString(ctx, e);
    fprintf(stderr, "handler-walk: uncaught %s\n", s ? s : "(exception)");
    print_note();
    if (s) JS_FreeCString(ctx, s);
    JS_FreeValue(ctx, e);
    result = -1;
  }
  JS_FreeValue(ctx, v);
  JS_FreeContext(ctx);
  JS_FreeRuntime(rt);
  return result;
}

int main(int argc, char **argv) {
  if (argc != 2 && argc != 3) { fprintf(stderr, "usage: handler-walk <script.js> [case]\n"); return 2; }
  size_t len;
  char *src = read_file(argv[1], &len);
  if (!src) { fprintf(stderr, "handler-walk: cannot read %s\n", argv[1]); return 2; }
  __sanitizer_set_death_callback(print_note);
  signal(SIGALRM, on_alarm);
  alarm(argc == 3 ? CASE_SECONDS : 0);
  if (argc == 3) return run(src, len, atoll(argv[2])) < 0;

  /* Several cases at a time, on a third of the processors: other work goes on beside this. */
  long jobs = sysconf(_SC_NPROCESSORS_ONLN) / 3;
  jobs = jobs < 2 ? 2 : jobs > MAX_JOBS ? MAX_JOBS : jobs;
  int64_t count = run(src, len, -1), next = 0, failed = 0, total = 0, cases[MAX_JOBS];
  pid_t pids[MAX_JOBS] = { 0 };
  time_t started[MAX_JOBS];
  int fds[2], running = 0;
  if (count <= 0) return 2;
  /* Every case that passes writes its number of runs here, before it ends. */
  if (pipe(fds) != 0) { perror("pipe"); return 2; }
  while (next < count || running > 0) {
    for (int j = 0; j < jobs && next < count; j++) {
      if (pids[j] != 0) continue;
      cases[j] = next++;
      started[j] = time(NULL);
      fflush(NULL);
      pids[j] = fork();
      if (pids[j] < 0) { perror("fork"); return 2; }
      if (pids[j] == 0) {
        alarm(CASE_SECONDS);
        int64_t runs = run(src, len, cases[j]);
        _exit(runs < 0 || write(fds[1], &runs, sizeof(runs)) != sizeof(runs));
      }
      running++;
    }
    int status = 0;
    pid_t pid = wait(&status);
    if (pid < 0) { perror("wait"); return 2; }
    running--;
    for (int j = 0; j < jobs; j++) {
      if (pids[j] != pid) continue;
      pids[j] = 0;
      long long took = (long long) (time(NULL) - started[j]);
      if (took >= SLOW_SECONDS) fprintf(stderr, "handler-walk: case %lld took %lld s\n", (long long) cases[j], took);
      if (WIFEXITED(status) && WEXITSTATUS(status) == 0) {
        int64_t runs = 0;
        if (read(fds[0], &runs, sizeof(runs)) != sizeof(runs)) { perror("read"); return 2; }
        total += runs;
      } else {
        failed++;
        fprintf(stderr, "handler-walk: case %lld failed (%s %d)\n", (long long) cases[j],
                WIFSIGNALED(status) ? "signal" : "exit", WIFSIGNALED(status) ? WTERMSIG(status) : WEXITSTATUS(status));
      }
    }
  }
  printf("handler-walk: %lld cases, %lld failed, %lld runs\n", (long long) count, (long long) failed, (long long) total);
  free(src);
  return failed != 0;
}
