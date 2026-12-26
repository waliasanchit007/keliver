# Security

## Reporting a weakness

Please report it **in private**, not in an issue or a pull request: on this
repository's **Security** tab, choose **Report a vulnerability** (GitHub's
private vulnerability reporting).

Say which part and version it affects, what it allows, and how to reproduce it.

## Which versions get fixes

Keliver has no long-term support branches. Fixes go into the next release of
the line affected:

| Line | Fixed in |
|---|---|
| Libraries (`dev.keliver:*`) | the newest release |
| Portal tools bundle (`portal-tools-v*`) | the newest release |
| Zipline fork (`dev.keliver.zipline:*`) | the newest release |

Older releases stay published and are not patched: upgrade to get a fix.

## What to expect

This is a small project, so there is no guaranteed response time. We aim to
acknowledge a report within a week, tell you whether we can reproduce it, agree
with you when to make it public, and credit you if you wish.
