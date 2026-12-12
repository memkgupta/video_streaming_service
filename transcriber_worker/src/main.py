import json
import logging
import sys
import shutil
import pika
import os
import tempfile
import time
from src.config import settings
from src.models.job import TranscriptionJob
from src.models.transcript import TranscriptionCompletedEvent
from src.utils.AudioExtractor import AudioExtractor
from src.transcription import whisper_service
from src.utils.transcript_generator import TranscriptEventFactory
from src.utils import caption_generator
from src.storage.s3_service import S3Service
from src.producer.producer import TranscriptProducer
import httpx
import asyncio
from pathlib import Path

# Configure logging to stdout
logging.basicConfig(
    level=logging.INFO,
    format="%(asctime)s [%(levelname)s] %(name)s - %(message)s",
    handlers=[logging.StreamHandler(sys.stdout)]
)
logger = logging.getLogger("transcriber_worker")

logger.info("Starting Transcriber Worker...")

# Establish a connection to RabbitMQ
logger.info(f"Connecting to RabbitMQ at {settings.queue_server}:{settings.queue_port}...")
connection = pika.BlockingConnection(
    pika.ConnectionParameters(
        host=settings.queue_server,
        port=int(settings.queue_port)
    )
)
logger.info("Connection established with RabbitMQ")

channel = connection.channel()
channel.queue_declare(queue=settings.queue_job_name, durable=True)

logger.info("Initializing WhisperService (loading model)...")
whisper = whisper_service.WhisperService()
logger.info("WhisperService initialized successfully.")

logger.info("Initializing S3Service...")
s3_service = S3Service()
logger.info("S3Service initialized successfully.")

logger.info("Initializing TranscriptProducer...")
producer = TranscriptProducer()
logger.info("TranscriptProducer initialized successfully.")
bucket = settings.bucket_name

# A finalize message can arrive before the last chunk transcript is visible in
# S3 when more than one consumer replica is running.
FINALIZE_WAIT_TIMEOUT_SECONDS = 300
FINALIZE_POLL_INTERVAL_SECONDS = 5

# Bounded redelivery for chunk jobs so a poison message cannot loop forever.
MAX_JOB_RETRIES = 3

CAPTION_CONTENT_TYPES = {
    "srt": "application/x-subrip",
    "vtt": "text/vtt",
    "m3u8": "application/vnd.apple.mpegurl",
}


async def download_audio_chunk(url: str, output_path: str) -> Path:
    output = Path(output_path)
    output.parent.mkdir(parents=True, exist_ok=True)

    async with httpx.AsyncClient() as client:
        async with client.stream("GET", url) as response:
            response.raise_for_status()
            with open(output, "wb") as f:
                async for chunk in response.aiter_bytes(chunk_size=8192):
                    f.write(chunk)

    return output


def caption_keys(asset_id: str) -> tuple[str, str, str]:
    """Deterministic S3 keys shared with the VOD worker and master playlist."""
    prefix = f"transcoded/{asset_id}/subtitles/en/"
    return (
        prefix + "captions.srt",
        prefix + "captions.vtt",
        prefix + "captions.m3u8",
    )


async def wait_for_chunk_transcripts(asset_id: str, total_chunks: int) -> list[str]:
    """Poll S3 until every expected chunk transcript exists.

    A chunk that failed permanently after retries must not block captions
    forever, so the wait is bounded and whatever is available is used.
    """
    deadline = time.monotonic() + FINALIZE_WAIT_TIMEOUT_SECONDS

    while True:
        keys = s3_service.list_chunk_transcript_keys(bucket, asset_id)

        if total_chunks <= 0 or len(keys) >= total_chunks:
            return keys

        if time.monotonic() >= deadline:
            logger.warning(
                "[%s] Timed out waiting for chunk transcripts: expected=%d available=%d. "
                "Building captions from the available chunks.",
                asset_id, total_chunks, len(keys)
            )
            return keys

        logger.info(
            "[%s] Waiting for chunk transcripts: expected=%d available=%d",
            asset_id, total_chunks, len(keys)
        )
        await asyncio.sleep(FINALIZE_POLL_INTERVAL_SECONDS)


async def upload_caption_bundle(
        job: TranscriptionJob,
        srt: str,
        vtt: str,
        playlist: str
) -> None:
    targets = [
        (job.srt_upload_url, srt, CAPTION_CONTENT_TYPES["srt"]),
        (job.vtt_upload_url, vtt, CAPTION_CONTENT_TYPES["vtt"]),
        (job.playlist_upload_url, playlist, CAPTION_CONTENT_TYPES["m3u8"]),
    ]

    missing = [name for name, (url, _, _) in zip(
        ("srtUploadUrl", "vttUploadUrl", "playlistUploadUrl"), targets
    ) if not url]
    if missing:
        raise ValueError(f"Finalize job is missing presigned upload URLs: {missing}")

    # follow_redirects handles a bucket endpoint that redirects HTTP to HTTPS.
    async with httpx.AsyncClient(timeout=60.0, follow_redirects=True) as client:
        for url, content, content_type in targets:
            response = await client.put(
                url,
                content=content.encode("utf-8"),
                headers={"Content-Type": content_type},
            )
            response.raise_for_status()


async def finalize_captions(job: TranscriptionJob) -> None:
    logger.info(
        "[%s] Finalizing captions. media_id=%s total_chunks=%d",
        job.asset_id, job.media_id, job.total_chunks
    )

    chunk_keys = await wait_for_chunk_transcripts(job.asset_id, job.total_chunks)
    if not chunk_keys:
        logger.warning("[%s] No chunk transcripts found; no captions will be produced.", job.asset_id)
        return

    chunks = [s3_service.read_json(bucket, key) for key in chunk_keys]
    cues = caption_generator.build_cues(chunks)

    if not cues:
        logger.warning("[%s] Transcript contains no speech; no captions will be produced.", job.asset_id)
        return

    language = caption_generator.detect_language(chunks)
    duration = max(cue["end"] for cue in cues)

    srt = caption_generator.to_srt(cues)
    vtt = caption_generator.to_webvtt(cues)
    playlist = caption_generator.to_hls_playlist(duration)

    await upload_caption_bundle(job, srt, vtt, playlist)

    srt_key, vtt_key, playlist_key = caption_keys(job.asset_id)
    producer.publish_completed(
        TranscriptionCompletedEvent(
            asset_id=job.asset_id,
            media_id=job.media_id,
            srt_key=srt_key,
            vtt_key=vtt_key,
            playlist_key=playlist_key,
            language=language,
            duration=round(duration, 3),
        )
    )

    logger.info(
        "[%s] Caption bundle uploaded. cues=%d language=%s duration=%.3fs",
        job.asset_id, len(cues), language, duration
    )


async def process_job(job: TranscriptionJob):
    asset_id = job.asset_id
    temp_dir = None

    try:
        if job.finalize_job:
            await finalize_captions(job)
            return

        logger.info(
            f"Received job - JobID: {job.asset_id}, VideoID: {job.media_id}, "
            f"ChunkNumber: {job.chunk_number} , chunk_url :{job.chunk_url}"
        )

        if not job.chunk_url:
            raise ValueError(f"Chunk job {job.chunk_number} is missing chunkUrl")

        temp_dir = tempfile.mkdtemp()
        # Create local temp directory
        filename = Path(job.asset_id, f"{job.chunk_number}").name        # 0_30_000.mp3
        audio_path = Path(temp_dir) / filename                           # /tmp/abc123/0_30_000.mp3

        await download_audio_chunk(url=job.chunk_url, output_path=str(audio_path))

        # 2. Transcribe using Whisper
        logger.info(f"[{job.asset_id}] Running Whisper transcription...")
        segments, language = whisper.transcribe(audio_path=str(audio_path))
        logger.info(
            f"[{job.asset_id}] Whisper transcription completed. "
            f"Generated {len(segments)} segments (language={language})."
        )

        # 4. Create transcript event
        logger.info(f"[{job.asset_id}] Creating transcript event...")
        transcript = TranscriptEventFactory.create(job, segments, language=language)

        # Save this chunk's transcript JSON to S3 for consolidation later
        chunk_key = f"transcripts/{job.asset_id}/chunk_{job.chunk_number}.json"
        chunk_data = {
            "transcript": transcript.transcript,
            "language": language,
            "segments": [
                {
                    "start": round(segment.start + job.start_time, 3),
                    "end": round(segment.end + job.start_time, 3),
                    "text": segment.text.strip()
                }
                for segment in segments
            ]
        }
        s3_service.upload_json(bucket, chunk_key, chunk_data)

        # 5. Publish transcript event to Kafka
        logger.info(f"[{job.asset_id}] Publishing transcript event to Kafka...")
        producer.publish(transcript)

        logger.info(f"[{job.asset_id}] Chunk processed successfully.")

    finally:
        if temp_dir:
            try:
                shutil.rmtree(temp_dir)
                logger.info(f"[{asset_id}] Cleaned up temp directory: {temp_dir}")
            except Exception as e:
                logger.warning(f"[{asset_id}] Failed to clean up temp directory {temp_dir}: {e}")


def requeue_with_retry(ch, method, properties, body, headers, retry_count) -> bool:
    """Republish a failed message with an incremented retry header.

    Returns True when the message was requeued, False when the retry budget is
    exhausted and the message should be dropped.
    """
    if retry_count >= MAX_JOB_RETRIES:
        logger.error(
            "Dropping message after %d retries. delivery_tag=%s",
            retry_count, method.delivery_tag
        )
        return False

    headers["x-retry-count"] = retry_count + 1

    try:
        ch.basic_publish(
            exchange=method.exchange,
            routing_key=method.routing_key,
            body=body,
            properties=pika.BasicProperties(
                headers=headers,
                delivery_mode=2,
                content_type=properties.content_type if properties else None,
            ),
        )
        logger.warning(
            "Message republished for retry %d/%d.", retry_count + 1, MAX_JOB_RETRIES
        )
        return True
    except Exception:
        logger.exception("Failed to republish message for retry; dropping it.")
        return False


def process_message(ch, method, properties, body):
    asset_id = "unknown"
    headers = dict(properties.headers or {}) if properties else {}
    retry_count = int(headers.get("x-retry-count", 0) or 0)

    try:
        job_dict = json.loads(body.decode("utf-8"))
        job = TranscriptionJob.model_validate(job_dict)
        asset_id = job.asset_id

        logger.info(
            f"[{asset_id}] Received job. media_id={job.media_id}, "
            f"chunk={job.chunk_number}, finalize={job.finalize_job}"
        )

        asyncio.run(process_job(job))                       # bridge sync → async

        ch.basic_ack(delivery_tag=method.delivery_tag)
        logger.info(f"[{asset_id}] Message acknowledged.")

    except Exception:
        logger.exception(f"[{asset_id}] Job failed")

        if requeue_with_retry(ch, method, properties, body, headers, retry_count):
            ch.basic_ack(delivery_tag=method.delivery_tag)
        else:
            # Reject without requeue so a poison message cannot spin forever.
            ch.basic_nack(delivery_tag=method.delivery_tag, requeue=False)
            logger.warning(f"[{asset_id}] Message rejected (no requeue).")


channel.basic_qos(prefetch_count=1)
channel.basic_consume(
    queue=settings.queue_job_name,
    on_message_callback=process_message,
    auto_ack=False
)

logger.info(f"Waiting for jobs on queue '{settings.queue_job_name}'...")
channel.start_consuming()
