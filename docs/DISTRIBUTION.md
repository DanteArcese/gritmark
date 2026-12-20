# Distribution

Gritmark ships as two builds of the same app (Gradle flavours in `app/build.gradle.kts`):

| Flavour | Where it goes | Differences |
|---|---|---|
| `github` | GitHub Releases (every merge to `main`), installed directly or with Obtainium | In-app updater; Google's fused location; ML Kit barcode model |
| `fdroid` | F-Droid builds it from the release tag and signs it | Free software only: Android's GPS provider, ZXing barcodes, no updater (F-Droid updates it), no `REQUEST_INSTALL_PACKAGES` |

The flavour-specific code is in `app/src/github/` and `app/src/fdroid/`, behind
`core/platform/Platform.kt`. Everything else is shared. CI tests both flavours and builds the
F-Droid release on every PR, so it can't silently break.

**Versions:** each release is tagged `v0.6.<build>`, and `versionCode` is `1000 + build`.
GitHub Actions passes the build number in. A build from a tag (F-Droid) reads it from the tag,
and `-PgritmarkBuild=<n>` overrides both.

## 1. Obtainium (done)

See the README's "With Obtainium" section. It needs nothing beyond GitHub Releases.

## 2. F-Droid (in progress)

Done in the repo:
- The `fdroid` flavour has no proprietary libraries and no self-updater.
- Fastlane metadata is in `fastlane/metadata/android/en-US/` (title, descriptions, icon, screenshots).
- The version is derived from release tags.
- The draft build metadata is [`docs/fdroid/dev.gritmark.yml`](fdroid/dev.gritmark.yml).

**Timing:** F-Droid's inclusion policy says an app "should have been actively developed for at
least 6 months in public" unless it has proven users. This repo went public on 2026-11-30, so
the natural time to submit is **June 2027**. You can submit earlier; reviewers may accept it or
ask you to wait.

**Owner steps to submit (needs a free GitLab account):**
1. Fork https://gitlab.com/fdroid/fdroiddata and create a branch named `dev.gritmark`.
2. Copy `docs/fdroid/dev.gritmark.yml` to `metadata/dev.gritmark.yml` in the fork.
3. Fill in the newest release tag `v0.6.N`: `versionName 0.6.N`, `commit v0.6.N`,
   `versionCode` and `CurrentVersionCode` `1000 + N`. Delete the comment lines.
4. Optional: install `fdroidserver` and run `fdroid lint dev.gritmark` and
   `fdroid build -v -l dev.gritmark` to check it builds.
5. Open a merge request to fdroiddata and fill in its template. Reviewers usually comment;
   Claude can help with any changes they ask for.

**What changes for users of the F-Droid build:**
- F-Droid signs with its own key. Android won't install it over a GitHub/Obtainium install, or
  the other way round. To switch, back up (Settings → Backup), uninstall, install the other
  build, and restore.
- Food search needs a USDA API key. F-Droid builds from public source, which has no key, so
  search uses USDA's shared, rate-limited `DEMO_KEY`. A Settings field for your own free key
  would fix this; it's a good follow-up before submitting.
- Updates arrive a few days after each GitHub release, once F-Droid's build server has built
  the tag.

Possible later improvement: **reproducible builds**. If F-Droid can reproduce our own signed
`fdroid` APK, it publishes it with our signature (`Binaries` and `AllowedAPKSigningKeys` in the
metadata), so users could switch between F-Droid and GitHub builds without reinstalling.

## 3. Google Play (long-term goal)

What it takes (checked 2026-12-20):
- **Developer account:** a one-time US$25 fee. New personal accounts must run a **closed test
  with at least 12 testers opted in for 14 days in a row** before publishing to production.
- **A `play` flavour without the self-updater.** Play forbids apps updating themselves outside
  Play ("Device and Network Abuse" policy). It can reuse the `github` flavour's ML Kit and
  fused location.
- **Upload format:** an Android App Bundle (`bundlePlayRelease`), signed with an upload key;
  Play App Signing holds the app key.
- **Paperwork and review:**
  - privacy policy (a page in this repo works)
  - Data safety form ("no data collected or shared"; the food lookups send only search text or
    barcodes)
  - Health Connect permissions declaration
  - foreground-service location declaration for run recording (usually with a short video)
  - exact-alarm justification for reminders, if used
  - target-API deadlines each year
- **Store listing:** it can reuse `fastlane/metadata`. Graphics need a 512×512 icon and a
  1024×500 feature graphic.

Suggested order when the time comes: add the `play` flavour and privacy policy → open the
developer account → internal test → closed test with 12+ testers for 14 days → production.
