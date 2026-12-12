from pydantic import BaseModel
from typing import List, Optional


class TranscriptSegment(BaseModel):
    start: float
    end: float
    text: str

class TranscriptEvent(BaseModel):
    asset_id: str
    media_id: str
    org_id: str
    chunk_number: int
    start_time: float
    end_time: float
    transcript: str
    language: str = "unknown"


class TranscriptionCompletedEvent(BaseModel):
    """Published once the SRT/WebVTT/HLS caption bundle is in S3.

    Keys are relative S3 object keys; asset-onboarding turns them into CDN
    URLs using its own configuration.
    """

    asset_id: str
    media_id: str
    srt_key: str
    vtt_key: str
    playlist_key: str
    language: str
    duration: float
