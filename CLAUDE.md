# ShatExtension - Engineering Guide and Claude Code Context

## Workspace Rules (MUST FOLLOW)

**CRITICAL: All development work must be performed in a Git worktree, never in the original directory.**

**CRITICAL: Always invoke the `karpathy-guidelines` skill at the start of every session, before substantial work, and immediately after each copy back to the original checkout.**

**CRITICAL: No local Android SDK by default. Never claim a local APK build. APK builds and publishing run in GitHub Actions.**

**CRITICAL: `Docs/` is a local-only, Git-ignored archive of handoffs and accumulated findings. Never delete, move, rename, truncate, overwrite, or add any file under `Docs/` to Git; preserve the whole directory unless the owner explicitly directs a specific file operation. Repository references to `Docs/` are local evidence pointers. The same protection applies to `Logs For CI Troubleshoot/`, `signing-key/`, `signingkey.jks`, `.claude/`, and any cached credentials: never copy them into the worktree, logs, screenshots, commits, or release artifacts.**

**CRITICAL: When coding, reviewing code, reading files, or performing any local codebase analysis, read the entire related logic - the full function body, every call site that reaches it, every helper/dependency it calls into, shared state, and sibling modules - rather than partial snippets or the first N lines. Never assume behavior, type, control flow, lifecycle, or side effects when uncertain: dig deeper until you have the complete picture. Explicitly ignore context-window and response-length worries when deciding how much to read; getting the full context wins over saving tokens. This applies equally to writing code, editing code, answering questions, and reviewing diffs.**

**CRITICAL: No local Android toolchain is guaranteed. At the time of writing (2026-12-23) Java 21 is installed (`JAVA_HOME` set) but there is no Android SDK (`ANDROID_HOME`/`ANDROID_SDK_ROOT` unset, no SDK under `%LOCALAPPDATA%\Android\Sdk`). Local Gradle APK builds are unavailable until an Android SDK is installed and `local.properties` or `ANDROID_HOME` points at it. GitHub Actions (JDK 25, Python 3.12, Ubuntu) performs every APK build, signing, repo-index generation, and publishing step. Do not claim a build, sign, or test result without the exact CI run or local command output that proves it.**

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
2. **Trace the problem.** Read the whole affected source in `src/<lang>/<name>/`, the shared engine it uses (`core/`, `stub/`, `compiler/`, `lint-rules/`, `gradle/build-logic/`, `common/`), and the CI workflow. Understand the site or API behavior from `Docs/HANDOFF*.md` and maintained clients before editing. The sandbox cannot reach some NSFW sites (nhentai fails via curl and WebFetch), so rely on the owner's device tests, clear diagnostics in error messages, and the GitHub API reference playbook in `Docs/HANDOFF.md`.
3. **Make the smallest change in the worktree.** Follow the Code Documentation Format below. Preserve existing behavior outside the fix. Add or retain regression coverage where a tested path moves (`core/src/test/`); never weaken an assertion to get a pass. Extension modules have no local unit tests and are validated by the CI build plus the owner's Mihon device tests; do not imply otherwise.
4. **Version once.** For an extension change, increment `versionCode` in that extension's `build.gradle.kts` inside the `keiyoushi { }` block. For a shared `core/`, `stub/`, `compiler/`, `lint-rules/`, or `gradle/build-logic/` change that alters built APKs, bump the `versionCode` of every built extension that consumes it. Skip the bump for docs or tests alone unless the owner directs otherwise. Never restate live version codes in `CLAUDE.md`; the module build files are the single source of truth.
5. **Update the affected guidance.** Check `README.md` for user steps and this guide for changed paths, architecture, commands, and invariants. Keep detailed incident logs, measurements, and handoff notes under the local-only `Docs/` archive or `Logs For CI Troubleshoot/` (never add them to Git). Keep `AGENTS.md` a short entry point.
6. **Verify before copying.** Run the applicable checks below on the final files. Review new files and the full diff. Run `git diff --check` and scan for secrets, carrier characters, em dashes, and unfinished `_S<digits>` slots. If the local toolchain is absent, say so plainly and treat the CI run as the build gate; never describe an unrun build as passing. Report any gaps.
7. **Copy only verified files.** Recheck the original against its starting state. Reconcile overlapping edits in the worktree and retest before copying. Use PowerShell `Copy-Item -LiteralPath` with explicit paths, preserving the directory layout. Exclude `.git`, `.gradle`, build outputs, `repo/`, `apk/`, `.claude/`, `Docs/`, `Logs For CI Troubleshoot/`, `signing-key/`, `signingkey.jks`, credentials, and logs from source transfers.
8. **Recheck the original.** Immediately reread and apply its full `CLAUDE.md` and reactivate `karpathy-guidelines`. Compare copied files with the tested files by SHA-256 and inspect the resulting `git diff`. Make corrections in the worktree and repeat verification.
9. **Handle publishing separately.** The owner pushes `main`; the push triggers `.github/workflows/build-repo.yml`, which builds the explicitly listed extensions, signs with repository secrets, validates the emitted source metadata against `expected-sources.json`, runs the repository scripts, and force-publishes the orphan `repo` branch. Verify the CI run result and the fresh published metadata, then report what was actually tested by CI versus by the owner's device session. `raw.githubusercontent.com` caches for about 5 minutes, so read fresh repo-branch content through the GitHub API raw media type. Tell the owner that a Mihon extension update takes effect only after force-closing and reopening Mihon, and that stale chapter caches may need clearing.
10. **Finish locally.** For a local commit, stage only the verified paths in the original checkout. Inspect the entire staged diff and `git diff --cached --check`. Keep unrelated staged work out of the commit. Use `write-veilvoice-commit` to create and verify the commit, then stop. Leave pushing, tagging, and history changes to the owner. Keep every commit message neutral and free of source names; the public history started as a single orphan root commit and also has the docs guide commit, so do not amend, force-push, or rewrite it unless the owner explicitly directs that.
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
- **Cross-harness commit skill.** `write-veilvoice-commit` is installed across Claude Code, OpenCode, Codex, and Antigravity and handles step 10's local commit through `run_writer.py`; the message it generates follows the VeilVoice 29-commit house style and carrier rules. The repository's predecessor commits are neutral and contain no source names, so the skill falls back to the house-style specification plus any local style analogues.
- **Hooks coverage.** The user-level `session_settings_lock.py` hook applies here. The `--use-openrouter` gate in `veilvoice_prose_delegation_guard.py` reaches this project through Claude Code's settings only; in T3 Code, OpenCode, Codex, and Antigravity, the once-per-session gate holds through the rule above that requires the harness's interactive question tool before the first flag-carrying run.
- **No local Android toolchain.** CI is the only build and publish path documented here unless the owner installs an Android SDK and confirms local builds work.

---

## Project Overview & Tech Stack

ShatExtension is a personal [Mihon](https://mihon.app) extension repository hosting five NSFW sources that keiyoushi removed and purged from its history: NHentai (`src/all/nhentai`, a multi-language source), Hentai2Read (`src/en/hentai2read`), E-Hentai including ExHentai (`src/all/ehentai`), Pururin (`src/all/pururin`), and Hitomi (`src/all/hitomi`). Only the `src/` extensions are project-specific; the repository uses the current keiyoushi extension engine (`stub/`, `compiler/`, `core/`, `lint-rules/`, `gradle/build-logic/`, plus CI scripts). The old `lib/` and `lib-multisrc/` trees are not retained because none of the five sources use them; re-vendor them from upstream only when a future source needs a library or theme. The code was originally sourced from the pre-removal fork `akshar2324/extensions-source` and has been migrated to the tachiyomix 1.6/1.7 `KeiSource` engine. The public git history is neutral and omits source names; `README.md` intentionally omits source names. Zero keiyoushi references is impossible (the engine's `keiyoushi.*` package namespace and build/CI tooling are part of the upstream engine); do not try to finish removing them. Licensed under the Apache License 2.0.

| Component | Current implementation |
|-----------|------------------------|
| Language | Kotlin 2.4.10 + KSP 2.3.9, Java target 11, Gradle Kotlin DSL |
| Build system | Gradle 9.9.4 wrapper (`gradle-wrapper.properties`), Android Gradle Plugin 9.5.3, convention plugins in `gradle/build-logic/` |
| Android SDK | compileSdk 37, targetSdk 37, minSdk 26 (pinned in `gradle/kei.versions.toml`) |
| Extension API | tachiyomix 1.6-compatible `stub/` contract (plus `compiler/` KSP and `core/` runtime); each extension declares `contentWarning`, uses `@Source` + `KeiSource`, and stamps `versionName = "1.6.$versionCode"` with Android `versionCode = 106000 + versionCode` (Mihon 1.4.x APKs are rejected by Mihon main; Mihon v0.21.3 still reads the legacy format) |
| Libraries | kotlinx-coroutines 1.11.0, kotlinx-serialization 1.11.0 (compileOnly), OkHttp 5.4.0, jsoup 1.22.2, injekt, QuickJS, JUnit 4.13.2 |
| Lint/format | Spotless 8.10.1 with ktlint 1.8.0, `ktlintCodeStyle.xml`, `stub/`/`compiler/`/`core/`/`lint-rules/` conventions; CI enforces `spotlessCheck` through `preBuild` |
| CI build | GitHub Actions `.github/workflows/build-repo.yml`: Ubuntu, JDK 25 (Temurin), Python 3.12, Gradle setup action; no local Android toolchain required |
| Repository index | `assembleRelease` emits `build/keiyoushi-source-info.json`; `.github/scripts/move-built-apks.py` and `.github/scripts/create-repo.py` consume it and validate against `.github/scripts/expected-sources.json` to produce `repo/` |
| Publishing | `peaceiris/actions-gh-pages` force-publishes an orphan `repo` branch (`index.min.json`, `apk/`, `icon/`, `repo.json`) |
| Signing | Release APKs signed from `signingkey.jks` via repository secrets `SIGNING_KEY` (base64), `ALIAS`, `KEY_STORE_PASSWORD`, `KEY_PASSWORD`; falls back to debug key when absent |
| License | Apache License 2.0 (`LICENSE`) |

## Project Structure

| Path | Responsibility |
|------|----------------|
| `src/all/nhentai/` | NHentai extension (`NHentai.kt`, `CloudflareChallengeInterceptor.kt`); Cloudflare-protected, DOM-scrapes `/g/`, WebView Cloudflare solver, image-server preference and retry interceptor, `@Source` plus `build.gradle.kts` DSL |
| `src/en/hentai2read/` | Hentai2Read extension (`Hentai2Read.kt`); redesigned Inertia site parsed from the `data-page="app"` JSON payload, `@Source`, `build.gradle.kts` |
| `src/all/ehentai/` | E-Hentai and ExHentai extension (`EHentai.kt`, `EHUtil.kt`, `ExGalleryMetadata.kt`, `MetadataCopier.kt`, `Tag.kt`, `UriFilter.kt`, `UriGroup.kt`); dynamic baseUrl and cookies, `@Source`; `CI == "true"` pins e-hentai.org for the metadata build |
| `src/all/pururin/` | Pururin extension (`Pururin.kt`, `PururinFilters.kt`); `@Source`, base URL `https://pururin.me` |
| `src/all/hitomi/` | Hitomi extension (`Hitomi.kt`, `HitomiDto.kt`, `Filters.kt`); self-contained, parses `gg.js` and `.nozomi` B-tree, loopback image interceptor, CDN `gold-usergeneratedcontent.net` |
| `core/` | Shared Kotlin runtime under `keiyoushi.utils`, `keiyoushi.network`, `keiyoushi.source` (`KeiSource`, models, Mirror/CustomUrl preferences, helpers); `core/src/test/` holds JVM unit tests and React Flight capture scripts |
| `stub/` | tachiyomix-compatible extension API stubs (`HttpSource`, `Source`, models, preferences) compiled as `compileOnly` by extensions |
| `compiler/` | KSP processor that validates `@Source` classes and generates the `keiyoushi.source.Generated` entry point and preference wiring |
| `lint-rules/` | Custom lint detectors used by extension builds |
| `gradle/build-logic/` | Convention plugins: `ExtensionPlugin` (extension APK config, signing, KSP, R8 shrink JAR, manifest generation, metadata JSON, versioning), `ThemePlugin`, `LibraryPlugin`, `DocsPlugin`, `SpotlessPlugin`, `AndroidBasePlugin`, DSL and tasks |
| `common/AndroidManifest.xml`, `common/proguard-rules.pro` | Shared manifest stub and ProGuard rules (serialization/Injekt keep rules; optimization/obfuscation toggles commented) |
| `settings.gradle.kts`, `build.gradle.kts`, `gradle.properties`, `gradle/libs.versions.toml`, `gradle/kei.versions.toml` | Auto-includes `:core`, `:stub`, `:compiler`, `:lint-rules`, and every `src/<lang>/<name>/` module discovered on disk; configuration cache and parallel builds enabled |
| `.github/workflows/build-repo.yml` | Builds the five listed `assembleRelease` modules plus `:core:testDebugUnitTest`, collects APKs and `keiyoushi-source-info.json`, publishes `repo` branch |
| `.github/workflows/generate-keystore.yml` | Manual-dispatch one-time keystore and secrets generator; uploads a private artifact |
| `.github/scripts/create-repo.py` | Reads `keiyoushi-source-info.json`, validates against `expected-sources.json`, copies icons, and writes `index.min.json` and required `repo.json` with signing fingerprint |
| `.github/scripts/expected-sources.json` | Golden extension/source identity fixture (5 packages, 51 source IDs, names, langs) checked by `create-repo.py` |
| `.github/scripts/move-built-apks.py` | Moves collected APKs from `~/apk-artifacts` into `repo/apk` with names normalized to `tachiyomi-<id>-v<version>.apk` |
| `Docs/` | Local-only Git-ignored handoff and evidence archive (`HANDOFF.md`, dated handoffs); never commit or delete |
| `Logs For CI Troubleshoot/`, `signing-key/`, `signingkey.jks`, `.claude/` | Local-only CI logs, signing material, and Claude settings; Git-ignored; preserve untouched |
| `AGENTS.md` | Short entry point pointing every agent at this guide |
| `README.md` | Minimal user instructions (Mihon repo URL); intentionally omits source names |

## Development, Testing, and Build Commands

**Documentation only.** Review the diff, links, paths, command syntax, and consistency between `AGENTS.md` and `CLAUDE.md`. Skip builds, CI runs, version changes, and publishing.

**Local builds (only when an Android SDK is installed).** Run from the worktree root in PowerShell and check each command's exit code before continuing:

```powershell
# Build every published extension exactly as CI does
.\gradlew.bat :src:all:nhentai:assembleRelease :src:all:ehentai:assembleRelease :src:all:pururin:assembleRelease :src:all:hitomi:assembleRelease :src:en:hentai2read:assembleRelease

# Shared-engine unit tests
.\gradlew.bat :core:testDebugUnitTest

# Formatting check for new or edited Kotlin (legacy files may still fail)
.\gradlew.bat spotlessCheck
```

- Confirm `java -version`, `ANDROID_HOME` or `ANDROID_SDK_ROOT`, and `local.properties` before claiming a local build is possible. At the time of writing there is no Android SDK, so a local Gradle Android build fails; use CI and say so. The toolchain needs JDK 17 or newer (CI uses JDK 25).
- `gradle.properties` enables configuration cache, configure-on-demand, parallel builds, and a 6 GiB JVM heap. Avoid changing shared Gradle properties for a single-source task.
- `settings.gradle.kts` auto-discovers every `src/<lang>/<name>/` module and includes `:core`, `:stub`, `:compiler`, `:lint-rules`. The commented `loadIndividualExtension(...)` helper is a local-development convenience only; do not commit narrowed module loads unless the owner directs it.
- `preBuild` runs `spotlessCheck` in CI, so new and edited files must conform to this guide; run `.\gradlew.bat spotlessApply` locally before finishing if a file is reformatted.
- `wait` for the real CI run before reporting any APK result. A green compile is not a user device test; a signed-in Mihon session is confirmed only by the owner's device report.

### CI and publishing loop

1. The owner pushes to `main` (a push that changes only `**.md` is ignored by `build-repo.yml`); `workflow_dispatch` can also start a run against `main`.
2. `.github/workflows/build-repo.yml` decodes `secrets.SIGNING_KEY` to `signingkey.jks` when set (otherwise warns and falls back to the debug key), runs the five `assembleRelease` tasks plus `:core:testDebugUnitTest`, and copies built APKs and `build/keiyoushi-source-info.json` files into `~/apk-artifacts` preserving their paths.
3. `move-built-apks.py` moves APKs into `repo/apk`, then `create-repo.py` validates the source metadata against `expected-sources.json` (5 packages, 51 source IDs/names/langs, extension lib 1.6), copies icons from `src/<module>/res/mipmap-xxxhdpi/ic_launcher.png` into `repo/icon`, and writes `index.min.json` and `repo.json`.
4. `peaceiris/actions-gh-pages` publishes `repo/` to the orphan `repo` branch with `force_orphan: true`. The branch must remain public for Mihon to fetch it; note that this re-exposes the sources to the same DMCA risk that caused their earlier removal.
5. Adding a source module is not automatically built by CI: add its `src:<lang>:<name>:assembleRelease` task to the workflow's `./gradlew` line and add its package/source identities to `expected-sources.json`. That is the only manual CI step; `create-repo.py` is otherwise source-agnostic.
6. Verify a run and the published metadata. GitHub CLI (`gh`) is not installed; use the cached Git Credential Manager token through `curl` (never print or persist it), or read the run summary in the GitHub UI if the owner provides it. Read fresh repo-branch content through the API raw media type, not `raw.githubusercontent.com`, which CDN-caches for about 5 minutes.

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

- Keep the engine's `versionName` at `1.6.$versionCode` and Android `versionCode` at `106000 + versionCode` (stamped by `ExtensionPlugin.kt`); Mihon main accepts extension lib 1.6 only.
- Extension modules use `build.gradle.kts` with `plugins { alias(kei.plugins.extension) }` and a `keiyoushi { name; versionCode; contentWarning; source { ... }; deeplink { ... } }` block. `name`, `lang`, `id`, and `baseUrl` are injected by KSP via `@Source`; do not declare `name`, `lang`, or `id` in the source class. `baseUrl` may be overridden only when the DSL declares a plain static URL (E-Hentai uses this).
- Sources extend `keiyoushi.source.KeiSource`; `SourceFactory`, `ParsedHttpSource`, per-source `UrlActivity`, and per-source `AndroidManifest.xml` are obsolete. Multiple `source {}` blocks replace a factory; URL intent filters come from `deeplink {}`.
- `contentWarning` (`SAFE`, `MIXED`, `NSFW`) is mandatory and maps to `tachiyomix.contentWarning` (1/2/3 in source-info JSON; NSFW is 3). Manifest metadata also includes `tachiyomix.name`, `tachiyomi.extensionLib=1.6`, `tachiyomi.extension.nsfw`, and `tachiyomi.extension.class=keiyoushi.source.Generated`.
- Source IDs are auto-computed from the MD5 of `"<name.lowercase()>/<lang>/<versionId>"` with `versionId` defaulting to 1; preserve existing gives by keeping `name`/`lang` unchanged or setting `id` explicitly in `source {}` (NHentai `all` and E-Hentai `pt-BR` are explicit). Never override `id` or `lang` in the Kotlin class.
- `common/proguard-rules.pro` keeps Injekt and kotlinx-serialization metadata; preserve those rules. R8 minification/shrinking is enabled by the new engine (`isMinifyEnabled = true` plus the extension JAR shrink task), unlike the old engine.

## Machine Locations & Environment Variables

- **Original checkout:** `V:\Projects\ShatExtension`; `C:\Users\shat\Desktop\ShatExtension` is a junction to the same directory. Use either path, never delete the junction, and never re-add the project in T3 Code (that deletes its threads).
- **Worktree:** `V:\Worktrees\T3\ShatExtension\<thread-id>` for the active T3 thread; confirm the actual path with `git worktree list`.
- **Local evidence:** `Docs/HANDOFF.md`, `Docs/HANDOFF-2026-06-15.md`, `Docs/HANDOFF-2026-07-01.md`, `Logs For CI Troubleshoot/`. Treat every claim in a handoff as a hint to verify against current code, git, and CI; the code is the source of truth.
- **Signing (local, ignored):** `signingkey.jks` at the original checkout root (`*.jks` is ignored; `signing-key/` is also ignored). `ALIAS`, `KEY_STORE_PASSWORD`, and `KEY_PASSWORD` exist as persistent Windows User environment variables on this PC. The repository secrets are `SIGNING_KEY` (base64 keystore), `ALIAS`, `KEY_STORE_PASSWORD`, and `KEY_PASSWORD`; `generate-keystore.yml` is the one-time minting workflow. The certificate SHA-256 `0dc0d6b5d6399ab562c7c5f8ea31f702e254172a6044d194d33905ef68a80b0b` is encoded in `create-repo.py` as `signingKeyFingerprint` for Mihon auto-trust. Never print, copy into logs, or commit any value.
- **GitHub:** remote `origin` is `https://github.com/Dat-Ngu/ShatExtension.git`; Mihon repo URL is in `README.md`. Git Credential Manager holds the cached push credential; `gh` is not installed. The token is used only inside a command variable and never echoed or written to disk.
- **Toolchain facts (verified 2026-12-23):** Java 21 Temurin is installed (`C:\Program Files\Eclipse Adoptium\jdk-21.0.12.101-hotspot`, `JAVA_HOME` set); no Android SDK is present (`ANDROID_HOME` and `ANDROID_SDK_ROOT` unset; no `%LOCALAPPDATA%\Android\Sdk`). CI uses JDK 25, Gradle 9.9.4, AGP 9.5.3, Kotlin 2.4.10 + KSP, and Python 3.12. Re-check before suggesting a local build.
- **Environment variables:** `ALIAS`, `KEY_STORE_PASSWORD`, `KEY_PASSWORD` (signing, local and CI), `ANDROID_HOME` / `ANDROID_SDK_ROOT` (SDK location for local Gradle), `CI` (the e-hentai source still checks `System.getenv("CI") == "true"` to pin `e-hentai.org`).

## Critical Gotchas & Invariants

- **`gradlew` executable bit:** `gradlew` must stay mode `100755`. Windows strips it; restore with `git update-index --chmod=+x gradlew` and verify `git ls-files -s gradlew`. CI symptom is `./gradlew: Permission denied`, exit 126.
- **Spotless in CI and preBuild:** `AndroidBasePlugin.kt` wires `preBuild.dependsOn(spotlessTaskName())` (`spotlessCheck` when `CI=true`, `spotlessApply` otherwise). CI enforces `spotlessCheck`; run `spotlessApply` locally before finishing if a file is reformatted, and run `lintRelease` on touched Android modules when a local SDK is available.
- **Minification is enabled by the new engine:** `ExtensionPlugin.kt` sets `isMinifyEnabled = true`, applies `common/proguard-rules.pro`, and builds a ProGuard-shrunk signed extension JAR in addition to the APK. The old engine disabled minification to avoid an R8/kotlinx-serialization crash class; verify every migrated extension on device after CI builds it. Do not re-disable minification or optimization without owner direction and a device test.
- **Version bump is the update signal:** Mihon offers an update when `versionCode` increases (or when an installed 1.4 extension sees a listing with `libVersion` 1.6). Bump `versionCode` in the module's `build.gradle.kts` `keiyoushi { }` block. The engine stamps `versionName = 1.6.<versionCode>` and Android `versionCode = 106000 + <versionCode>`, so a bumped old 64 becomes 65 / 1.6.65 / 106065. After updating, Mihon runs old code until it is force-closed and reopened; clear chapter cache (Settings, Data and Storage) if cached page lists look stale.
- **Current engine anchors (tachiyomix 1.6/1.7):** sources are `@Source abstract class ... : KeiSource()`; implement the suspend methods `getPopularMangaList`, `getLatestMangaList`, `getSearchMangaList`, `getMangaUpdate`, `getPageList`, plus optional `getMangaByUrl`, `getImageUrl`, `getImageRequest`, `configureClient`, `configureHeaders`, `getFilterList(data)`. Use `keiyoushi.source.model` types (`SManga`, `SChapter`, `Page`, `MangasPage`, `SMangaUpdate`), `keiyoushi.network.Fetch` with `client.get`/`post`/`call`, `keiyoushi.utils.parseAs`/`asJsoup`/date helpers/`getPreferencesLazy`. `SourceFactory`, `ParsedHttpSource`, RxJava `Observable`, per-source `UrlActivity`, and per-source `AndroidManifest.xml` are obsolete. `stub/` is compileOnly; `core/` is bundled into the extension. Extensions may inject only `Application`, `Context`, `Json`, `ProtoBuf`, `XML`, `NetworkHelper`, and `JavaScriptEngine` through Injekt.
- **nhentai and Cloudflare:** stock Mihon's default `network.client` includes an auto-solving `CloudflareInterceptor` (background WebView harvests `cf_clearance` and retries) that aborts on interactive challenges. The extension's `CloudflareChallengeInterceptor` replaces it on the NHentai client: on `cf-mitigated: challenge`, it clears stale `cf_clearance`, loads the URL in `runWebViewBlocking` with the exact request UA, shows `TURNSTILE_AREA` through `showToUser` only if the challenge does not pass within 5 seconds, waits for a new `cf_clearance` in the shared `CookieManager`, and retries. `cf_clearance` is bound to the exact User-Agent, so never add randomua or a custom UA to nhentai (the user may set a current Chrome-Android UA in Mihon Settings, not in the extension); `configureClient()` must keep the CloudflareChallengeInterceptor added before `RetryInterceptor` so solver failures are not retried. `/g/{id}/` loads while `/api/gallery/{id}` is Cloudflare-blocked; the source DOM-scrapes `/g/`, derives tags by href, and extracts page image URLs from the page's own thumbnails. Keep the diagnostics that distinguish a Cloudflare block from a page-format change.
- **nhentai image fetching:** thumbnails sometimes carry a doubled extension; the strip-`t` regex in `NHentai.kt` collapses `{n}t.ext.ext` to `{n}.ext`. `configureClient()` pins HTTP/1.1, installs `RetryInterceptor` (buffers image/thumbnail bodies and retries mid-stream failures on a fresh connection), and applies `rateLimit(3)`. The "Image server" preference (`image_server`, default `1`) pins every image request to that `i{n}` mirror and corrects stale cached hosts; when forced, do not rotate to other mirrors. The remaining connection resets were traced to the user's VPN/DNS path (Google DoH was the culprit; strict VPN NAT plus a personal resolver fixed it), not extension code; keep that in mind before blaming the source.
- **E-Hentai/ExHentai:** ExHentai login uses `ipb_member_id`, `ipb_pass_hash`, and `igneous` cookies, and the "Force e-hentai" preference defaults ON, so plain e-hentai.org works without login. The class overrides `baseUrl` dynamically over the static DSL URL; the `CI == "true"` pin remains harmless. The old `EHUrlActivity` is replaced by the `deeplink {}` DSL plus `getMangaByUrl`; ExHentai links are accepted as well as e-hentai.org links. `getPageList` walks `#gdt a` page links and `getImageUrl` lazily fetches `#img`.
- **Pururin notes:** the old impossible `hasAttr("abs:src")` check was replaced by `attr("abs:data-src")` with fallback to `attr("abs:src")`, and the `.replace("t.", ".")` image transform is retained until device-tested against live URLs. `parsePageRange` now guards single-character input. `PururinFilters.kt` still has duplicate tag id `13004` ("Artist CG" and "Manga"); verify on the site before changing it. A single-tag browse workaround remains in search.
- **Hentai2Read:** the site was rebuilt on Inertia; old selectors (`div.book-grid-item`, `ul.list-simple-mini`, `ul.nav-chapters`) and old `/<slug>/` and `/hentai-list/...` URLs are gone. Listings now use `/browse` (recently updated), `/browse/most-viewed`, `/browse/page-N`, and `/browse/<sort>/page-N`; search uses GET `/search?q=...&type=...&sort=...&status=...&page=...`; books live at `/doujinshi|original|imageset/<id>-<slug>`; chapters are `/reader/<book>/<chapter>/page-1`; reader images come from `props.images` on `https://hentaicdn.com/...`. The source parses the `<script data-page="app" type="application/json">` payload, skips video cards, and resolves legacy `/<slug>/` URLs through search on a best-effort basis. Keep filters aligned with the new `artist:`/`tag:`/`-tag:` query syntax.
- **Hitomi:** parses `gg.js` with regexes and binary-searches `.nozomi` via `ByteBuffer`; image URLs are computed inside a `127.0.0.1` loopback interceptor pointing at `a{offset+1}.gold-usergeneratedcontent.net`. It references public OkHttp internals `okhttp3.internal.http2.StreamResetException` / `ErrorCode` (verified in OkHttp 5.5.x; engine pins 5.4.0). `getMangaUpdate` fetches the gallery script once for details and the chapter; `galleriesIndexVersion` is cached behind a `Mutex`; search results are cached by query/filter key. If it breaks, inspect the regexes/URL scheme for reader pages and the `.nozomi`/`galleriesindex` paths for browse/search, and keep the gg.js/nozomi algorithm untouched unless proven wrong.
- **Mihon repo format:** `repo.json` is required at the `repo` branch root or Mihon reports the misleading "invalid URL" (it fetches the sibling metadata file). `create-repo.py` writes `{"index_v2": null, "meta": {"name", "website", "signingKeyFingerprint"}}` and builds `index.min.json` from each module's `build/keiyoushi-source-info.json`: entry name is `Tachiyomi: <name>`, `code` is the 1060xx Android versionCode, `version` is `1.6.x`, `nsfw` is 0 only for SAFE content warning, and source ids are validated as integers against `expected-sources.json`. Icons are copied from `res/mipmap-xxxhdpi/ic_launcher.png`; APKs and icons are referenced relatively (`apk/...`, `icon/<pkg>.png`). Verify published files through the GitHub API raw media type because `raw.githubusercontent.com` caches for about 5 minutes.
- **Public surface discipline:** `README.md` and commit messages intentionally omit source names; keep commit messages neutral (the history currently has the neutral orphan root commit plus the docs guide commit) and never put source names, credentials, tokens, or private paths in public text unless the owner directs it. Do not amend, force-push, or rewrite history unless the owner explicitly directs it. Do not add `Docs/`, `Logs For CI Troubleshoot/`, `signing-key/`, `signingkey.jks`, or `.claude/` to Git or copy them out of the original checkout.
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
- Preserve manifest placeholders, `keiyoushi` DSL keys, plugin ids, and signing/environment variable names exactly.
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
- When an Android SDK is present: the five-extension `assembleRelease` command, `.\gradlew.bat :core:testDebugUnitTest` for shared logic, and `.\gradlew.bat spotlessCheck` for new or edited Kotlin. Check exit codes and preserve the output as evidence.
- When no local Android SDK is present: state that plainly and treat the GitHub Actions run as the build gate. A compile and signature result is CI evidence, not proof of on-device behavior.
- After the owner pushes, verify the CI run result and the fresh `repo` branch metadata through the GitHub API raw media type: `index.min.json` lists the expected `1.6.x` versions, `1060xx` codes, and 51 numeric source ids, `repo.json` carries the signing fingerprint, and the APK and icon entries exist. `raw.githubusercontent.com` may be stale for about 5 minutes.
- Distinguish CI compile and publish evidence, static local checks, and signed-in Mihon device results. A source change is confirmed only when the owner reports the updated version working after force-closing and reopening Mihon (and clearing chapter cache when page lists were stale). Never invent an unobserved device result.
- Preserve or migrate `core/src/test/` coverage when a tested path moves; never delete or weaken assertions to make a build pass.
