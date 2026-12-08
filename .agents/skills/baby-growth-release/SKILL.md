---
name: baby-growth-release
description: >-
  Build, verify, review, install via wireless ADB, and publish GitHub Releases for the
  Android app BabyGrowth (宝宝成长记, /Users/bytedance/.gemini/antigravity/scratch/baby-growth).
  Use when building APKs, running quality gates, installing to family phones, or publishing a
  new version tag to GitHub.
---

# BabyGrowth Release & Verification Runbook

Always read `AGENTS.md` at the repository root first and strictly obey its security red lines
(never read, print, stage, or commit `local.properties`, keystores, or Qiniu/S3/WebDAV secrets).

## 1. Local Quality Gate (JDK 17)

```bash
cd /Users/bytedance/.gemini/antigravity/scratch/baby-growth
export JAVA_HOME="/opt/homebrew/opt/openjdk@17"
./gradlew testDebugUnitTest lintDebug assembleRelease
```

Verify **0 code lint issues** (filtering out external `NewerVersionAvailable` notices) and APK metadata:

```bash
python3 -c '
import json
with open("app/build/reports/lint-results-debug.sarif") as f:
    data = json.load(f)
results = [r for run in data.get("runs", []) for r in run.get("results", [])]
code_results = [r for r in results if r.get("ruleId") != "NewerVersionAvailable"]
print(f"TOTAL LINT RESULTS: {len(results)}, CODE LINT RESULTS: {len(code_results)}")
assert len(code_results) == 0, code_results
'
/opt/homebrew/share/android-commandlinetools/build-tools/37.0.0/aapt2 dump badging \
  app/build/outputs/apk/release/app-release.apk | head -n 3
```

If Room schema version changed, also verify:
1. Exported `app/schemas/com.family.babygrowth.data.db.AppDatabase/<newVer>.json` is tracked by Git;
2. Run an in-memory Python `sqlite3` check applying `MIGRATION_X_Y` SQL onto `<oldVer>.json` and asserting schema parity + query order.

## 2. Mandatory Local Codex Read-Only Review

Before committing or releasing, run local Codex in read-only sandbox against the uncommitted diff and resolve all P0/P1 findings (and clean P2s):

```bash
cd /Users/bytedance/.gemini/antigravity/scratch/baby-growth
codex exec -s read-only - <<'EOF'
Review the uncommitted changes strictly against AGENTS.md and the task contract.
Report verified P0 / P1 / P2 findings with file and line evidence. Do not read local.properties or secrets.
EOF
```

## 3. Commit, Tag & Real-Device ADB Verification

Check staged files contain zero secrets (`git status -s`), commit, and tag `vX.Y`:

```bash
DEV=$(adb devices | awk 'NR>1 && $2=="device" {print $1; exit}')
adb -s "$DEV" install -r app/build/outputs/apk/release/app-release.apk
adb -s "$DEV" shell dumpsys package com.family.babygrowth | rg 'versionCode|versionName' | head -n 4
adb -s "$DEV" shell monkey -p com.family.babygrowth -c android.intent.category.LAUNCHER 1
sleep 2
adb -s "$DEV" shell pidof com.family.babygrowth
```

- On company Wi-Fi where mDNS is blocked, ask the user for the current wireless debugging `IP:PORT` and run `adb connect <IP:PORT>` first.
- On home Wi-Fi, mDNS auto-connects (`_adb-tls-connect._tcp`).

## 4. Publish GitHub Release (Single-Tag Push)

`.github/workflows/release.yml` runs on every pushed `v*` tag, signs the APK + `latest.json` with GitHub Secrets, and publishes the GitHub Release for in-app auto-update.

```bash
# Push ONLY master and the target release tag (NEVER `git push --tags`)
git push origin master refs/tags/vX.Y
RUN_ID=$(gh run list --workflow=release.yml --limit 5 --json databaseId,headBranch \
  --jq '.[] | select(.headBranch=="vX.Y") | .databaseId' | head -n1)
gh run watch "$RUN_ID" --exit-status
gh release view vX.Y --json name,tagName,url,assets
```
