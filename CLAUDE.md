# ShatExtension - Engineering Guide and Claude Code Context

## Workspace Rules (MUST FOLLOW)

**CRITICAL: All development work must be performed in a Git worktree, never in the original directory.**

**CRITICAL: Always invoke the `karpathy-guidelines` skill at the start of every session, before substantial work, and immediately after each copy back to the original checkout.**

**CRITICAL: No local Android SDK by default. Never claim a local APK build. APK builds and publishing run in GitHub Actions.**

**CRITICAL: `Docs/` is a local-only, Git-ignored archive of handoffs and accumulated findings. Never delete, move, rename, truncate, overwrite, or add any file under `Docs/` to Git; preserve the whole directory unless the owner explicitly directs a specific file operation. Repository references to `Docs/` are local evidence pointers. The same protection applies to `Logs For CI Troubleshoot/`, `signing-key/`, `signingkey.jks`, `.claude/`, and any cached credentials: never copy them into the worktree, logs, screenshots, commits, or release artifacts.**

**CRITICAL: When coding, reviewing code, reading files, or performing any local codebase analysis, read the entire related logic - the full function body, every call site that reaches it, every helper/dependency it calls into, shared state, and sibling modules - rather than partial snippets or the first N lines. Never assume behavior, type, control flow, lifecycle, or side effects when uncertain: dig deeper until you have the complete picture. Explicitly ignore context-window and response-length worries when deciding how much to read; getting the full context wins over saving tokens. This applies equally to writing code, editing code, answering questions, and reviewing diffs.**

**CRITICAL: No local Android toolchain is guaranteed. At the time of writing (2026-12-23) Java 21 is installed (`JAVA_HOME` set) but there is no Android SDK (`ANDROID_HOME`/`ANDROID_SDK_ROOT` unset, no SDK under `%LOCALAPPDATA%\Android\Sdk`). Local Gradle APK builds are unavailable until an Android SDK is installed and `local.properties` or `ANDROID_HOME` points at it. GitHub Actions (JDK 17, Python 3.12, Ubuntu) performs every APK build, signing, repo-index generation, and publishing step. Do not claim a build, sign, or test result without the exact CI run or local command output that proves it.**

**CRITICAL: Documentation-only edits:** review the diff, links, paths, command syntax, and consistency between `AGENTS.md` and `CLAUDE.md`. Skip builds, CI runs, version bumps, and deployment. Report that no executable check was run.

| Directory | Path | Purpose |
|-----------|------|---------|
| **Worktree (work here)** | `V:\Worktrees\T3\ShatExtension\<thread-id>` (varies per session; confirm with `git worktree list`) | All edits, verification, and review |
| **Original (protected)** | `V:\Projects\ShatExtension` (`C:\Users\shat\Desktop\ShatExtension` is a junction to the same directory) | Receives only verified copies and the final local commit; never edit directly |
| **Local-only evidence** | `V:\Projects\ShatExtension\Docs\`, `Logs For CI Troubleshoot\`, `signing-key\`, `signingkey.jks`, `.claude\` | Preserve byte-for-byte; never add to Git or copy into the worktree |
| **CI toolchain** | `.github/workflows/build-repo.yml` | GitHub Actions builds, signs, indexes, and publishes every APK |

### AI watermark and prose rules

**CRITICAL: AI watermark mitigation policy (verify and mitigate; deliberately not a model ban) - know the text-watermarking status of every AI model used to generate content for this repository or its published artifacts, the current session's model included; check the provider's published documentation per model. Watermarking and unverified models remain fully usable; the goal is reducing and cleanly removing marks, not restricting capability. Mitigation chain for repo-bound content, in order: (1) prose delegation - statistical text watermarking is stripped by rephrasing through the self-hosted prose writer `~/.claude/glm-writer/run_writer.py` on verified non-marking local models; (2) carrier hygiene - see the carrier rule below; (3) never ship model attribution banners. Never draft repo-bound prose or commit messages directly in a marking or unverified session model. The OpenRouter fallback (`--use-openrouter`, `deepseek/deepseek-v4.1-flash-1214`) requires the owner's approval once per session: in Claude Code pass the flag directly so the hook raises its approval prompt; in non-Claude harnesses (T3 Code, OpenCode, Codex) call the harness's interactive question tool before the first flag-carrying run. Never print API keys; redact stderr too.**

**CRITICAL: No watermark-class artifacts in project content** - never introduce any invisible, deceptive, or provenance-fingerprint carrier into code, docs, configs, commit messages, or generated/shipped artifacts, and remove any found in a file already being edited (flag, do not drive-by-edit, elsewhere). Prohibited carriers include invisible Unicode (zero-width characters U+200B/U+200C/U+200D/U+2060, BOM U+FEFF outside a format that requires it, bidi controls U+202A-U+202E and U+2066-U+2069, Unicode tag characters U+E0000-U+E007F, reserved-ignorables and noncharacters, blank-rendering default-ignorables, soft hyphen U+00AD, private-use-area codepoints, and exotic space variants standing in for ASCII space), em dashes U+2014 or U+2013 in documentation prose (write ASCII hyphens instead), emoji, attribution trailers, and unresolved `_S<digits>` placeholder slots. One deliberate carve-out: invisibles that a script requires are legitimate inside that script's own text (ZWNJ/ZWJ joiners within Arabic, Persian, Indic, Khmer, or Mongolian words; Hangul jamo fillers; Mongolian free variation selectors; Khmer inherent vowels; orthographic Arabic/Syriac Cf marks; CJK variation selectors after CJK ideographs; directional marks/isolates and paired LRE/RLE...PDF embeddings used for mixed RTL/LTR prose; visible-layout format controls adjacent to their own script; emoji ZWJ/variation-selector glue directly after an emoji base), and legitimate localized titles, tags, author names, and test fixtures are preserved. The same characters floating between unrelated text, or otherwise outside their script context, are prohibited. Check changed files for carrier characters, em dashes, and `_S<digits>` tokens before copying to the original checkout.

**CRITICAL: Prose writer delegation rules** - all delegated prose (docstrings, README/guide sections, commit messages) moves through `~/.claude/glm-writer/run_writer.py` with a pointer-form brief. The runner attaches the carrier rule line and the `## Code Documentation Format` section from this checkout's `CLAUDE.md` as the rule spans, so both anchors must remain intact. Briefs are pointer-only (`path:start-end`, slot id, vocabulary tags) and never restate the request in sentences. The writer returns prose or a slot map; apply delivered wording unchanged and redo through `--resume` with `resume:wording` or `resume:format` or `resume:carrier` when needed. Keep evidence and memos in uniquely named files under `~/.claude/glm-writer/records/evidence/` and `records/memos/`; never overwrite shared records. Watch stderr and the saved session transcript; fail closed on carrier-scan failures. Use the `write-veilvoice-commit` skill for local commits.

### Workflow Requirements

1. **Confirm the starting point.** Check `git rev-parse --show-toplevel`, `git worktree list`, branch, staged files, and local edits in both the worktree and `V:\Projects\ShatExtension`. Account for required uncommitted changes without disturbing other work. The original checkout stays untouched until verified files are copied.
2. **Trace the problem.** Read the whole affected source in `src/<lang>/<name>/`, the shared engine it uses (`core/`, `lib/`, the `lib-multisrc/` theme when `themePkg` is set), `gradle/build-logic/`, `common/`, and the CI workflow. Understand the site or API behavior from `Docs/HANDOFF*.md` and maintained clients before editing. The sandbox cannot reach some NSFW sites (nhentai fails via curl and WebFetch), so rely on the owner's device tests, clear diagnostics in error messages, and the GitHub API reference playbook in `Docs/HANDOFF.md`.
3. **Make the smallest change in the worktree.** Follow the Code Documentation Format below. Preserve existing behavior outside the fix. Add or retain regression coverage where a tested path moves (`core/src/test/`); never weaken an assertion to get a pass. Extension modules have no local unit tests and are validated by the CI build plus the owner's Mihon device tests; do not imply otherwise.
4. **Version once.** For an extension change, increment `extVersionCode` in that extension's `src/<lang>/<name>/build.gradle`. For a shared theme change, increment `baseVersionCode` in `lib-multisrc/<theme>/build.gradle.kts` (a source using the theme may receive `overrideVersionCode` for its own changes). For a `core/` or `lib/` change that alters built APKs, bump the `extVersionCode` of every built extension that consumes it. Skip the bump for docs or tests alone unless the owner directs otherwise. Never restate live version codes in `CLAUDE.md`; the module build files are the single source of truth.
5. **Update the affected guidance.** Check `README.md` for user steps and this guide for changed paths, architecture, commands, and invariants. Keep detailed incident logs, measurements, and handoff notes under the local-only `Docs/` archive or `Logs For CI Troubleshoot/` (never add them to Git). Keep `AGENTS.md` a short entry point.
6. **Verify before copying.** Run the applicable checks below on the final files. Review new files and the full diff. Run `git diff --check` and scan for secrets, carrier characters, em dashes, and unfinished `_S<digits>` slots. If the local toolchain is absent, say so plainly and treat the CI run as the build gate; never describe an unrun build as passing. Report any gaps.
7. **Copy only verified files.** Recheck the original against its starting state. Reconcile overlapping edits in the worktree and retest before copying. Use PowerShell `Copy-Item -LiteralPath` with explicit paths, preserving the directory layout. Exclude `.git`, `.gradle`, build outputs, `repo/`, `apk/`, `.claude/`, `Docs/`, `Logs For CI Troubleshoot/`, `signing-key/`, `signingkey.jks`, credentials, and logs from source transfers.
8. **Recheck the original.** Immediately reread and apply its full `CLAUDE.md` and reactivate `karpathy-guidelines`. Compare copied files with the tested files by SHA-256 and inspect the resulting `git diff`. Make corrections in the worktree and repeat verification.
9. **Handle publishing separately.** The owner pushes `main`; the push triggers `.github/workflows/build-repo.yml`, which builds the explicitly listed extensions, signs with repository secrets, runs the Inspector and repository scripts, and force-publishes the orphan `repo` branch. Verify the CI run result and the fresh published metadata, then report what was actually tested by CI versus by the owner's device session. `raw.githubusercontent.com` caches for about 5 minutes, so read fresh repo-branch content through the GitHub API raw media type. Tell the owner that a Mihon extension update takes effect only after force-closing and reopening Mihon, and that stale chapter caches may need clearing.
10. **Finish locally.** For a local commit, stage only the verified paths in the original checkout. Inspect the entire staged diff and `git diff --cached --check`. Keep unrelated staged work out of the commit. Use `write-veilvoice-commit` to create and verify the commit, then stop. Leave pushing, tagging, and history changes to the owner. The public history is intentionally a single orphan root commit with a neutral message and no source names; do not amend, force-push, or rewrite it unless the owner explicitly directs that.
11. **Maintain regression and invariant coverage.** `core/src/test/kotlin/keiyoushi/utils/NextJsTest.kt` and `core/src/test/rsc-capture/` protect shared parsing behavior; `core/src/test/resources/` holds their fixtures. When a change touches covered behavior, re-run or migrate that protection onto the replacement surface and keep the rationale in the replacement test. Never delete or weaken assertions merely to make a build pass.

### Example Workflow

Run these checks from the worktree. The example previews the transfer of this guide. After step 6 and the overlap check, omit `-WhatIf` to copy. Complete step 8 before staging.

```powershell
$original = 'V:\Projects\ShatExtension'
git worktree list
git rev-parse --show-toplevel
git status --short --branch
git -C $original status --short --branch
git diff --check
Copy-Item -LiteralPath '.\CLAUDE.md' -Destination (Join-Path $original 'CLAUDE.md') -WhatIf
# 1. Make and verify changes in the worktree; version bump in the affected extension build.gradle
# 2. Copy verified files to the original checkout
Copy-Item -LiteralPath '.\src\all\nhentai\src\eu\kanade\tachiyomi\extension\all\nhentai\NHentai.kt' -Destination (Join-Path $original 'src\all\nhentai\src\eu\kanade\tachiyomi\extension\all\nhentai\NHentai.kt') -WhatIf
# 3. Re-read the original CLAUDE.md fully, follow everything in it, and reactivate karpathy-guidelines
# 4. Complete docs sync and the version bump in the worktree, copy to original, verify diff and SHA-256
# 5. Stage only verified paths in the original checkout and commit via write-veilvoice-commit (do not push)
git -C $original add -- <verified-paths>
# Invoke the write-veilvoice-commit skill to generate the commit message via run_writer.py and create the local commit; stop there.
```

### Porting Status

These workspace, carrier-hygiene, documentation, and commit rules were adapted from the VeilVoice, VoiceApple, VLHoster, and AniWatch project guides for ShatExtension on 2026-12-23. Some mechanisms exist only in those projects, so until each is wired here the rule still binds but nothing enforces it mechanically:

- **The writer's rule spans resolve here.** This file is git-tracked and carries both exact anchors `run_writer.py` looks for (the line starting `**CRITICAL: No watermark-class artifacts` and the `## Code Documentation Format` heading), so a fresh writer session attaches ShatExtension's own rules verbatim.
- **Carrier scan.** ShatExtension has no automated placeholder-survivor or documentation em-dash test yet. Verify zero `_S<digits>` tokens, zero carrier characters, and zero em dashes manually before copying to the original checkout.
- **Cross-harness commit skill.** `write-veilvoice-commit` is installed across Claude Code, OpenCode, Codex, and Antigravity and handles step 10's local commit through `run_writer.py`; the message it generates follows the VeilVoice 29-commit house style and carrier rules. The repository's single predecessor commit is neutral and contains no source names, so the skill falls back to the house-style specification plus any local style analogues.
- **Hooks coverage.** The user-level `session_settings_lock.py` hook applies here. The `--use-openrouter` gate in `veilvoice_prose_delegation_guard.py` reaches this project through Claude Code's settings only; in T3 Code, OpenCode, Codex, and Antigravity, the once-per-session gate holds through the rule above that requires the harness's interactive question tool before the first flag-carrying run.
- **No local Android toolchain.** CI is the only build and publish path documented here unless the owner installs an Android SDK and confirms local builds work.

---

## Project Overview & Tech Stack

ShatExtension is a personal [Mihon](https://mihon.app) extension repository hosting five NSFW sources that keiyoushi removed and purged from its history: NHentai (`src/all/nhentai`, a multi-language factory covering en/ja/zh/all), Hentai2Read (`src/en/hentai2read`), E-Hentai including ExHentai (`src/all/ehentai`), Pururin (`src/all/pururin`), and Hitomi (`src/all/hitomi`). Only the `src/` extensions are stripped down; the full keiyoushi build engine is retained (`core/`, 16 `lib/` helpers, 65 `lib-multisrc/` themes, `gradle/build-logic/`). The code was sourced from the pre-removal fork `akshar2324/extensions-source` and migrated to the current engine. The public commit history is one neutral orphan root commit and `README.md` intentionally omits source names. Zero keiyoushi references is impossible (the engine's `keiyoushi.*` package namespace and the external `com.github.keiyoushi:extensions-lib` artifact are irreducible); do not try to finish removing them. Licensed under the Apache License 2.0.

| Component | Current implementation |
|-----------|------------------------|
| Language | Kotlin 2.3.21, Java target 11, Gradle Kotlin DSL |
| Build system | Gradle 9.5.1 wrapper (`gradle-wrapper.properties`), Android Gradle Plugin 9.2.1, convention plugins in `gradle/build-logic/` |
| Android SDK | compileSdk 34, targetSdk 34, minSdk 21 (pinned in `gradle/kei.versions.toml`) |
| Extension API | `com.github.keiyoushi:extensions-lib` pinned to `18a8e26be2` in `gradle/libs.versions.toml`; each APK stamps `versionName = "1.4.$versionCode"` (Mihon accepts 1.4-1.5) |
| Libraries | kotlinx-coroutines 1.10.2, kotlinx-serialization 1.7.3 (compileOnly), OkHttp 5.3.2, jsoup 1.22.1, Injekt, RxJava, QuickJS, JUnit 4.13.2 |
| Lint/format | Spotless 8.5.0 with ktlint 1.8.0, `.editorconfig`, `ktlintCodeStyle.xml`; CI skips `spotlessCheck` (`-x spotlessCheck`) because migrated 2025 sources fail current lint |
| CI build | GitHub Actions `.github/workflows/build-repo.yml`: Ubuntu, JDK 17 (Temurin), Python 3.12, Gradle setup action; no local Android toolchain required |
| Repository index | `keiyoushi/extensions-inspector` `Inspector.jar` plus `.github/scripts/move-built-apks.py` and `.github/scripts/create-repo.py` produce `repo/` |
| Publishing | `peaceiris/actions-gh-pages` force-publishes an orphan `repo` branch (`index.min.json`, `apk/`, `icon/`, `repo.json`) |
| Signing | Release APKs signed from `signingkey.jks` via repository secrets `SIGNING_KEY` (base64), `ALIAS`, `KEY_STORE_PASSWORD`, `KEY_PASSWORD`; falls back to debug key when absent |
| License | Apache License 2.0 (`LICENSE`) |

## Project Structure

| Path | Responsibility |
|------|----------------|
| `src/all/nhentai/` | NHentai extension (`NHentai.kt`, `NHFactory.kt`, `NHUrlActivity.kt`, vendored `ParsedHttpSource.kt`); Cloudflare-protected, DOM-scrapes `/g/`, image-server preference and retry interceptor, `extVersionCode` in `build.gradle` |
| `src/en/hentai2read/` | Hentai2Read extension (`Hentai2Read.kt`, `Hentai2ReadActivity.kt`, vendored `ParsedHttpSource.kt`) |
| `src/all/ehentai/` | E-Hentai and ExHentai extension (`EHentai.kt`, `EHFactory.kt`, `EHUrlActivity.kt`, `EHUtil.kt`, `ExGalleryMetadata.kt`, `MetadataCopier.kt`, `Tag.kt`, `UriFilter.kt`, `UriGroup.kt`); `CI == "true"` pins e-hentai.org for the Inspector |
| `src/all/pururin/` | Pururin extension (`Pururin.kt`, factory, vendored `ParsedHttpSource.kt`); base URL `https://pururin.me` |
| `src/all/hitomi/` | Hitomi extension; self-contained, no quickjs, parses `gg.js` and `.nozomi` B-tree, loopback image interceptor, CDN `gold-usergeneratedcontent.net` |
| `core/` | Shared Kotlin utilities under `keiyoushi.utils` and `keiyoushi.network` (`NextJs`, `RateLimit`, `GraphQL`, `Json`, `Protobuf`, `Crypto`, `Preferences`, React Flight helpers); `core/src/test/` holds JVM unit tests and React Flight capture scripts |
| `lib/` | 16 reusable helper libraries (`randomua`, `cookieinterceptor`, `cryptoaes`, `dataimage`, `e4p`, `i18n`, `lzstring`, `publus`, `secretstream`, `seedrandom`, `speedbinb`, `synchrony`, `textinterceptor`, `unpacker`, `zipinterceptor`, `clipstudioreader`), each an Android library namespace `keiyoushi.lib.<name>` |
| `lib-multisrc/` | 65 reusable mult-source themes (Madara, MangaBox, FoolSlide, HeanCMS, etc.); each `build.gradle.kts` declares a `baseVersionCode`; consuming extensions set `themePkg`, `baseUrl`, and optionally `overrideVersionCode` |
| `gradle/build-logic/` | Convention plugins: `PluginAndroidBase` (compile/min/target SDK, preBuild spotless), `PluginExtensionLegacy` (extension APK config, signing, versioning, manifest placeholders, keep rules), `PluginLibrary`, `PluginMultiSrc`, `PluginSpotless` (ktlint, google-java-format, RandomUACheck) |
| `gradle/libs.versions.toml`, `gradle/kei.versions.toml` | Plugin, dependency, and Android SDK version catalogs |
| `common/AndroidManifest.xml`, `common/proguard-rules.pro` | Shared manifest stub and ProGuard rules (`-dontoptimize`; serialization/Injekt keep rules) |
| `settings.gradle.kts`, `build.gradle.kts`, `gradle.properties` | Auto-includes `:core`, every `lib/*` and `lib-multisrc/*`, and every `src/<lang>/<name>/` module discovered on disk; configuration cache and parallel builds enabled |
| `.github/workflows/build-repo.yml` | Builds the five listed `assembleRelease` modules, collects APKs, runs Inspector and repo scripts, publishes `repo` branch |
| `.github/workflows/generate-keystore.yml` | Manual-dispatch one-time keystore and secrets generator; uploads a private artifact |
| `.github/scripts/create-repo.py` | Reads Inspector `output.json` and APK badging, extracts icons, writes `index.min.json` and required `repo.json` with signing fingerprint and integer source ids |
| `.github/scripts/move-built-apks.py` | Moves collected APKs from `~/apk-artifacts` into `repo/apk` with names normalized to `tachiyomi-<id>-v<version>.apk` |
| `Docs/` | Local-only Git-ignored handoff and evidence archive (`HANDOFF.md`, dated handoffs); never commit or delete |
| `Logs For CI Troubleshoot/`, `signing-key/`, `signingkey.jks`, `.claude/` | Local-only CI logs, signing material, and Claude settings; Git-ignored; preserve untouched |
| `AGENTS.md` | Short entry point pointing every agent at this guide |
| `README.md` | Minimal user instructions (Mihon repo URL); intentionally omits source names |

## Development, Testing, and Build Commands

**Documentation only.** Review the diff, links, paths, command syntax, and consistency between `AGENTS.md` and `CLAUDE.md`. Skip builds, CI runs, version changes, and publishing.

**Local builds (only when an Android SDK is installed).** Run from the worktree root in PowerShell and check each command's exit code before continuing:

```powershell
# Build every published extension exactly as CI does (spotless skipped for legacy sources)
.\gradlew.bat :src:all:nhentai:assembleRelease :src:all:ehentai:assembleRelease :src:all:pururin:assembleRelease :src:all:hitomi:assembleRelease :src:en:hentai2read:assembleRelease -x spotlessCheck

# Shared-engine unit tests
.\gradlew.bat :core:test

# Formatting check for new or edited Kotlin (legacy files may still fail)
.\gradlew.bat spotlessCheck
```

- Confirm `java -version`, `ANDROID_HOME` or `ANDROID_SDK_ROOT`, and `local.properties` before claiming a local build is possible. At the time of writing there is no Android SDK, so a local Gradle Android build fails at configuration; use CI and say so.
- `gradle.properties` enables configuration cache, configure-on-demand, parallel builds, and a 6 GiB JVM heap. Avoid changing shared Gradle properties for a single-source task.
- `settings.gradle.kts` auto-discovers every `src/<lang>/<name>/`, `lib/*`, and `lib-multisrc/*` module. The commented `loadIndividualExtension(...)` helper is a local-development convenience only; do not commit narrowed module loads unless the owner directs it.
- `-x spotlessCheck` is a CI concession for grandfathered 2025 sources, not permission to add unformatted or undocumented code. New and substantially edited files must conform to this guide.
- `wait` for the real CI run before reporting any APK result. A green compile is not a user device test; a signed-in Mihon session is confirmed only by the owner's device report.

### CI and publishing loop

1. The owner pushes to `main` (a push that changes only `**.md` is ignored by `build-repo.yml`); `workflow_dispatch` can also start a run against `main`.
2. `.github/workflows/build-repo.yml` decodes `secrets.SIGNING_KEY` to `signingkey.jks` when set (otherwise warns and falls back to the debug key), runs the five `assembleRelease` tasks, copies APKs into `~/apk-artifacts`, runs `move-built-apks.py`, downloads the latest `keiyoushi/extensions-inspector` `Inspector.jar`, runs it on `repo/apk`, and runs `create-repo.py`.
3. `peaceiris/actions-gh-pages` publishes `repo/` to the orphan `repo` branch with `force_orphan: true`. The branch must remain public for Mihon to fetch it; note that this re-exposes the sources to the same DMCA risk that caused their earlier removal.
4. Adding a source module is not automatically built by CI: add its `src:<lang>:<name>:assembleRelease` task to the workflow's `./gradlew` line. That is the only manual CI step; `create-repo.py` is source-agnostic.
5. Verify a run and the published metadata. GitHub CLI (`gh`) is not installed; use the cached Git Credential Manager token through `curl` (never print or persist it), or read the run summary in the GitHub UI if the owner provides it. Read fresh repo-branch content through the API raw media type, not `raw.githubusercontent.com`, which CDN-caches for about 5 minutes.

```bash
# Git Bash example only: the token stays in a shell variable and is never echoed or written
TOKEN=$(printf 'protocol=https\nhost=github.com\n\n' | git credential fill 2>/dev/null | sed -n 's/^password=//p')
curl -s -H "Authorization: Bearer $TOKEN" -H "Accept: application/vnd.github.raw" \
  "https://api.github.com/repos/Dat-Ngu/ShatExtension/contents/index.min.json?ref=repo"
curl -s -H "Authorization: Bearer $TOKEN" \
  "https://api.github.com/repos/Dat-Ngu/ShatExtension/actions/workflows/build-repo.yml/runs?per_page=1"
```

- Verify the index lists the intended version codes and source ids as JSON numbers, that `repo.json` is present with the expected signing fingerprint, and that the APK and icon files exist. Report any run or check that could not be observed.

### Source compatibility invariants

- Keep `versionName` at `1.4.$versionCode` (stamped by `PluginExtensionLegacy.kt`); Mihon accepts extension-lib versions 1.4 to 1.5.
- `extName` must be romanized (`extName.max().code < 0x180`), `extClass` must start with `.`, `pkgNameSuffix` and `libVersion` are forbidden in a module's `ext` block, and `isNsfw = true` maps to the `tachiyomi.extension.nsfw` manifest placeholder used by `create-repo.py`.
- `themePkg` selects a `lib-multisrc` theme; `baseUrl` must be a full `https://...` URL for theme sources; shared theme versioning computes `theme.baseVersionCode + overrideVersionCode`.
- `common/proguard-rules.pro` keeps Injekt and kotlinx-serialization metadata; preserve those rules. Minification is disabled intentionally (see Gotchas).

## Machine Locations & Environment Variables

- **Original checkout:** `V:\Projects\ShatExtension`; `C:\Users\shat\Desktop\ShatExtension` is a junction to the same directory. Use either path, never delete the junction, and never re-add the project in T3 Code (that deletes its threads).
- **Worktree:** `V:\Worktrees\T3\ShatExtension\<thread-id>` for the active T3 thread; confirm the actual path with `git worktree list`.
- **Local evidence:** `Docs/HANDOFF.md`, `Docs/HANDOFF-2026-06-15.md`, `Docs/HANDOFF-2026-07-01.md`, `Logs For CI Troubleshoot/`. Treat every claim in a handoff as a hint to verify against current code, git, and CI; the code is the source of truth.
- **Signing (local, ignored):** `signingkey.jks` at the original checkout root (`*.jks` is ignored; `signing-key/` is also ignored). `ALIAS`, `KEY_STORE_PASSWORD`, and `KEY_PASSWORD` exist as persistent Windows User environment variables on this PC. The repository secrets are `SIGNING_KEY` (base64 keystore), `ALIAS`, `KEY_STORE_PASSWORD`, and `KEY_PASSWORD`; `generate-keystore.yml` is the one-time minting workflow. The certificate SHA-256 `0dc0d6b5d6399ab562c7c5f8ea31f702e254172a6044d194d33905ef68a80b0b` is encoded in `create-repo.py` as `signingKeyFingerprint` for Mihon auto-trust. Never print, copy into logs, or commit any value.
- **GitHub:** remote `origin` is `https://github.com/Dat-Ngu/ShatExtension.git`; Mihon repo URL is in `README.md`. Git Credential Manager holds the cached push credential; `gh` is not installed. The token is used only inside a command variable and never echoed or written to disk.
- **Toolchain facts (verified 2026-12-23):** Java 21 Temurin is installed (`C:\Program Files\Eclipse Adoptium\jdk-21.0.12.101-hotspot`, `JAVA_HOME` set); no Android SDK is present (`ANDROID_HOME` and `ANDROID_SDK_ROOT` unset; no `%LOCALAPPDATA%\Android\Sdk`). CI uses JDK 17 and Python 3.12. Re-check before suggesting a local build.
- **Environment variables:** `ALIAS`, `KEY_STORE_PASSWORD`, `KEY_PASSWORD` (signing, local and CI), `ANDROID_HOME` / `ANDROID_SDK_ROOT` (SDK location for local Gradle), `CI` (the e-hentai source checks `System.getenv("CI") == "true"` to pin `e-hentai.org` for the Inspector).

## Critical Gotchas & Invariants

- **`gradlew` executable bit:** `gradlew` must stay mode `100755`. Windows strips it; restore with `git update-index --chmod=+x gradlew` and verify `git ls-files -s gradlew`. CI symptom is `./gradlew: Permission denied`, exit 126.
- **Spotless in CI and preBuild:** `PluginAndroidBase.kt` wires `preBuild.dependsOn(spotlessCheck)`, and `build-repo.yml` disables it with `-x spotlessCheck` because grandfathered 2025 sources fail current lint. `PluginSpotless.kt` also runs `RandomUACheck`: any file using `keiyoushi.lib.randomua` must override `getMangaUrl(`. Keep new code clean so this concession never hides new breakage.
- **Minification disabled:** `PluginExtensionLegacy.kt` sets `isMinifyEnabled = false` to eliminate an R8/kotlinx-serialization runtime crash class on this personal repo; `common/proguard-rules.pro` also sets `-dontoptimize`, so `!!` null checks survive. APKs are larger as a trade-off. Do not re-enable minification or optimization without owner direction and a device test.
- **Version bump is the update signal:** Mihon offers an update only when `versionCode` increases. Bump `extVersionCode` (or a theme's `baseVersionCode` or the source's `overrideVersionCode`). After updating, Mihon runs old code until it is force-closed and reopened; clear chapter cache (Settings, Data and Storage) if cached page lists look stale.
- **API migration anchors (2025 code to current engine):** `ParsedHttpSource` was removed from extensions-lib and is vendored into each source package; never import `eu.kanade.tachiyomi.source.online.ParsedHttpSource`. `network.cloudflareClient` is a deprecated alias of `network.client`; use `network.client`. `rateLimit` lives in `keiyoushi.network.rateLimit` (`:core`). JSON helpers use `keiyoushi.utils.parseAs` (Mihon's injected `Json` has `ignoreUnknownKeys = true`). `lib:randomua` uses package `keiyoushi.lib.randomua` and `PreferenceScreen.addRandomUAPreference()`; its UA is set through `headersBuilder().setRandomUserAgent(...)` with a `context(HttpSource)` receiver.
- **nhentai and Cloudflare:** stock Mihon's default `network.client` includes an auto-solving `CloudflareInterceptor` (background WebView harvests `cf_clearance` and retries). `cf_clearance` is bound to the exact User-Agent, so never add randomua or a custom UA to nhentai (the user may set a current Chrome-Android UA in Mihon Settings, not in the extension). `/g/{id}/` loads while `/api/gallery/{id}` is Cloudflare-blocked; the source DOM-scrapes `/g/`, derives tags by href, and extracts page image URLs from the page's own thumbnails. Keep the diagnostics that distinguish a Cloudflare block from a page-format change.
- **nhentai image fetching:** thumbnails sometimes carry a doubled extension; the strip-`t` regex in `NHentai.kt` collapses `{n}t.ext.ext` to `{n}.ext`. `RetryInterceptor` buffers image/thumbnail bodies and retries mid-stream failures on a fresh connection. The "Image server" preference (`image_server`, default `1`) pins every image request to that `i{n}` mirror and corrects stale cached hosts; when forced, do not rotate to other mirrors. The remaining connection resets were traced to the user's VPN/DNS path (Google DoH was the culprit; strict VPN NAT plus a personal resolver fixed it), not extension code; keep that in mind before blaming the source.
- **E-Hentai/ExHentai:** ExHentai login uses `ipb_member_id`, `ipb_pass_hash`, and `igneous` cookies, and the "Force e-hentai" preference defaults ON, so plain e-hentai.org works without login. The `CI == "true"` baseUrl pin keeps the Inspector stable.
- **Pururin latent risk:** `pageListParse` checks `hasAttr("abs:src")`, which is always false, so it always reads `data-src` and applies `.replace("t.", ".")`. Treat this first if the reader breaks.
- **Hitomi:** parses `gg.js` with regexes and binary-searches `.nozomi` via `ByteBuffer`; image URLs are computed inside a `127.0.0.1` loopback interceptor pointing at `a{offset+1}.gold-usergeneratedcontent.net`. It references public OkHttp 5.3.2 internals `okhttp3.internal.http2.StreamResetException` / `ErrorCode`. If it breaks, inspect the regexes/URL scheme for reader pages and the `.nozomi`/`galleriesindex` paths for browse/search.
- **Mihon repo format:** `repo.json` is required at the `repo` branch root or Mihon reports the misleading "invalid URL" (it fetches the sibling metadata file). `create-repo.py` writes `{"index_v2": null, "meta": {"name", "website", "signingKeyFingerprint"}}` and converts source ids to JSON numbers (the Inspector emits strings). Icons and APKs are referenced relatively (`apk/...`, `icon/<pkg>.png`). Verify published files through the GitHub API raw media type because `raw.githubusercontent.com` caches for about 5 minutes.
- **Public surface discipline:** `README.md` and commit messages intentionally omit source names; keep the public commit history a single neutral orphan commit and never put source names, credentials, tokens, or private paths in public text unless the owner directs it. Do not add `Docs/`, `Logs For CI Troubleshoot/`, `signing-key/`, `signingkey.jks`, or `.claude/` to Git or copy them out of the original checkout.
- **Diagnostics are the remote probe:** the sandbox cannot reach nhentai (curl and WebFetch fail), so self-diagnosing error messages and the owner's on-device Mihon reports are the primary evidence. Never invent live behavior you could not observe; state what is unverified.

## Code Documentation Format

All code in this project follows a strict but LEAN documentation format: documentation carries contracts and constraints, never line-by-line narration of what the code plainly does. **No single-line comments are allowed** in new or substantially edited code (for example `// Add`, `# This does X`, `// TODO: Fix later`). **No em dashes (U+2014 or U+2013) in KDoc, docstrings, comments, or documentation prose; write ASCII hyphens instead.** Existing code is grandfathered under the migration policy below.

### 1. Kotlin Documentation (`.kt`)

- **Types and public contracts:** Give classes, objects, interfaces, and non-trivial functions/methods concise KDoc blocks (`/** ... */`). A one-line summary suffices for trivial items.
- **Parameters and returns only where non-obvious:** Add `@param` or `@return` only when meaning, units, valid range, ownership, sentinel values, or nullability semantics are not clear from the name and type. Skip empty boilerplate.
- **Constraints and gotchas always when they exist:** Document locking or thread requirements, call ordering, cache or preference side effects, Cloudflare or network failure behavior, units, and fail-open versus fail-closed direction in the KDoc.
- **No `Processing:` step narration:** Do not narrate line-by-line body steps unless the ordering itself is a lifecycle invariant.
- **No ordinary inline or standalone comments:** Do not write `//` comments or free-standing explanatory `/* ... */` blocks inside new or substantially edited code. Move necessary rationale into the owning type or member's KDoc.
- **Preserve runtime behavior:** Documentation edits must preserve executable tokens, signatures, visibility, annotations, manifest placeholders, and all runtime, log, error, UI, and assertion strings.

```kotlin
/**
 * Resolves and caches the image host used for this gallery.
 *
 * Callers must pass a page index from the parsed page list, not a zero-based
 * list offset; the preference is read on every call so a Settings change takes
 * effect without recreating the source. Returns the pinned mirror when the
 * preference is not `auto`, otherwise falls back to the server parsed from
 * the gallery page.
 */
```

### 2. Gradle Kotlin DSL and XML (`.kts`, `.gradle`, `.xml`)

- Keep build scripts self-explanatory. Add a concise comment only where a build directive or non-obvious constraint needs documentation (for example why a plugin or compatibility pin exists), never narration of obvious assignments.
- Preserve manifest placeholders, `ext` keys, plugin ids, and signing/environment variable names exactly.
- Apply the carrier-hygiene and prose rules to any documentation written here.

### 3. Python and PowerShell scripts (`.github/scripts/*.py`, `.ps1`)

- Python files follow the slim PEP 257 format: a concise module docstring, one-line summaries for trivial functions, Args/Returns only where non-obvious, constraints always. No inline `#` narration comments.
- Preserve exact output schemas (`index.min.json` fields, integer source ids, `repo.json` shape) and CLI behavior. Documentation edits must not alter those strings.
- PowerShell helpers use concise comment-based help only when contract details are non-obvious; avoid inline `#` narration comments.

### 4. Migration Policy for Existing Files

- Existing files (including grandfathered comments and docs already in the repository) remain valid; there is no mass-rewrite mandate.
- New code uses the slim format. When a type, function, or method is substantially edited, bring its documentation into compliance in the same change; never rewrite untouched files or untouched members as a drive-by edit.
- Do not casually alter documentation text that tests or build scripts assert on.
- Keep third-party, vendored, and generated files under their existing exceptions; preserve their license headers and notices.

## Verification

For documentation-only changes:

- Review the diff, links, paths, command syntax, and consistency between `AGENTS.md`, `CLAUDE.md`, `README.md`, and the workflow/scripts they reference.
- Confirm zero `_S<digits>` placeholder tokens outside `CLAUDE.md`, zero prohibited carrier characters, zero em dashes in changed documentation prose, and no secrets in the diff.
- Report that no executable check was run; do not claim a build or test result.

For extension or shared-engine changes, run the applicable checks and report any gap:

- `git diff --check`, full diff review, and `git status --short --branch` in both the worktree and the original checkout.
- When an Android SDK is present: the five-extension `assembleRelease` command (with `-x spotlessCheck` only for the legacy concession), `.\gradlew.bat :core:test` for shared logic, and `.\gradlew.bat spotlessCheck` for new or edited Kotlin. Check exit codes and preserve the output as evidence.
- When no local Android SDK is present: state that plainly and treat the GitHub Actions run as the build gate. A compile and signature result is CI evidence, not proof of on-device behavior.
- After the owner pushes, verify the CI run result and the fresh `repo` branch metadata through the GitHub API raw media type: `index.min.json` lists the expected version codes and numeric source ids, `repo.json` carries the signing fingerprint, and the APK and icon entries exist. `raw.githubusercontent.com` may be stale for about 5 minutes.
- Distinguish CI compile and publish evidence, static local checks, and signed-in Mihon device results. A source change is confirmed only when the owner reports the updated version working after force-closing and reopening Mihon (and clearing chapter cache when page lists were stale). Never invent an unobserved device result.
- Preserve or migrate `core/src/test/` coverage when a tested path moves; never delete or weaken assertions to make a build pass. Keep `RandomUACheck` satisfied for any `randomua` use.
