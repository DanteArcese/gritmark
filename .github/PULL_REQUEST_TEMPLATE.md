## What and why

<!-- What does this change, and why? Link the issue if there is one. -->

## Checklist
- [ ] `./gradlew testGithubDebugUnitTest testFdroidDebugUnitTest lintGithubDebug` passes
- [ ] Logic changes have tests; UI changes have a screenshot
- [ ] Schema changes bump the Room version, add a migration and commit `app/schemas/`
- [ ] No health data is logged or sent anywhere new
