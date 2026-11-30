# Security policy

Gritmark stores health data (workouts, routes, food and body weight) on the user's phone, so
security problems matter even in a hobby app.

## Supported versions
Only the [latest release](https://github.com/DanteArcese/gritmark/releases/latest) gets fixes.
The in-app updater keeps GitHub builds current.

## Reporting a vulnerability
Please **don't** open a public issue. Use GitHub's private
[security advisory form](https://github.com/DanteArcese/gritmark/security/advisories/new) with
steps to reproduce and the affected version. You'll get an answer as soon as possible; this is
a one-person project, so please allow a little time.

## Scope
In scope: data leaving the phone unexpectedly, the self-updater (download, checksum, install),
backup/restore files, Health Connect permissions, exported components.
Out of scope: issues that need a rooted or already-compromised device.
