#!/usr/bin/env python3
"""
ZnepLinkCleaner — Release Metadata Extractor, Commit Explorer Exporter &
Optional Local Workstation GitHub Sync Helper.

Primary CI/CD usage (zero-token, invoked by `.github/workflows/release-and-pages.yml`):
  - `python3 scripts/sync_github.py --amend-release-commit [--push]`
    Auto-amends `HEAD` with the canonical title, `User Prompt`, and `Changes` from
    `ReleaseNotes.kt` if `HEAD` bumped `versionName` and lacks `User Prompt:`.
  - `python3 scripts/sync_github.py --backfill-prompt-commits [--since-tag v26.0] [--push]`
    One-time deterministic `commit-tree` replay for historical release commits missing
    `User Prompt:`, preserving file trees and non-release commits while moving tags.
  - `python3 scripts/sync_github.py --extract-release-meta [--notes-out <path>]`
    Reads `versionName` from `app/build.gradle.kts` and the matching title, verbatim
    `userPrompt`, and `highlights` from `ReleaseNotes.kt` so GitHub Actions can create
    annotated `v<version>` tags and GitHub Release notes automatically.
  - `python3 scripts/sync_github.py --export-commits-only`
    Exports full Git commit and tag history to `download_portal/git_commits.json` for
    the live embedded GitHub Commit Explorer on https://linkcleaner.znep.com.

Optional local-workstation usage (`python3 scripts/sync_github.py [--force]`):
  - When `GITHUB_TOKEN` is set in a developer's local environment or gitignored `.env`,
    pushes `main`, annotated tags, `gh-pages`, and GitHub Release assets directly.
"""

import argparse
import fcntl
import json
import os
import re
import shutil
import subprocess
import sys
import tempfile
import urllib.error
import urllib.parse
import urllib.request

ROOT_DIR = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
PORTAL_DIR = os.path.join(ROOT_DIR, "download_portal")
GITHUB_REPO = "znep/znep-link-cleaner"
GITHUB_REMOTE_URL = f"https://github.com/{GITHUB_REPO}.git"

AUTHOR_ENV = {
    "GIT_AUTHOR_NAME": "Marc Slemko",
    "GIT_AUTHOR_EMAIL": "marcs@znep.com",
    "GIT_COMMITTER_NAME": "Marc Slemko",
    "GIT_COMMITTER_EMAIL": "marcs@znep.com",
}


def run_git(args, env=None, check=True, cwd=ROOT_DIR):
    merged_env = os.environ.copy()
    if env:
        merged_env.update(env)
    return subprocess.run(
        ["git", "-c", f"safe.directory={cwd}"] + args,
        cwd=cwd,
        env=merged_env,
        capture_output=True,
        text=True,
        check=check,
    )


def parse_version_name_from_gradle_text(gradle_text):
    """Extracts versionName from Gradle Kotlin DSL file content."""
    if not gradle_text:
        return ""
    m = re.search(r'versionName\s*=\s*"([^"]+)"', gradle_text)
    return m.group(1).strip() if m else ""


def get_current_version_name(cwd=ROOT_DIR):
    """Reads versionName from app/build.gradle.kts."""
    gradle_path = os.path.join(cwd, "app", "build.gradle.kts")
    try:
        if os.path.exists(gradle_path):
            with open(gradle_path, "r", encoding="utf-8") as f:
                ver = parse_version_name_from_gradle_text(f.read())
                if ver:
                    return ver
    except Exception:
        pass
    return "25.0"


def extract_release_metadata(version=None, notes_path=None, cwd=ROOT_DIR):
    """
    Extracts structured release metadata (version, tag_name, title, user_prompt,
    highlights, subject, notes_markdown, found) for `version` (defaults to current
    versionName in app/build.gradle.kts) from ReleaseNotes.kt.
    """
    ver = version or get_current_version_name(cwd=cwd)
    tag_name = f"v{ver}"
    if notes_path is None:
        notes_path = os.path.join(
            cwd, "app", "src", "main", "java", "com", "example", "model", "ReleaseNotes.kt"
        )

    title = f"ZnepLinkCleaner {tag_name}"
    user_prompt = ""
    highlights = []
    found = False

    if os.path.exists(notes_path):
        with open(notes_path, "r", encoding="utf-8") as f:
            notes_text = f.read()

        block_pattern = re.compile(
            r'ReleaseNote\(\s*version\s*=\s*"'
            + re.escape(ver)
            + r'".*?title\s*=\s*"((?:[^"\\]|\\.)*)".*?userPrompt\s*=\s*"((?:[^"\\]|\\.)*)".*?highlights\s*=\s*listOf\(',
            re.DOTALL,
        )
        m = block_pattern.search(notes_text)
        if m:
            found = True
            title = m.group(1).replace('\\"', '"').replace("\\$", "$").strip()
            user_prompt = m.group(2).replace('\\"', '"').replace("\\$", "$").strip()
            # Walk forward from the opening '(' of highlights = listOf(...) respecting quotes/escapes
            idx = m.end()
            depth = 1
            in_str = False
            escaped = False
            while idx < len(notes_text) and depth > 0:
                ch = notes_text[idx]
                if in_str:
                    if escaped:
                        escaped = False
                    elif ch == "\\":
                        escaped = True
                    elif ch == '"':
                        in_str = False
                else:
                    if ch == '"':
                        in_str = True
                    elif ch == "(":
                        depth += 1
                    elif ch == ")":
                        depth -= 1
                idx += 1
            highlights_body = notes_text[m.end() : idx - 1]
            highlights = [
                h.replace('\\"', '"').replace("\\$", "$")
                for h in re.findall(r'"((?:[^"\\]|\\.)*)"', highlights_body)
            ]

    subject = f"{tag_name}: {title}"
    body_lines = []
    if user_prompt:
        body_lines.append("User Prompt:")
        body_lines.append(f'"{user_prompt}"')
        body_lines.append("")
    if highlights:
        body_lines.append("Changes:")
        for h in highlights:
            body_lines.append(f"- {h}")
    notes_markdown = "\n".join(body_lines).strip() or f"Release {tag_name}"

    return {
        "version": ver,
        "tag_name": tag_name,
        "title": title,
        "subject": subject,
        "user_prompt": user_prompt,
        "highlights": highlights,
        "notes_markdown": notes_markdown,
        "found": found,
    }


def format_release_commit_message(meta):
    """Formats the canonical prompt-annotated Git commit message for a release."""
    return f"{meta['subject']}\n\n{meta['notes_markdown']}\n"


def get_version_name_at_commit(sha, cwd=ROOT_DIR):
    """Reads versionName from app/build.gradle.kts at a specific Git commit."""
    res = run_git(["show", f"{sha}:app/build.gradle.kts"], check=False, cwd=cwd)
    if res.returncode != 0:
        return ""
    return parse_version_name_from_gradle_text(res.stdout)


def get_commit_message(sha, cwd=ROOT_DIR):
    """Returns the full commit message (subject + body) for a commit SHA."""
    res = run_git(["log", "-1", "--format=%B", sha], check=False, cwd=cwd)
    return res.stdout if res.returncode == 0 else ""


def commit_has_user_prompt(sha, cwd=ROOT_DIR):
    """Returns True if the commit message already includes a User Prompt section."""
    return "user prompt:" in get_commit_message(sha, cwd=cwd).lower()


def detect_release_version_bump(sha="HEAD", cwd=ROOT_DIR):
    """
    Returns the new versionName if `sha` changed `versionName` in app/build.gradle.kts
    compared to its first parent (or if `sha` is the root commit), otherwise "".
    """
    cur_ver = get_version_name_at_commit(sha, cwd=cwd)
    if not cur_ver:
        return ""
    parents_res = run_git(["rev-list", "--parents", "-n", "1", sha], check=False, cwd=cwd)
    if parents_res.returncode != 0:
        return ""
    parts = parents_res.stdout.strip().split()
    if len(parts) <= 1:
        return cur_ver
    prev_ver = get_version_name_at_commit(parts[1], cwd=cwd)
    return cur_ver if cur_ver != prev_ver else ""


def get_commit_identities(sha, cwd=ROOT_DIR):
    """Returns author/committer names, emails, and ISO-8601 dates for a commit."""
    res = run_git(
        ["log", "-1", "--format=%an%x1f%ae%x1f%aI%x1f%cn%x1f%ce%x1f%cI", sha],
        check=True,
        cwd=cwd,
    )
    parts = res.stdout.rstrip("\r\n").split("\x1f")
    if len(parts) < 6:
        return {
            "author_name": AUTHOR_ENV["GIT_AUTHOR_NAME"],
            "author_email": AUTHOR_ENV["GIT_AUTHOR_EMAIL"],
            "author_date": "",
            "committer_name": AUTHOR_ENV["GIT_COMMITTER_NAME"],
            "committer_email": AUTHOR_ENV["GIT_COMMITTER_EMAIL"],
            "committer_date": "",
        }
    return {
        "author_name": parts[0] or AUTHOR_ENV["GIT_AUTHOR_NAME"],
        "author_email": parts[1] or AUTHOR_ENV["GIT_AUTHOR_EMAIL"],
        "author_date": parts[2],
        "committer_name": parts[3] or AUTHOR_ENV["GIT_COMMITTER_NAME"],
        "committer_email": parts[4] or AUTHOR_ENV["GIT_COMMITTER_EMAIL"],
        "committer_date": parts[5],
    }


def amend_head_if_release_missing_prompt(
    push=False, remote="origin", branch="main", cwd=ROOT_DIR, notes_path=None
):
    """
    Auto-amends HEAD with the canonical subject, User Prompt, and Changes from ReleaseNotes.kt
    ONLY when HEAD bumped `versionName` in app/build.gradle.kts AND its commit message does
    not yet contain `User Prompt:`.
    """
    orig_sha = run_git(["rev-parse", "HEAD"], check=True, cwd=cwd).stdout.strip()
    bumped_ver = detect_release_version_bump("HEAD", cwd=cwd)
    if not bumped_ver:
        return {
            "amended": False,
            "reason": "HEAD did not bump versionName in app/build.gradle.kts (non-release commit)",
            "orig_sha": orig_sha,
            "new_sha": orig_sha,
            "pushed": False,
        }

    if commit_has_user_prompt("HEAD", cwd=cwd):
        return {
            "amended": False,
            "reason": f"HEAD for v{bumped_ver} already contains User Prompt:",
            "version": bumped_ver,
            "orig_sha": orig_sha,
            "new_sha": orig_sha,
            "pushed": False,
        }

    meta = extract_release_metadata(bumped_ver, notes_path=notes_path, cwd=cwd)
    if not meta.get("found") or not meta.get("user_prompt"):
        return {
            "amended": False,
            "reason": f"No userPrompt found in ReleaseNotes.kt for v{bumped_ver}",
            "version": bumped_ver,
            "orig_sha": orig_sha,
            "new_sha": orig_sha,
            "pushed": False,
        }

    # Ensure local branch points to HEAD so git bundle / refs stay aligned
    run_git(["checkout", "-B", branch, "HEAD"], check=True, cwd=cwd)

    ident = get_commit_identities("HEAD", cwd=cwd)
    amend_env = {
        "GIT_AUTHOR_NAME": ident["author_name"],
        "GIT_AUTHOR_EMAIL": ident["author_email"],
        "GIT_COMMITTER_NAME": AUTHOR_ENV["GIT_COMMITTER_NAME"],
        "GIT_COMMITTER_EMAIL": AUTHOR_ENV["GIT_COMMITTER_EMAIL"],
    }
    if ident["author_date"]:
        amend_env["GIT_AUTHOR_DATE"] = ident["author_date"]

    commit_msg = format_release_commit_message(meta)
    with tempfile.NamedTemporaryFile("w", encoding="utf-8", delete=False) as tf:
        tf.write(commit_msg)
        msg_path = tf.name

    try:
        run_git(["commit", "--amend", "-F", msg_path], env=amend_env, check=True, cwd=cwd)
    finally:
        try:
            os.remove(msg_path)
        except OSError:
            pass

    new_sha = run_git(["rev-parse", "HEAD"], check=True, cwd=cwd).stdout.strip()
    diff_check = run_git(["diff", "--quiet", orig_sha, new_sha], check=False, cwd=cwd)
    if diff_check.returncode != 0:
        raise RuntimeError(f"Safety abort: amended tree {new_sha} differs from original {orig_sha}")

    if push:
        run_git(
            [
                "push",
                f"--force-with-lease=refs/heads/{branch}:{orig_sha}",
                remote,
                f"refs/heads/{branch}:refs/heads/{branch}",
            ],
            check=True,
            cwd=cwd,
        )

    return {
        "amended": True,
        "version": bumped_ver,
        "tag_name": meta["tag_name"],
        "orig_sha": orig_sha,
        "new_sha": new_sha,
        "pushed": push,
    }


def backfill_missing_prompt_commits(
    since_tag="v26.0", push=False, remote="origin", branch="main", cwd=ROOT_DIR, notes_path=None
):
    """
    Deterministically replays commits on `branch` after `since_tag` via `git commit-tree`
    to populate missing `User Prompt:` and `Changes:` bodies on release commits using
    ReleaseNotes.kt at HEAD, while leaving non-release commits and all file trees identical.
    """
    orig_head = run_git(["rev-parse", "HEAD"], check=True, cwd=cwd).stdout.strip()
    run_git(["checkout", "-B", branch, "HEAD"], check=True, cwd=cwd)

    base_sha = ""
    if since_tag:
        tag_res = run_git(["rev-list", "-n", "1", since_tag], check=False, cwd=cwd)
        if tag_res.returncode == 0 and tag_res.stdout.strip():
            candidate = tag_res.stdout.strip()
            anc = run_git(["merge-base", "--is-ancestor", candidate, "HEAD"], check=False, cwd=cwd)
            if anc.returncode == 0:
                base_sha = candidate

    rev_range = f"{base_sha}..HEAD" if base_sha else "HEAD"
    rev_res = run_git(["rev-list", "--reverse", "--first-parent", rev_range], check=True, cwd=cwd)
    commits = [line.strip() for line in rev_res.stdout.splitlines() if line.strip()]

    # Map commit SHA -> list of tags currently pointing at it
    tags_by_sha = {}
    all_tags = [t.strip() for t in run_git(["tag", "-l"], check=False, cwd=cwd).stdout.splitlines() if t.strip()]
    for t in all_tags:
        t_sha = run_git(["rev-list", "-n", "1", t], check=False, cwd=cwd)
        if t_sha.returncode == 0 and t_sha.stdout.strip():
            tags_by_sha.setdefault(t_sha.stdout.strip(), []).append(t)

    # Identify release commits missing `User Prompt:`
    rewrite_messages = {}
    rewrite_versions = {}
    seen_versions = set()
    for sha in commits:
        ver = detect_release_version_bump(sha, cwd=cwd)
        if not ver:
            # Fallback: check if an existing v<ver> release tag points directly to this commit
            for t in tags_by_sha.get(sha, []):
                m = re.match(r"^v(\d+\.\d+(?:\.\d+)?)$", t)
                if m and m.group(1) not in seen_versions:
                    ver = m.group(1)
                    break
        if not ver:
            continue
        seen_versions.add(ver)
        if commit_has_user_prompt(sha, cwd=cwd):
            continue
        meta = extract_release_metadata(ver, notes_path=notes_path, cwd=cwd)
        if not meta.get("found") or not meta.get("user_prompt"):
            continue
        rewrite_messages[sha] = format_release_commit_message(meta)
        rewrite_versions[sha] = ver

    if not rewrite_messages:
        return {
            "backfilled": False,
            "reason": "All release commits in range already contain User Prompt:",
            "since_tag": since_tag,
            "orig_head": orig_head,
            "new_head": orig_head,
            "rewritten_versions": [],
            "moved_tags": [],
            "pushed": False,
        }

    first_idx = next(i for i, sha in enumerate(commits) if sha in rewrite_messages)
    sha_map = {}

    for old_sha in commits[first_idx:]:
        tree_sha = run_git(["rev-parse", f"{old_sha}^{{tree}}"], check=True, cwd=cwd).stdout.strip()
        parents_line = run_git(["rev-list", "--parents", "-n", "1", old_sha], check=True, cwd=cwd).stdout.strip()
        old_parents = parents_line.split()[1:]
        new_parents = [sha_map.get(p, p) for p in old_parents]

        ident = get_commit_identities(old_sha, cwd=cwd)
        is_rewritten = old_sha in rewrite_messages
        msg = rewrite_messages[old_sha] if is_rewritten else get_commit_message(old_sha, cwd=cwd)

        env = os.environ.copy()
        env.update(
            {
                "GIT_AUTHOR_NAME": ident["author_name"],
                "GIT_AUTHOR_EMAIL": ident["author_email"],
                "GIT_COMMITTER_NAME": AUTHOR_ENV["GIT_COMMITTER_NAME"] if is_rewritten else ident["committer_name"],
                "GIT_COMMITTER_EMAIL": AUTHOR_ENV["GIT_COMMITTER_EMAIL"] if is_rewritten else ident["committer_email"],
            }
        )
        if ident["author_date"]:
            env["GIT_AUTHOR_DATE"] = ident["author_date"]
        if ident["committer_date"]:
            env["GIT_COMMITTER_DATE"] = ident["committer_date"]

        cmd = ["git", "-c", f"safe.directory={cwd}", "commit-tree", tree_sha]
        for p in new_parents:
            cmd.extend(["-p", p])

        res = subprocess.run(cmd, cwd=cwd, env=env, input=msg, capture_output=True, text=True, check=True)
        sha_map[old_sha] = res.stdout.strip()

    new_head = sha_map[orig_head]
    diff_check = run_git(["diff", "--quiet", orig_head, new_head], check=False, cwd=cwd)
    if diff_check.returncode != 0:
        raise RuntimeError(f"Safety abort: backfilled tree {new_head} differs from original {orig_head}")

    run_git(["reset", "--hard", new_head], check=True, cwd=cwd)

    # Move all existing tags pointing to rewritten commits (and ensure rewritten releases are tagged)
    moved_tags = []
    tags_to_update = {}
    for old_sha, new_sha in sha_map.items():
        for t in tags_by_sha.get(old_sha, []):
            tags_to_update[t] = (new_sha, old_sha)
        if old_sha in rewrite_versions:
            rel_tag = f"v{rewrite_versions[old_sha]}"
            tags_to_update.setdefault(rel_tag, (new_sha, old_sha))

    for tag_name, (target_new_sha, target_old_sha) in sorted(tags_to_update.items()):
        m = re.match(r"^v(\d+\.\d+(?:\.\d+)?)$", tag_name)
        tag_msg = ""
        if m:
            meta = extract_release_metadata(m.group(1), notes_path=notes_path, cwd=cwd)
            if meta.get("found") and meta.get("user_prompt"):
                tag_msg = f"Release {meta['subject']}\n\n{meta['notes_markdown']}\n"
        if not tag_msg:
            existing_msg = run_git(["tag", "-l", "--format=%(contents)", tag_name], check=False, cwd=cwd).stdout
            tag_msg = existing_msg.strip() or f"Release {tag_name}"

        ident = get_commit_identities(target_new_sha, cwd=cwd)
        tag_env = {
            "GIT_COMMITTER_NAME": AUTHOR_ENV["GIT_COMMITTER_NAME"],
            "GIT_COMMITTER_EMAIL": AUTHOR_ENV["GIT_COMMITTER_EMAIL"],
        }
        if ident["committer_date"]:
            tag_env["GIT_COMMITTER_DATE"] = ident["committer_date"]

        with tempfile.NamedTemporaryFile("w", encoding="utf-8", delete=False) as tf:
            tf.write(tag_msg)
            tag_msg_path = tf.name
        try:
            run_git(
                ["tag", "-f", "-a", tag_name, target_new_sha, "-F", tag_msg_path],
                env=tag_env,
                check=True,
                cwd=cwd,
            )
        finally:
            try:
                os.remove(tag_msg_path)
            except OSError:
                pass
        moved_tags.append(tag_name)

    if push:
        run_git(
            [
                "push",
                f"--force-with-lease=refs/heads/{branch}:{orig_head}",
                remote,
                f"refs/heads/{branch}:refs/heads/{branch}",
            ],
            check=True,
            cwd=cwd,
        )
        if moved_tags:
            run_git(
                ["push", "--force", remote] + [f"refs/tags/{t}" for t in moved_tags],
                check=True,
                cwd=cwd,
            )

    return {
        "backfilled": True,
        "since_tag": since_tag,
        "orig_head": orig_head,
        "new_head": new_head,
        "rewritten_count": len(rewrite_messages),
        "rewritten_versions": [rewrite_versions[s] for s in commits if s in rewrite_versions],
        "moved_tags": moved_tags,
        "pushed": push,
    }


def load_env_token():
    """Loads GITHUB_TOKEN from standard environment variables or a local gitignored .env file."""
    token = os.environ.get("GITHUB_TOKEN", "").strip()
    if token and not token.startswith("ghp_your_"):
        return token

    env_path = os.path.join(ROOT_DIR, ".env")
    if os.path.exists(env_path):
        with open(env_path, "r", encoding="utf-8") as f:
            for line in f:
                line = line.strip()
                if not line or line.startswith("#"):
                    continue
                if line.startswith("GITHUB_TOKEN="):
                    val = line.split("=", 1)[1].strip().strip('"').strip("'")
                    if val and not val.startswith("ghp_your_"):
                        return val

    return ""


def ensure_git_repo_initialized():
    """Ensures Git safe.directory is configured and restores .git from origin if missing."""
    git_dir = os.path.join(ROOT_DIR, ".git")
    subprocess.run(
        ["git", "config", "--global", "--add", "safe.directory", ROOT_DIR],
        cwd=ROOT_DIR,
        capture_output=True,
    )
    head_check = run_git(["rev-parse", "--verify", "HEAD"], check=False)
    if not os.path.exists(git_dir) or head_check.returncode != 0:
        run_git(["init"], check=False)
        run_git(["remote", "remove", "origin"], check=False)
        run_git(["remote", "add", "origin", GITHUB_REMOTE_URL], check=False)
        fetch_res = run_git(["fetch", "--tags", "origin", "main"], check=False)
        if fetch_res.returncode == 0:
            run_git(["reset", "--mixed", "origin/main"], check=False)
            run_git(["branch", "-M", "main"], check=False)


def cleanup_stray_portal_temp_files():
    """Removes any leftover temporary zip artifacts (e.g., ziXXXXXX) from download_portal/."""
    if not os.path.isdir(PORTAL_DIR):
        return
    temp_zip_pattern = re.compile(r"^zi[A-Za-z0-9]{6}$")
    for fname in os.listdir(PORTAL_DIR):
        if temp_zip_pattern.match(fname):
            fpath = os.path.join(PORTAL_DIR, fname)
            if os.path.isfile(fpath):
                try:
                    os.remove(fpath)
                except Exception:
                    pass


def ensure_all_release_commits_tagged():
    """
    Scans commits on HEAD whose subject contains `v<version>` (e.g. `v1.0.0`, `v25.0`)
    and ensures an annotated tag `v<version>` exists pointing to that commit.
    """
    log_res = run_git(["log", "HEAD", "--first-parent", "--format=%H%x1f%s"], check=False)
    tagged = []
    for line in log_res.stdout.splitlines():
        if "\x1f" not in line:
            continue
        sha, subject = line.strip().split("\x1f", 1)
        m = re.search(r"\b(v\d+\.\d+(?:\.\d+)?)\b", subject.strip())
        if not m:
            continue
        tag_name = m.group(1)
        existing_sha = run_git(["rev-list", "-n", "1", tag_name], check=False)
        if existing_sha.returncode != 0 or existing_sha.stdout.strip() != sha:
            run_git(
                ["tag", "-f", "-a", tag_name, sha, "-m", f"Release {subject.strip()}"],
                env=AUTHOR_ENV,
                check=False,
            )
        tagged.append((tag_name, sha[:7]))
    return tagged


def export_git_commits_json(read_only=False):
    """Exports commits and tags on HEAD/main to download_portal/git_commits.json."""
    os.makedirs(PORTAL_DIR, exist_ok=True)
    if not read_only:
        ensure_git_repo_initialized()
        cleanup_stray_portal_temp_files()
        ensure_all_release_commits_tagged()

    tags_res = run_git(["tag", "-l"], check=False)
    tag_map = {}
    for t in tags_res.stdout.splitlines():
        t = t.strip()
        if not t:
            continue
        sha_res = run_git(["rev-list", "-n", "1", t], check=False)
        if sha_res.returncode == 0 and sha_res.stdout.strip():
            tag_map[sha_res.stdout.strip()] = t

    ref = "main" if run_git(["rev-parse", "--verify", "main"], check=False).returncode == 0 else "HEAD"
    log_res = run_git(
        ["log", ref, "--first-parent", "--format=%H%x1f%h%x1f%an%x1f%ad%x1f%s%x1f%b%x1e", "--date=short"],
        check=False,
    )
    commits = []
    for entry in log_res.stdout.split("\x1e"):
        entry = entry.strip()
        if not entry:
            continue
        parts = entry.split("\x1f")
        if len(parts) < 6:
            continue
        sha, short_sha, author, date_str, subject, body = parts[:6]
        commits.append(
            {
                "sha": sha.strip(),
                "short_sha": short_sha.strip(),
                "author": author.strip(),
                "date": date_str.strip(),
                "subject": subject.strip(),
                "body": body.strip(),
                "tag": tag_map.get(sha.strip(), ""),
            }
        )

    out_path = os.path.join(PORTAL_DIR, "git_commits.json")
    with open(out_path, "w", encoding="utf-8") as f:
        json.dump(commits, f, indent=2)
    return commits


def build_release_artifacts(staging_dir, tag_name):
    """Atomically packages versioned APK, compatibility APK, Git bundle, and source zips."""
    os.makedirs(staging_dir, exist_ok=True)
    built_apk = os.path.join(ROOT_DIR, "app", "build", "outputs", "apk", "debug", "app-debug.apk")
    if os.path.exists(built_apk) and os.path.getsize(built_apk) > 0:
        shutil.copyfile(built_apk, os.path.join(staging_dir, f"ZnepLinkCleaner-{tag_name}.apk"))
        shutil.copyfile(built_apk, os.path.join(staging_dir, "ZnepLinkCleaner.apk"))

    head_ok = run_git(["rev-parse", "--verify", "HEAD"], check=False).returncode == 0
    if head_ok:
        bundle_path = os.path.join(staging_dir, "ZnepLinkCleaner.bundle")
        run_git(["bundle", "create", bundle_path, "--all"], check=False)

        src_zip_path = os.path.join(staging_dir, f"ZnepLinkCleaner-{tag_name}-source.zip")
        run_git(["archive", "--format=zip", f"--output={src_zip_path}", "HEAD"], check=False)

        git_zip_path = os.path.join(staging_dir, "ZnepLinkCleaner-git.zip")
        subprocess.run(
            ["zip", "-rq", git_zip_path, ".git", "-x", ".git/last_pushed_head"],
            cwd=ROOT_DIR,
            capture_output=True,
        )


def github_api_request(method, url, token, data=None, content_type="application/json"):
    headers = {
        "Authorization": f"Bearer {token}",
        "Accept": "application/vnd.github+json",
        "X-GitHub-Api-Version": "2022-11-28",
        "User-Agent": "ZnepLinkCleaner-Sync/3.0",
    }
    body_bytes = None
    if data is not None:
        if isinstance(data, (bytes, bytearray)):
            body_bytes = data
        else:
            body_bytes = json.dumps(data).encode("utf-8")
        headers["Content-Type"] = content_type

    req = urllib.request.Request(url, data=body_bytes, headers=headers, method=method)
    try:
        with urllib.request.urlopen(req, timeout=60) as resp:
            raw = resp.read().decode("utf-8", errors="ignore")
            return resp.status, (json.loads(raw) if raw.strip().startswith(("{", "[")) else raw)
    except urllib.error.HTTPError as e:
        raw = e.read().decode("utf-8", errors="ignore")
        try:
            parsed = json.loads(raw)
        except Exception:
            parsed = raw
        return e.code, parsed
    except Exception as e:
        return 0, str(e)


def sync_github_release_assets(token, commits):
    """Creates or updates the GitHub Release for the latest tag and uploads versioned assets."""
    if not commits:
        return False, "No commits found"

    latest = next((c for c in commits if c.get("tag")), commits[0])
    tag_name = latest.get("tag") or f"v{get_current_version_name()}"
    meta = extract_release_metadata(tag_name.lstrip("v"))
    release_title = meta["subject"]
    release_body = meta["notes_markdown"]

    rel_url = f"https://api.github.com/repos/{GITHUB_REPO}/releases/tags/{tag_name}"
    status, rel_data = github_api_request("GET", rel_url, token)

    if status == 404 or not isinstance(rel_data, dict) or "id" not in rel_data:
        create_url = f"https://api.github.com/repos/{GITHUB_REPO}/releases"
        status, rel_data = github_api_request(
            "POST",
            create_url,
            token,
            {
                "tag_name": tag_name,
                "target_commitish": "main",
                "name": release_title,
                "body": release_body,
                "draft": False,
                "prerelease": False,
                "make_latest": "true",
            },
        )
        if status not in (200, 201) or not isinstance(rel_data, dict) or "id" not in rel_data:
            return False, f"Failed to create GitHub Release for {tag_name} (HTTP {status}): {rel_data}"

    release_id = rel_data["id"]
    existing_assets = {
        a["name"]: a for a in rel_data.get("assets", []) if isinstance(a, dict) and "name" in a
    }

    assets_to_upload = [
        (f"ZnepLinkCleaner-{tag_name}.apk", "application/vnd.android.package-archive"),
        ("ZnepLinkCleaner.apk", "application/vnd.android.package-archive"),
        ("ZnepLinkCleaner.bundle", "application/octet-stream"),
        ("ZnepLinkCleaner-git.zip", "application/zip"),
        (f"ZnepLinkCleaner-{tag_name}-source.zip", "application/zip"),
    ]

    uploaded_names = []
    with tempfile.TemporaryDirectory(prefix="zlc_release_assets_") as staging_dir:
        build_release_artifacts(staging_dir, tag_name)
        for fname, mime_type in assets_to_upload:
            fpath = os.path.join(staging_dir, fname)
            if not os.path.exists(fpath) or os.path.getsize(fpath) == 0:
                continue
            fsize = os.path.getsize(fpath)
            if fname in existing_assets and existing_assets[fname].get("size") == fsize:
                uploaded_names.append(f"{fname} (up-to-date)")
                continue

            if fname in existing_assets and "id" in existing_assets[fname]:
                del_url = f"https://api.github.com/repos/{GITHUB_REPO}/releases/assets/{existing_assets[fname]['id']}"
                github_api_request("DELETE", del_url, token)

            upload_url = (
                f"https://uploads.github.com/repos/{GITHUB_REPO}/releases/{release_id}/assets?"
                + urllib.parse.urlencode({"name": fname})
            )
            with open(fpath, "rb") as f:
                file_bytes = f.read()
            up_status, _ = github_api_request("POST", upload_url, token, data=file_bytes, content_type=mime_type)
            if up_status in (200, 201):
                uploaded_names.append(fname)

    return True, f"Release {tag_name} synced with assets: {', '.join(uploaded_names)}"


def push_if_token_available(force_push=False, upload_local_assets=False):
    """
    Optional local-workstation push helper: pushes `main` and annotated tags when
    `GITHUB_TOKEN` is available in the local environment or `.env`. GitHub Actions
    handles Pages deployment and Release asset builds automatically on push.
    """
    lock_file = open("/tmp/zlc_github_sync.lock", "w")
    try:
        fcntl.flock(lock_file, fcntl.LOCK_EX | fcntl.LOCK_NB)
    except BlockingIOError:
        lock_file.close()
        return True, "Sync already in progress"

    try:
        commits = export_git_commits_json()
        token = load_env_token()
        if not token:
            return False, (
                "GITHUB_TOKEN not set in environment or .env. "
                "Push via AI Studio's built-in GitHub button to trigger GitHub Actions automatically."
            )

        auth_url = f"https://x-access-token:{token}@github.com/{GITHUB_REPO}.git"
        push_args = ["push", auth_url, "main:main"] + (["--force"] if force_push else [])
        push_branch = run_git(push_args, check=False)
        if push_branch.returncode != 0:
            err = push_branch.stderr.strip().replace(token, "***")
            if "workflow" in err.lower():
                return False, (
                    "Push rejected because token lacks 'Workflows: Read & Write' permission for "
                    ".github/workflows/. Grant workflow scope once or push via AI Studio's GitHub UI."
                )
            return False, err

        push_tags = run_git(["push", auth_url, "--tags"], check=False)
        if push_tags.returncode != 0:
            return False, push_tags.stderr.strip().replace(token, "***")

        if upload_local_assets:
            rel_ok, rel_msg = sync_github_release_assets(token, commits)
            return rel_ok, f"Pushed main + tags; {rel_msg}"

        head_res = run_git(["rev-parse", "main"], check=False)
        return (
            True,
            f"Pushed {head_res.stdout.strip()[:8]} + tags (GitHub Actions will deploy Pages & Releases)",
        )
    finally:
        try:
            fcntl.flock(lock_file, fcntl.LOCK_UN)
        except Exception:
            pass
        lock_file.close()


def main():
    parser = argparse.ArgumentParser(description="ZnepLinkCleaner release metadata & GitHub sync helper")
    parser.add_argument(
        "--extract-release-meta",
        action="store_true",
        help="Print current release metadata JSON extracted from app/build.gradle.kts and ReleaseNotes.kt",
    )
    parser.add_argument(
        "--notes-out",
        default="",
        help="Optional output path to write Markdown release notes when using --extract-release-meta",
    )
    parser.add_argument(
        "--amend-release-commit",
        action="store_true",
        help="Amend HEAD with User Prompt & Changes from ReleaseNotes.kt if HEAD bumped versionName and lacks User Prompt",
    )
    parser.add_argument(
        "--backfill-prompt-commits",
        action="store_true",
        help="Deterministically replay release commits after --since-tag missing User Prompt and move their tags",
    )
    parser.add_argument(
        "--since-tag",
        default="v26.0",
        help="Base tag boundary for --backfill-prompt-commits (default: v26.0)",
    )
    parser.add_argument(
        "--push",
        action="store_true",
        help="Push amended/backfilled commits (using --force-with-lease) and moved tags to --remote",
    )
    parser.add_argument(
        "--remote",
        default="origin",
        help="Git remote name for --push (default: origin)",
    )
    parser.add_argument(
        "--branch",
        default="main",
        help="Target branch name for --amend-release-commit / --backfill-prompt-commits (default: main)",
    )
    parser.add_argument(
        "--export-commits-only",
        action="store_true",
        help="Regenerate download_portal/git_commits.json without pushing to GitHub",
    )
    parser.add_argument(
        "--upload-local-assets",
        action="store_true",
        help="Also upload locally built APK/bundle/zip release assets via REST API",
    )
    parser.add_argument(
        "--force",
        action="store_true",
        help="Force-push main when running optional local push",
    )
    args = parser.parse_args()

    if args.extract_release_meta:
        meta = extract_release_metadata()
        if args.notes_out:
            with open(args.notes_out, "w", encoding="utf-8") as f:
                f.write(meta["notes_markdown"] + "\n")
        print(json.dumps(meta, indent=2))
        return 0

    if args.amend_release_commit:
        result = amend_head_if_release_missing_prompt(
            push=args.push,
            remote=args.remote,
            branch=args.branch,
        )
        print(json.dumps(result, indent=2))
        return 0

    if args.backfill_prompt_commits:
        result = backfill_missing_prompt_commits(
            since_tag=args.since_tag,
            push=args.push,
            remote=args.remote,
            branch=args.branch,
        )
        print(json.dumps(result, indent=2))
        return 0

    if args.export_commits_only:
        commits = export_git_commits_json(read_only=True)
        print(f"Exported {len(commits)} commits to {PORTAL_DIR}/git_commits.json")
        return 0

    commits = export_git_commits_json()
    print(f"Exported {len(commits)} commits to {PORTAL_DIR}/git_commits.json")
    ok, msg = push_if_token_available(
        force_push=args.force,
        upload_local_assets=args.upload_local_assets,
    )
    print(f"GitHub Sync Status: {ok} ({msg})")
    return 0 if ok else 1


if __name__ == "__main__":
    sys.exit(main())
