import asyncio
import glob
import json
import os
import re

from pyrogram import Client

APK_GLOB = "TMessagesProj/build/outputs/apk/release/*.apk"
CAPTION_LIMIT = 1024
TITLE = "New CI Build!"


def commits():
    commits_file = os.environ.get("CI_COMMITS_FILE")
    if commits_file and os.path.isfile(commits_file):
        try:
            with open(commits_file, encoding="utf-8") as handle:
                lines = [line.strip() for line in handle if line.strip()]
            if lines:
                return lines
        except Exception:
            pass
    try:
        with open(os.environ["GITHUB_EVENT_PATH"], encoding="utf-8") as event:
            payload = json.load(event).get("commits") or []
    except Exception:
        payload = []
    out = []
    for commit in payload:
        subject = (commit.get("message") or "").strip().splitlines()
        if subject:
            out.append(subject[0])
    return out


def release_notes():
    notes_file = os.environ.get("CI_RELEASE_NOTES_FILE")
    if not notes_file or not os.path.isfile(notes_file):
        return ""
    try:
        with open(notes_file, encoding="utf-8") as handle:
            raw = handle.read().strip()
    except Exception:
        return ""
    if not raw:
        return ""
    raw = raw.replace("\r\n", "\n").replace("\r", "\n")
    raw = re.sub(r"(?m)^\s{0,3}#{1,6}\s*(.+)$", r"**\1**", raw)
    raw = re.sub(r"(?m)^\s{0,3}[*-]\s+", "• ", raw)
    return raw.strip()


def head_subject():
    lines = (os.environ.get("COMMIT_MESSAGE") or "").strip().splitlines()
    return lines[0] if lines else "без описания"


def quote(entries, skipped):
    if not entries:
        return None
    body = [f">• {entry}" for entry in entries]
    if skipped:
        body.insert(0, f">…and {skipped} more")
    body[0] = "**" + body[0]
    body[-1] = body[-1] + "||"
    return "\n".join(body)


def trim_notes(text, limit):
    if len(text) <= limit:
        return text
    if limit <= 1:
        return text[: max(0, limit)]
    cut = text[: limit - 1].rstrip()
    nl = cut.rfind("\n")
    if nl >= limit // 2:
        cut = cut[:nl].rstrip()
    return cut + "…"


def header_title():
    is_prerelease = (os.environ.get("CI_IS_PRERELEASE") or "true").lower() != "false"
    custom = (os.environ.get("CI_RELEASE_TITLE") or "").strip()
    if not is_prerelease and custom:
        return custom
    return TITLE


def caption():
    sha = (os.environ.get("COMMIT_SHA") or "")[:9]
    link = (os.environ.get("CI_RELEASE_URL") or "").strip() or (os.environ.get("RUN_URL") or "").strip()
    tail = f"`{sha}`\n{link}" if link else f"`{sha}`"
    header = f"**{header_title()}**"
    notes = release_notes()
    entries = commits() or [head_subject()]

    if notes:
        skipped = 0
        while True:
            parts = [header, notes]
            block = quote(entries, skipped)
            if block:
                parts.append(block)
            parts.append(tail)
            text = "\n\n".join(parts)
            if len(text) <= CAPTION_LIMIT:
                return text
            if entries:
                entries = entries[1:]
                skipped += 1
            else:
                break
        budget = CAPTION_LIMIT - len(header) - len(tail) - 4
        trimmed = trim_notes(notes, budget)
        parts = [header]
        if trimmed:
            parts.append(trimmed)
        parts.append(tail)
        return "\n\n".join(parts)[:CAPTION_LIMIT]

    skipped = 0
    while True:
        parts = [header]
        block = quote(entries, skipped)
        if block:
            parts.append(block)
        parts.append(tail)
        text = "\n\n".join(parts)
        if len(text) <= CAPTION_LIMIT or not entries:
            return text[:CAPTION_LIMIT]
        entries = entries[1:]
        skipped += 1


async def main() -> None:
    apks = sorted(glob.glob(APK_GLOB), key=os.path.getmtime)
    if not apks:
        raise SystemExit(f"APK не найден: {APK_GLOB}")
    apk = apks[-1]
    print(f"{os.path.basename(apk)} — {os.path.getsize(apk) / 1024 / 1024:.1f} МБ")

    async with Client(
        "ci",
        api_id=int(os.environ["TG_API_ID"]),
        api_hash=os.environ["TG_API_HASH"],
        bot_token=os.environ["TG_BOT_TOKEN"],
        in_memory=True,
        no_updates=True,
    ) as app:
        message = await app.send_document(
            chat(),
            apk,
            caption=caption(),
            file_name=os.path.basename(apk),
            force_document=True,
        )
        print("отправлено, id =", message.id)


def chat():
    raw = os.environ["TG_CHAT_ID"].strip()
    try:
        return int(raw)
    except ValueError:
        return raw


if __name__ == "__main__":
    asyncio.run(main())
