from pydantic import BaseModel, ConfigDict
from pydantic.alias_generators import to_camel


class TranscriptionJob(BaseModel):
    model_config = ConfigDict(
        alias_generator=to_camel,
        populate_by_name=True,
    )
    asset_id: str
    media_id: str
    org_id: str
    chunk_number: int

    # Chunk jobs only
    chunk_url: str | None = None
    start_time: float = 0.0
    end_time: float = 0.0

    # Finalize jobs only
    finalize_job: bool = False
    total_chunks: int = 0
    srt_upload_url: str | None = None
    vtt_upload_url: str | None = None
    playlist_upload_url: str | None = None
