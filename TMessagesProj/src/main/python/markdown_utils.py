"""Markdown parsing for plugins (``markdown_utils.parse_markdown``).

Port of the exteraGram ``markdown_utils`` module: a single-pass stack parser
with nesting and ``\\`` escaping. The contract plugins rely on::

    parsed = parse_markdown(text)
    params.message = parsed.text
    for entity in parsed.entities:
        params.entities.add(entity.to_tlrpc_object())

``ParsedMessage.entities`` holds :class:`RawEntity` objects, NOT ready-made
TLRPC objects: materialisation is deferred to ``to_tlrpc_object()`` so that
``parse_markdown`` stays usable off the JVM (host tests).

Offsets and lengths are UTF-16 code units, matching Telegram's MessageEntity.

Dialect: ``*bold*`` (also ``**bold**``), ``_italic_``, ``__underline__``,
``~strike~`` (also ``~~strike~~``), ``||spoiler||``, ``` `code` ```,
```` ```lang\\ncode``` ````, ``[text](url)``, ``[emoji](document_id)`` and
``![emoji](tg://emoji?id=...)`` custom emoji. Unclosed markers raise
ValueError.
"""

import re
from collections.abc import Mapping
from dataclasses import dataclass
from typing import Any, List, Optional, Tuple

from extera_utils.text_formatting import HTML, RawEntity, TLEntityType, _entities_map

__all__ = [
    "ParsedMessage",
    "RawEntity",
    "TLEntityType",
    "TLRPC_ENTITIES_MAP",
    "count_chars_until",
    "to_utf16_len",
    "parse_markdown",
    "parse_html",
    "ParsedText",
    "MarkdownEntity",
]


@dataclass
class ParsedMessage:
    """Final message text plus a tuple of RawEntity objects."""
    text: str
    entities: Tuple[RawEntity, ...]

    def __iter__(self):
        return iter((self.text, self.entities))

    def __str__(self) -> str:
        return self.text


ParsedText = ParsedMessage
MarkdownEntity = RawEntity


class _LazyEntitiesMap(Mapping):
    def __getitem__(self, key):
        return _entities_map()[key]

    def __iter__(self):
        return iter(_entities_map())

    def __len__(self) -> int:
        return len(TLEntityType)

    def __repr__(self) -> str:
        return "TLRPC_ENTITIES_MAP(lazy)"


TLRPC_ENTITIES_MAP = _LazyEntitiesMap()


def count_chars_until(string: str, stop_chars: str, start_index: int = 0) -> int:
    """Number of characters in *string* from *start_index* until any of *stop_chars*."""
    for index, char in enumerate(string[start_index:], start=start_index):
        if char in stop_chars:
            return index - start_index
    return len(string) - start_index


def to_utf16_len(s: str) -> int:
    return len(s.encode('utf-16-le')) // 2


_STACKABLE_ENTITIES = {
    '*': TLEntityType.BOLD,
    '**': TLEntityType.BOLD,
    '_': TLEntityType.ITALIC,
    '__': TLEntityType.UNDERLINE,
    '~': TLEntityType.STRIKETHROUGH,
    '~~': TLEntityType.STRIKETHROUGH,
    '||': TLEntityType.SPOILER,
}

_EMOJI_URL_PREFIX = "tg://emoji?id="

_STOP_CHARS = '*_~`[]|!\\'

_TRAILING_WHITESPACE = (' ', '\r', '\n')


def _trimmed_length(piece: str) -> int:
    length = len(piece)
    for i in reversed(range(len(piece))):
        if piece[i] not in _TRAILING_WHITESPACE:
            break
        length -= 1
    return length


def _custom_emoji_id(target: str) -> Optional[int]:
    candidate = target[len(_EMOJI_URL_PREFIX):] if target.startswith(_EMOJI_URL_PREFIX) else target
    return int(candidate) if candidate.isdigit() else None


def parse_markdown(markdown: Any = None, *, text: Any = None) -> ParsedMessage:
    """Parse Telegram-flavoured Markdown into plain text plus entities.

    :raises ValueError: on unclosed markers or code fences.
    """
    if markdown is None:
        markdown = text
    markdown = "" if markdown is None else str(markdown)
    markdown = markdown.replace("\r\n", "\n").strip()
    message = ""
    message_len = 0
    python_entities: List[RawEntity] = []
    offset = 0
    stack = []

    def flush_text_to_message(text_to_flush: str):
        nonlocal message, message_len
        message += text_to_flush
        message_len += len(text_to_flush)

    while offset < len(markdown):
        n = count_chars_until(markdown, _STOP_CHARS, offset)
        flush_text_to_message(markdown[offset: offset + n])
        offset += n

        if offset == len(markdown):
            break

        marker_char = markdown[offset]
        offset += 1
        next_char_in_markdown = markdown[offset] if offset < len(markdown) else ''

        if marker_char == '\\':
            if next_char_in_markdown:
                flush_text_to_message(next_char_in_markdown)
                offset += 1
            else:
                flush_text_to_message(marker_char)
            continue

        bang = False
        if marker_char == '!' and next_char_in_markdown == '[':
            bang = True
            marker_char = '['
            offset += 1

        if marker_char == '[':
            link_opening = "![" if bang else "["
            link_text_start_in_message = message_len
            link_text = ""
            markdown_offset_at_link_text_start = offset

            while offset < len(markdown) and markdown[offset] != ']':
                if markdown[offset] == '\\' and offset + 1 < len(markdown):
                    link_text += markdown[offset + 1]
                    offset += 2
                else:
                    link_text += markdown[offset]
                    offset += 1

            if offset >= len(markdown) or markdown[offset] != ']' or \
                    offset + 1 >= len(markdown) or markdown[offset + 1] != '(':
                flush_text_to_message(link_opening)
                offset = markdown_offset_at_link_text_start
                continue

            offset += 2
            url_or_doc_id = ""
            markdown_offset_at_url_start = offset
            while offset < len(markdown) and markdown[offset] != ')':
                if markdown[offset] == '\\' and offset + 1 < len(markdown):
                    url_or_doc_id += markdown[offset + 1]
                    offset += 2
                else:
                    url_or_doc_id += markdown[offset]
                    offset += 1

            if offset >= len(markdown) or markdown[offset] != ')':
                flush_text_to_message(link_opening + link_text + "](")
                offset = markdown_offset_at_url_start
                continue

            offset += 1

            flush_text_to_message(link_text)
            link_text_len = len(link_text)
            document_id = _custom_emoji_id(url_or_doc_id)

            if document_id is not None and link_text_len > 0:
                python_entities.append(RawEntity(type=TLEntityType.CUSTOM_EMOJI,
                                                 offset=link_text_start_in_message,
                                                 length=link_text_len,
                                                 document_id=document_id))
            elif link_text_len > 0:
                python_entities.append(RawEntity(type=TLEntityType.TEXT_LINK,
                                                 offset=link_text_start_in_message,
                                                 length=link_text_len,
                                                 url=url_or_doc_id))
            continue

        if marker_char == '`':
            start_offset = offset - 1
            fence_len = 1
            while offset < len(markdown) and markdown[offset] == '`':
                fence_len += 1
                offset += 1

            token = '`' * fence_len
            language = None

            if fence_len >= 3:
                lang_match = re.match(r'([^\s`]+)', markdown[offset:])
                if lang_match and not markdown.startswith('`', offset + len(lang_match.group(1))):
                    language = lang_match.group(1)
                    offset += len(language)
                if offset < len(markdown) and markdown[offset] == '\n':
                    offset += 1

            pos_close = markdown.find(token, offset)
            if pos_close == -1:
                raise ValueError(f"Unclosed {token} opened near offset {start_offset}!")

            code_piece = markdown[offset: pos_close]
            code_start_in_message = message_len
            flush_text_to_message(code_piece)

            trimmed_len = _trimmed_length(code_piece)
            if trimmed_len > 0:
                entity_type = TLEntityType.PRE if fence_len >= 3 else TLEntityType.CODE
                python_entities.append(RawEntity(type=entity_type,
                                                 offset=code_start_in_message,
                                                 length=trimmed_len,
                                                 language=language))

            offset = pos_close + len(token)
            continue

        current_marker_string = marker_char
        if marker_char == '_' and next_char_in_markdown == '_':
            current_marker_string = '__'
            offset += 1
        elif marker_char == '|' and next_char_in_markdown == '|':
            current_marker_string = '||'
            offset += 1
        elif marker_char in ('*', '~') and next_char_in_markdown == marker_char \
                and not (stack and stack[-1][0] == marker_char):
            current_marker_string = marker_char * 2
            offset += 1

        if current_marker_string in _STACKABLE_ENTITIES:
            if current_marker_string == '_' and re.search(r'@\w+$', message):
                flush_text_to_message(current_marker_string)
                continue

            if stack and stack[-1][0] == current_marker_string:
                _, entity_start_in_message = stack.pop()
                length_real = _trimmed_length(message[entity_start_in_message:message_len])
                if length_real > 0:
                    python_entities.append(RawEntity(type=_STACKABLE_ENTITIES[current_marker_string],
                                                     offset=entity_start_in_message,
                                                     length=length_real))
            else:
                stack.append((current_marker_string, message_len))
        else:
            flush_text_to_message(current_marker_string)

    if stack:
        open_markers_info = ", ".join(
            f"'{marker_str}' at message offset {start_pos}" for marker_str, start_pos in stack)
        raise ValueError(f"Found unclosed markdown elements: {open_markers_info}")

    python_entities.sort(key=lambda x: (x.offset, -x.length))

    final_entities = tuple(
        RawEntity(
            type=entity.type,
            offset=to_utf16_len(message[:entity.offset]),
            length=to_utf16_len(message[entity.offset: entity.offset + entity.length]),
            language=entity.language,
            url=entity.url,
            document_id=entity.document_id,
        )
        for entity in python_entities
    )

    return ParsedMessage(text=message, entities=final_entities)


def parse_html(html: Any = None, *, text: Any = None) -> ParsedMessage:
    """HTML counterpart of :func:`parse_markdown`, same result shape."""
    if html is None:
        html = text
    result = HTML.parse("" if html is None else str(html))
    return ParsedMessage(text=result["message"], entities=tuple(result["entities"]))
