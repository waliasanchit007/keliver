#!/usr/bin/env python3
"""Runs a command in a session (and so a process group) of its own, and waits for it.

  own-session.py <command> [argument ...]

macOS has no setsid command. Two users:

- the self-hosted runner's LaunchAgent (docs/CI_RUNNER_SETUP.md, "A runner that dies
  at the start of a job"): launchd starts this, and this starts the runner's runsvc.sh.
  Started by launchd directly, the runner and every process of its jobs are one process
  group in launchd's own session. When a member of such a group is stopped (SIGSTOP)
  while others exit, macOS can send SIGHUP to the whole group, the runner included.
- reset.sh and reset-test.sh, which start themselves again through this.

SIGTERM, SIGINT and SIGHUP are passed on to the command, which alone decides whether to
end. The exit status is the command's own, or 128 + the signal that ended it, so
launchd's KeepAlive (SuccessfulExit = false) starts a runner again that died.
The command finds its own pid in KELIVER_OWN_SESSION: a script that reads its own pid
there knows that it already leads a session.
Test: reset-test.sh, S1 to S4.
"""

import os
import signal
import sys

PASSED_ON = (signal.SIGTERM, signal.SIGINT, signal.SIGHUP)


def main():
    if len(sys.argv) < 2:
        print("usage: own-session.py <command> [argument ...]", file=sys.stderr)
        return 2
    # Held back until the handlers are in place, so that no signal is lost in between.
    signal.pthread_sigmask(signal.SIG_BLOCK, PASSED_ON)
    child = os.fork()
    if child == 0:
        os.setsid()
        os.environ["KELIVER_OWN_SESSION"] = str(os.getpid())
        # Python ignores these two, and exec would hand that on: under a wrapped runner
        # `yes | head -1` would print a write error instead of ending quietly.
        for number in (signal.SIGPIPE, signal.SIGXFSZ):
            signal.signal(number, signal.SIG_DFL)
        signal.pthread_sigmask(signal.SIG_UNBLOCK, PASSED_ON)
        try:
            os.execvp(sys.argv[1], sys.argv[1:])
        except OSError as error:
            print(f"own-session.py: {sys.argv[1]}: {error.strerror}", file=sys.stderr)
            os._exit(127)

    def pass_on(number, _frame):
        try:
            os.kill(child, number)
        except ProcessLookupError:
            pass

    for number in PASSED_ON:
        signal.signal(number, pass_on)
    signal.pthread_sigmask(signal.SIG_UNBLOCK, PASSED_ON)
    _, status = os.waitpid(child, 0)
    if os.WIFSIGNALED(status):
        return 128 + os.WTERMSIG(status)
    return os.WEXITSTATUS(status)


if __name__ == "__main__":
    sys.exit(main())
