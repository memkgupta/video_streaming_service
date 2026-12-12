"""Build SRT, WebVTT and HLS subtitle playlists from chunk transcripts.

The transcriber writes one ``transcripts/{assetId}/chunk_N.json`` document per
audio chunk. Those chunks overlap slightly because Whisper may emit a segment
that crosses a chunk boundary, and a retried chunk can produce a duplicate.
This module normalises all of that into a single ordered cue list.
"""

from __future__ import annotations

import math
from collections import Counter
from typing import Iterable

MAX_CUE_DURATION_SECONDS = 7.0
MAX_CUE_CHARS = 84
MIN_CUE_DURATION_SECONDS = 0.05


def _normalise_text(text: str | None) -> str:
    return " ".join((text or "").split())


def _as_float(value, default: float = 0.0) -> float:
    try:
        number = float(value)
    except (TypeError, ValueError):
        return default
    if math.isnan(number) or math.isinf(number):
        return default
    return number


def build_cues(chunks: Iterable[dict]) -> list[dict]:
    """Flatten chunk transcripts into sorted, de-duplicated, non-overlapping cues.

    Each returned cue is ``{"start": float, "end": float, "text": str}`` where
    start/end are absolute seconds from the beginning of the video.
    """

    raw: list[dict] = []

    for chunk in chunks:
        for segment in chunk.get("segments") or []:
            text = _normalise_text(segment.get("text"))
            if not text:
                continue

            start = max(0.0, _as_float(segment.get("start")))
            end = max(0.0, _as_float(segment.get("end")))
            if end - start < MIN_CUE_DURATION_SECONDS:
                end = start + MIN_CUE_DURATION_SECONDS

            raw.append({"start": start, "end": end, "text": text})

    raw.sort(key=lambda cue: (cue["start"], cue["end"]))

    cues: list[dict] = []
    seen: set[tuple[float, float, str]] = set()
    last_end = 0.0

    for cue in raw:
        start = cue["start"]
        end = cue["end"]
        text = cue["text"]

        # Clamp an overlap caused by a segment crossing the chunk boundary.
        if start < last_end:
            start = last_end

        if end - start < MIN_CUE_DURATION_SECONDS:
            continue

        key = (round(start, 3), round(end, 3), text.casefold())
        if key in seen:
            continue

        # Retried chunks can repeat the trailing cue of the previous chunk.
        if cues and cues[-1]["text"].casefold() == text.casefold() and start <= last_end + 0.001:
            continue

        seen.add(key)
        cue = {
            "start": round(start, 3),
            "end": round(end, 3),
            "text": text,
        }
        cues.append(cue)
        last_end = cue["end"]

    return _split_long_cues(cues)


def _split_long_cues(cues: list[dict]) -> list[dict]:
    """Split cues that are too long to read in one screenful."""

    result: list[dict] = []

    for cue in cues:
        duration = cue["end"] - cue["start"]
        words = cue["text"].split()

        if (
            duration <= MAX_CUE_DURATION_SECONDS
            and len(cue["text"]) <= MAX_CUE_CHARS
        ) or len(words) < 2:
            result.append(cue)
            continue

        pieces = max(
            1,
            math.ceil(duration / MAX_CUE_DURATION_SECONDS),
            math.ceil(len(cue["text"]) / MAX_CUE_CHARS),
        )
        pieces = min(pieces, len(words))

        groups: list[list[str]] = []
        base, extra = divmod(len(words), pieces)
        cursor = 0
        for index in range(pieces):
            size = base + (1 if index < extra else 0)
            if size == 0:
                continue
            groups.append(words[cursor:cursor + size])
            cursor += size

        if len(groups) <= 1:
            result.append(cue)
            continue

        weights = [max(1, len(" ".join(group))) for group in groups]
        total_weight = sum(weights)
        cursor_time = cue["start"]

        for index, group in enumerate(groups):
            if index == len(groups) - 1:
                end = cue["end"]
            else:
                end = cursor_time + duration * (weights[index] / total_weight)

            if end - cursor_time >= MIN_CUE_DURATION_SECONDS:
                result.append({
                    "start": round(cursor_time, 3),
                    "end": round(end, 3),
                    "text": " ".join(group),
                })
            cursor_time = end

    return result


def _format_timestamp(seconds: float, millisecond_separator: str) -> str:
    total_milliseconds = max(0, int(round(seconds * 1000)))
    hours, remainder = divmod(total_milliseconds, 3_600_000)
    minutes, remainder = divmod(remainder, 60_000)
    whole_seconds, milliseconds = divmod(remainder, 1000)
    return (
        f"{hours:02d}:{minutes:02d}:{whole_seconds:02d}"
        f"{millisecond_separator}{milliseconds:03d}"
    )


def _escape_webvtt(text: str) -> str:
    # Neutralise the cue separator before escaping the markup characters.
    return (
        text.replace("-->", "->")
        .replace("&", "&amp;")
        .replace("<", "&lt;")
        .replace(">", "&gt;")
    )


def to_srt(cues: Iterable[dict]) -> str:
    """Render cues as SubRip (``HH:MM:SS,mmm``)."""

    blocks: list[str] = []
    for index, cue in enumerate(cues, start=1):
        blocks.append(
            f"{index}\n"
            f"{_format_timestamp(cue['start'], ',')} --> "
            f"{_format_timestamp(cue['end'], ',')}\n"
            f"{cue['text']}"
        )
    return "\n\n".join(blocks) + ("\n" if blocks else "")


def to_webvtt(cues: Iterable[dict]) -> str:
    """Render cues as WebVTT (``HH:MM:SS.mmm``) with an HLS timestamp map."""

    header = (
        "WEBVTT\n"
        "X-TIMESTAMP-MAP=MPEGTS:0,LOCAL:00:00:00.000"
    )

    blocks: list[str] = []
    for cue in cues:
        blocks.append(
            f"{_format_timestamp(cue['start'], '.')} --> "
            f"{_format_timestamp(cue['end'], '.')}\n"
            f"{_escape_webvtt(cue['text'])}"
        )

    if not blocks:
        return header + "\n"

    return header + "\n\n" + "\n\n".join(blocks) + "\n"


def to_hls_playlist(duration: float, vtt_filename: str = "captions.vtt") -> str:
    """Render a one-segment HLS subtitle media playlist.

    A single segment keeps every output key known before transcription runs,
    which is what allows the VOD worker to issue presigned PUT URLs up front.
    """

    duration = max(0.001, _as_float(duration))
    target_duration = max(1, math.ceil(duration))

    return (
        "#EXTM3U\n"
        "#EXT-X-VERSION:3\n"
        f"#EXT-X-TARGETDURATION:{target_duration}\n"
        "#EXT-X-MEDIA-SEQUENCE:0\n"
        "#EXT-X-PLAYLIST-TYPE:VOD\n"
        f"#EXTINF:{duration:.3f},\n"
        f"{vtt_filename}\n"
        "#EXT-X-ENDLIST\n"
    )


def detect_language(chunks: Iterable[dict]) -> str:
    """Return the most common language reported by Whisper, defaulting to ``en``."""

    counts = Counter(
        chunk.get("language")
        for chunk in chunks
        if chunk.get("language")
    )
    if not counts:
        return "en"
    return counts.most_common(1)[0][0]
