import json
import os
import re
import subprocess
import sys


TRAILER_RE = re.compile(
    r"^(?:signed-off-by|co-authored-by|reviewed-by|tested-by|acked-by|reported-by|suggested-by|change-id)\s*:",
    re.IGNORECASE,
)
CHERRY_PICK_RE = re.compile(r"^\(cherry picked from commit [0-9a-f]+\)$", re.IGNORECASE)
NOTES_HEADER_RE = re.compile(r"^(?:release[- ]?notes|notes|changelog)\s*:\s*(.*)$", re.IGNORECASE)
RELEASE_DIRECTIVE_RE = re.compile(r"^release\s*:\s*(\S+)\s*$", re.IGNORECASE)
TITLE_DIRECTIVE_RE = re.compile(r"^title\s*:\s*(.+?)\s*$", re.IGNORECASE)
SKIP_NOTES_RE = re.compile(r"\[skip notes\]", re.IGNORECASE)
SKIP_PUBLISH_RE = re.compile(r"\[skip publish\]", re.IGNORECASE)


def run_cmd(args):
    result = subprocess.run(args, capture_output=True, text=True)
    if result.returncode != 0:
        return ""
    return result.stdout


def read_app_version(gradle_properties="gradle.properties"):
    if not os.path.isfile(gradle_properties):
        return ""
    with open(gradle_properties, encoding="utf-8") as handle:
        for line in handle:
            stripped = line.strip()
            if stripped.startswith("APP_VERSION_NAME="):
                return stripped.split("=", 1)[1].strip()
    return ""


def normalize_release_tag(raw_tag, app_version):
    value = (raw_tag or "").strip()
    if not value:
        return ""
    if value.lower() in ("auto", "true", "yes"):
        return f"v{app_version}" if app_version else ""
    if re.match(r"^\d+\.\d+", value):
        return f"v{value}"
    return value


def strip_trailing_trailers(lines):
    trimmed = list(lines)
    while trimmed and not trimmed[-1].strip():
        trimmed.pop()
    while trimmed:
        last = trimmed[-1].strip()
        if not last:
            trimmed.pop()
            continue
        if TRAILER_RE.match(last) or CHERRY_PICK_RE.match(last):
            trimmed.pop()
            continue
        break
    return trimmed


def clean_notes_text(text):
    cleaned = SKIP_PUBLISH_RE.sub("", SKIP_NOTES_RE.sub("", text))
    lines = [line.rstrip() for line in cleaned.splitlines()]
    while lines and not lines[0].strip():
        lines.pop(0)
    while lines and not lines[-1].strip():
        lines.pop()
    return "\n".join(lines)


def parse_commit_message(raw_message, app_version=""):
    normalized = (raw_message or "").replace("\r\n", "\n").replace("\r", "\n")
    all_lines = normalized.split("\n")
    subject = all_lines[0].strip() if all_lines else ""
    body_lines = all_lines[1:]
    while body_lines and not body_lines[0].strip():
        body_lines.pop(0)

    skip_notes = bool(SKIP_NOTES_RE.search(normalized))
    release_tag = ""
    custom_title = ""
    filtered_body = []

    for line in body_lines:
        stripped = line.strip()
        release_match = RELEASE_DIRECTIVE_RE.match(stripped)
        if release_match and not release_tag:
            release_tag = normalize_release_tag(release_match.group(1), app_version)
            continue
        title_match = TITLE_DIRECTIVE_RE.match(stripped)
        if title_match and not custom_title:
            custom_title = title_match.group(1).strip()
            continue
        filtered_body.append(line)

    filtered_body = strip_trailing_trailers(filtered_body)

    if skip_notes:
        notes = ""
    else:
        marker_idx = -1
        marker_inline = ""
        for idx, line in enumerate(filtered_body):
            match = NOTES_HEADER_RE.match(line.strip())
            if match:
                marker_idx = idx
                marker_inline = match.group(1).strip()
                break
        if marker_idx >= 0:
            note_lines = []
            if marker_inline:
                note_lines.append(marker_inline)
            note_lines.extend(filtered_body[marker_idx + 1 :])
            notes = clean_notes_text("\n".join(note_lines))
        else:
            notes = clean_notes_text("\n".join(filtered_body))

    return {
        "subject": clean_notes_text(subject),
        "notes": notes,
        "release_tag": release_tag,
        "title": custom_title,
    }


def list_releases():
    raw = run_cmd(
        [
            "gh",
            "release",
            "list",
            "--limit",
            "100",
            "--json",
            "tagName,isPrerelease,publishedAt,createdAt",
        ]
    )
    if not raw.strip():
        return []
    try:
        return json.loads(raw)
    except Exception:
        return []


def find_previous_tag(releases, current_tag, is_prerelease):
    candidates = []
    for item in releases:
        tag = item.get("tagName") or ""
        if not tag or tag == current_tag:
            continue
        if not is_prerelease and item.get("isPrerelease"):
            continue
        ts = item.get("publishedAt") or item.get("createdAt") or ""
        candidates.append((ts, tag))
    candidates.sort(key=lambda pair: pair[0], reverse=True)
    return candidates[0][1] if candidates else ""


def fetch_compare_commits(repo, prev_tag, head_sha):
    if not prev_tag or not repo or not head_sha:
        return []
    raw = run_cmd(["gh", "api", f"repos/{repo}/compare/{prev_tag}...{head_sha}"])
    if not raw.strip():
        return []
    try:
        data = json.loads(raw)
    except Exception:
        return []
    if data.get("status") not in ("ahead", "diverged"):
        return []
    commits = []
    for entry in data.get("commits") or []:
        sha = (entry.get("sha") or "").strip()
        msg = ((entry.get("commit") or {}).get("message") or "").strip()
        subject = msg.splitlines()[0].strip() if msg else ""
        if subject:
            commits.append({"sha": sha, "subject": clean_notes_text(subject)})
    return commits


def read_event_commits(event_path):
    if not event_path or not os.path.isfile(event_path):
        return []
    try:
        with open(event_path, encoding="utf-8") as handle:
            payload = json.load(handle)
    except Exception:
        return []
    commits = []
    for entry in payload.get("commits") or []:
        sha = (entry.get("id") or "").strip()
        msg = (entry.get("message") or "").strip()
        subject = msg.splitlines()[0].strip() if msg else ""
        if subject:
            commits.append({"sha": sha, "subject": clean_notes_text(subject)})
    return commits


def format_commit_line(entry, repo, server_url):
    sha = entry.get("sha") or ""
    subject = entry.get("subject") or ""
    if sha and repo:
        short = sha[:7]
        return f"- [`{short}`]({server_url}/{repo}/commit/{sha}) {subject}"
    return f"- {subject}"


def format_github_body(notes, commits, repo, server_url, prev_tag, target_ref, short_sha):
    parts = []
    if notes:
        parts.append(notes)

    commit_lines = [format_commit_line(item, repo, server_url) for item in commits if item.get("subject")]
    if commit_lines:
        block = "\n".join(commit_lines)
        if notes:
            parts.append(f"### Commits\n{block}")
        else:
            parts.append(block)
    elif not notes:
        parts.append(f"CI build `{short_sha}`")

    if prev_tag and repo and target_ref:
        parts.append(f"[Full Changelog]({server_url}/{repo}/compare/{prev_tag}...{target_ref})")

    return "\n\n".join(parts) + "\n"


def write_kv(path, pairs):
    if not path:
        return
    with open(path, "a", encoding="utf-8") as handle:
        for key, value in pairs.items():
            if "\n" in value:
                delim = "EOF_RELEASE_NOTES_VALUE"
                handle.write(f"{key}<<{delim}\n{value}\n{delim}\n")
            else:
                handle.write(f"{key}={value}\n")


def main():
    head_sha = (os.environ.get("GITHUB_SHA") or run_cmd(["git", "rev-parse", "HEAD"]).strip()).strip()
    short_sha = head_sha[:7]
    repo = (os.environ.get("GITHUB_REPOSITORY") or "").strip()
    server_url = (os.environ.get("GITHUB_SERVER_URL") or "https://github.com").rstrip("/")
    runner_temp = os.environ.get("RUNNER_TEMP") or "/tmp"
    app_version = read_app_version()

    raw_commit_msg = run_cmd(["git", "log", "-1", "--format=%B", "HEAD"])
    if not raw_commit_msg.strip():
        raw_commit_msg = os.environ.get("COMMIT_MESSAGE") or ""

    parsed = parse_commit_message(raw_commit_msg, app_version)

    input_tag = normalize_release_tag(os.environ.get("INPUT_RELEASE_TAG") or "", app_version)
    input_title = (os.environ.get("INPUT_TITLE") or "").strip()
    input_notes = clean_notes_text(os.environ.get("INPUT_NOTES") or "")

    explicit_tag = input_tag or parsed["release_tag"]
    is_prerelease = not bool(explicit_tag)
    release_tag = explicit_tag if explicit_tag else f"ci-{short_sha}"

    custom_title = input_title or parsed["title"]
    if custom_title:
        release_title = custom_title
    elif is_prerelease:
        release_title = f"exteraless CI {short_sha}"
    else:
        release_title = f"exteraless {release_tag}"

    notes = input_notes if input_notes else parsed["notes"]

    releases = list_releases()
    prev_tag = find_previous_tag(releases, release_tag, is_prerelease)
    commits = fetch_compare_commits(repo, prev_tag, head_sha)
    if not commits:
        commits = read_event_commits(os.environ.get("GITHUB_EVENT_PATH") or "")
    if not commits and parsed["subject"]:
        commits = [{"sha": head_sha, "subject": parsed["subject"]}]

    target_ref = release_tag if not is_prerelease else short_sha
    github_body = format_github_body(notes, commits, repo, server_url, prev_tag, target_ref, short_sha)

    commits_file = os.path.join(runner_temp, "ci-commits.txt")
    notes_file = os.path.join(runner_temp, "ci-release-notes.txt")
    body_file = os.path.join(runner_temp, "ci-github-body.md")

    with open(commits_file, "w", encoding="utf-8") as handle:
        for item in commits:
            if item.get("subject"):
                handle.write(item["subject"] + "\n")

    with open(notes_file, "w", encoding="utf-8") as handle:
        if notes:
            handle.write(notes + "\n")

    with open(body_file, "w", encoding="utf-8") as handle:
        handle.write(github_body)

    env_updates = {
        "CI_COMMITS_FILE": commits_file,
        "CI_RELEASE_NOTES_FILE": notes_file,
        "CI_GITHUB_BODY_FILE": body_file,
        "CI_RELEASE_TAG": release_tag,
        "CI_RELEASE_TITLE": release_title,
        "CI_IS_PRERELEASE": "true" if is_prerelease else "false",
        "CI_PREV_TAG": prev_tag,
    }
    write_kv(os.environ.get("GITHUB_ENV") or "", env_updates)
    write_kv(os.environ.get("GITHUB_OUTPUT") or "", env_updates)

    print(f"tag={release_tag} prerelease={is_prerelease} prev={prev_tag or '-'} commits={len(commits)} notes_len={len(notes)}")


if __name__ == "__main__":
    sys.exit(main() or 0)
