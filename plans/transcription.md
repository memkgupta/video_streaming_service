# Plan: Native HLS Captions/Subtitles for VOD

## 1. Target behaviour

```
Transcoder (Java)                    Transcriber (Python)                  asset-onboarding
──────────────────                   ────────────────────                  ────────────────
all audio chunks published  ───────▶  chunk jobs → chunk_N.json
                                     finalize job:
                                       merge chunks
                                       build captions.srt
                                       build captions.vtt
                                       build captions.m3u8
                                     PUT each via presigned URL
                                     publish transcription-completed ────▶ Media.captionsUrl =
                                                                            CDN + captions.m3u8
                                                                          Media.captionsSrtUrl =
                                                                            CDN + captions.srt
                                                                          finish master playlist
                                                                          already has SUBTITLES group

Player → GET /v1/watch/{mediaId}
       ← { url: master.m3u8, captionsUrl: .../captions.m3u8 }
Player → GET master.m3u8
       ← #EXT-X-MEDIA:TYPE=SUBTITLES,...
```

The master playlist always contains the subtitle group. It can do so because the caption URLs are deterministic (`.../subtitles/en/...`), even though the files are written later. This avoids regenerating the master after transcription and avoids CloudFront cache invalidation.

---

## 2. Artifacts and S3 layout

Bucket: `AWS_TRANSCODED_BUCKET` (already used by VOD and transcriber workers).

```
transcoded/{assetId}/subtitles/en/captions.srt     application/x-subrip
transcoded/{assetId}/subtitles/en/captions.vtt     text/vtt
transcoded/{assetId}/subtitles/en/captions.m3u8    application/vnd.apple.mpegurl
transcoded/{assetId}/playlists/master.m3u8         application/vnd.apple.mpegurl
```

`captions.m3u8` is a one-segment HLS subtitle media playlist:

```m3u8
#EXTM3U
#EXT-X-VERSION:3
#EXT-X-TARGETDURATION:87
#EXT-X-MEDIA-SEQUENCE:0
#EXT-X-PLAYLIST-TYPE:VOD
#EXTINF:86.420,
captions.vtt
#EXT-X-ENDLIST
```

`captions.vtt` starts with:

```vtt
WEBVTT
X-TIMESTAMP-MAP=MPEGTS:0,LOCAL:00:00:00.000

00:00:00.000 --> 00:00:02.500
Hello and welcome.
```

A single-segment playlist is valid HLS and keeps the number of S3 objects known in advance, which is what makes the presigned-URL requirement practical. Segmented VTT (6s segments) is a later optimisation and is discussed in §10.

Master playlist addition:

```m3u8
#EXT-X-MEDIA:TYPE=SUBTITLES,GROUP-ID="subs",NAME="English",LANGUAGE="en",DEFAULT=NO,AUTOSELECT=YES,FORCED=NO,URI="https://cdn.example.com/transcoded/{assetId}/subtitles/en/captions.m3u8"

#EXT-X-STREAM-INF:BANDWIDTH=800000,RESOLUTION=640x360,SUBTITLES="subs"
```

`DEFAULT=NO` prevents the player from auto-fetching the subtitle track before it exists.

> HLS natively supports WebVTT, not SRT. SRT is stored as the downloadable artifact; `captions.vtt` is the HLS rendition.

---

## 3. Message contract changes

### 3.1 `TranscriptionJob` (RabbitMQ, backend → transcriber)

File: `common-lib/src/main/java/com/vsnt/common_lib/dtos/jobs/transcription/TranscriptionJob.java`

Add:

```java
private boolean finalizeJob;
private int totalChunks;
private String srtUploadUrl;
private String vttUploadUrl;
private String playlistUploadUrl;
```

Python model: `transcriber_worker/src/models/job.py`

```python
finalize_job: bool = False
total_chunks: int = 0
srt_upload_url: str | None = None
vtt_upload_url: str | None = None
playlist_upload_url: str | None = None
```

Pydantic's `to_camel` alias generator maps these to `finalizeJob`, `totalChunks`, etc.

**Important:** these are presigned **PUT** URLs for the outputs. Do not put a presigned GET URL here — the SRT does not exist yet. Presigned GET URLs are also unsuitable for storage because they expire.

### 3.2 `TranscriptionCompletedEvent` (Kafka, transcriber → asset-onboarding)

New file:
`common-lib/src/main/java/com/vsnt/common_lib/dtos/events/transcription/TranscriptionCompletedEvent.java`

```java
@JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
public record TranscriptionCompletedEvent(
        String assetId,
        String mediaId,
        String srtKey,
        String vttKey,
        String playlistKey,
        String language,
        Double duration
) {}
```

Topic: `transcription-completed` (new). This is separate from `transcript-event`, which the AI service consumes per chunk.

The event carries **keys, not CDN URLs**. asset-onboarding builds the CDN URL from its own `CDN_RESOURCE_URL`, so the worker cannot inject an arbitrary URL.

---

## 4. Changes by component

### 4.1 VOD transcoding worker

**`vod_transcoding_worker/.../services/S3Service.java`** — add:

```java
public String generatePresignedUploadUrl(
        String bucket, String key, String contentType, long ttlMillis) {
    Date expiration = new Date(System.currentTimeMillis() + ttlMillis);
    GeneratePresignedUrlRequest request =
            new GeneratePresignedUrlRequest(bucket, key)
                    .withMethod(HttpMethod.PUT)
                    .withContentType(contentType)
                    .withExpiration(expiration);
    return new S3Config().getS3Client().generatePresignedUrl(request).toString();
}
```

**`vod_transcoding_worker/.../services/AudioChunksWatcher.java`** — count successfully published chunks:

```java
private final AtomicInteger publishedChunks = new AtomicInteger();

// after producer.publish(...) succeeds
publishedChunks.incrementAndGet();

public int getPublishedChunkCount() {
    return publishedChunks.get();
}
```

**`vod_transcoding_worker/.../App.java`** — in the success branch, after the audio watcher drains:

```java
audioChunksWatcher.stop();
audioChunksWatcher.getCompletionFuture().join();   // wait for drain + publish

String prefix = "transcoded/" + assetId + "/subtitles/en/";
long ttl = 24 * 60 * 60 * 1000L;                   // presigned URLs live 24h

transcriptionJobProducer.publish(
        TranscriptionJob.builder()
                .assetId(assetId)
                .mediaId(mediaId)
                .chunkNumber(-1)
                .finalizeJob(true)
                .totalChunks(audioChunksWatcher.getPublishedChunkCount())
                .srtUploadUrl(s3Service.generatePresignedUploadUrl(
                        transcoded_bucket_name, prefix + "captions.srt", "application/x-subrip", ttl))
                .vttUploadUrl(s3Service.generatePresignedUploadUrl(
                        transcoded_bucket_name, prefix + "captions.vtt", "text/vtt", ttl))
                .playlistUploadUrl(s3Service.generatePresignedUploadUrl(
                        transcoded_bucket_name, prefix + "captions.m3u8",
                        "application/vnd.apple.mpegurl", ttl))
                .build());
```

Ordering note: with a single consumer and `prefetch_count=1`, the finalize message is processed after all chunk messages. With multiple transcriber replicas this is not guaranteed, which is why `totalChunks` is included and the worker checks for all chunk JSONs before finalizing.

### 4.2 Transcriber worker

**`transcriber_worker/pyproject.toml`** — add `httpx` (already imported by `main.py` but undeclared).

**`transcriber_worker/src/models/transcript.py`** — add:

```python
class TranscriptionCompletedEvent(BaseModel):
    asset_id: str
    media_id: str
    srt_key: str
    vtt_key: str
    playlist_key: str
    language: str
    duration: float
```

**New `transcriber_worker/src/utils/caption_generator.py`**

Responsibilities:
- flatten and sort all `chunk_N.json` segments,
- drop retry duplicates,
- clamp overlaps,
- optionally split very long cues (e.g. > 7s or > 84 chars),
- escape/strip `<`, `&`, `>` for WebVTT,
- emit SRT (`HH:MM:SS,mmm`) and WebVTT (`HH:MM:SS.mmm`),
- emit the one-segment HLS playlist.

Suggested API:

```python
def build_cues(chunks: list[dict]) -> list[dict]: ...
def to_srt(cues: list[dict]) -> str: ...
def to_webvtt(cues: list[dict]) -> str: ...
def to_hls_playlist(duration: float, vtt_filename: str = "captions.vtt") -> str: ...
```

**`transcriber_worker/src/storage/s3_service.py`** — add a helper for reading all chunk JSONs in order:

```python
def list_chunk_transcripts(self, bucket: str, asset_id: str) -> list[dict]:
    prefix = f"transcripts/{asset_id}/chunk_"
    keys = self.list_keys_with_prefix(bucket, prefix)
    keys.sort(key=lambda k: int(k.rsplit("_", 1)[1].split(".")[0]))
    return [self.read_json(bucket, k) for k in keys]
```

**`transcriber_worker/src/producer/producer.py`** — add `publish_completed(event)` using a new env setting `KAFKA_TRANSCRIPTION_COMPLETED_TOPIC=transcription-completed`.

**`transcriber_worker/src/config.py`** — add that setting.

**`transcriber_worker/src/main.py`**

In `process_job`:

```python
if job.finalize_job:
    finalize_captions(job)
    return
```

`finalize_captions`:

1. Poll S3 until `len(chunk_keys) >= job.total_chunks`, with a bounded timeout (e.g. 5 minutes). Log a warning and continue with what exists if the timeout is reached — a failed chunk publish should not block captions forever.
2. If there are no cues, log and return (video has no speech).
3. Build cues, SRT, VTT and the playlist.
4. Upload via the presigned URLs:

```python
httpx.put(job.srt_upload_url, content=srt,
          headers={"Content-Type": "application/x-subrip"}, timeout=60).raise_for_status()
httpx.put(job.vtt_upload_url, content=vtt,
          headers={"Content-Type": "text/vtt"}, timeout=60).raise_for_status()
httpx.put(job.playlist_upload_url, content=playlist,
          headers={"Content-Type": "application/vnd.apple.mpegurl"}, timeout=60).raise_for_status()
```

5. Publish `TranscriptionCompletedEvent` with the three S3 keys, detected language and duration.
6. Only then ACK the message. If any upload fails, raise so the message is requeued. Use a bounded retry count or a DLQ to avoid an infinite requeue loop.

Also fix the two existing reliability bugs before relying on this path:
- `process_job` currently catches all exceptions and returns, so failures are ACKed (`main.py:116-119`). Re-raise.
- `process_message` uses `basic_nack(requeue=True)` indefinitely (`main.py:146`). Add a retry header or dead-letter queue.

Language detection: change `WhisperService.transcribe` to return `(segments, info.language)` and store the language in each chunk JSON. Use the most common language at finalize. If you always label captions "English"/"en", this can be skipped for v1.

### 4.3 asset-onboarding

**`entities/Media.java`** — add:

```java
private String captionsUrl;       // HLS subtitle playlist (captions.m3u8)
private String captionsSrtUrl;    // downloadable SRT
private String captionsLanguage;
```

`spring.jpa.hibernate.ddl-auto=update` adds the columns automatically in dev. For production, add a migration.

**`dtos/media/response/MediaDTO.java`** — add `captionsUrl`, `captionsSrtUrl`, `captionsLanguage`.

**`mapper/MediaMapper.java`** — map the new fields.

**New listener** `listeners/media/TranscriptionCompletedListener.java`:

```java
@Component
public class TranscriptionCompletedListener
        implements MessageListener<TranscriptionCompletedEvent> {

    public void onMessage(TranscriptionCompletedEvent event) {
        Media media = mediaService.getMedia(UUID.fromString(event.mediaId()));
        if (media == null) return;

        media.setCaptionsLanguage(event.language());
        media.setCaptionsUrl(Secrets.CDN_RESOURCE_URL + event.playlistKey());
        media.setCaptionsSrtUrl(Secrets.CDN_RESOURCE_URL + event.srtKey());
        mediaService.save(media);
    }
}
```

Idempotent by design: duplicates simply overwrite the same values. No master regeneration is needed if the master always contains the subtitle group.

**`config/kafka/consumers/KafkaConsumer.java`** — add:

```java
@KafkaListener(
    topics = "transcription-completed",
    containerFactory = "transcriptionCompletedFactory"
)
public void listenTranscriptionCompleted(TranscriptionCompletedEvent event) {
    transcriptionCompletedListener.onMessage(event);
}
```

**`config/kafka/KafkaConsumerConfig.java`** — add the corresponding factory bean with group id `transcription-completed-consumer`.

**`workers/PlaylistGeneratorWorker.java`** — include the subtitle group in the master:

```java
private String generateMasterPlaylist(Media media, List<VariantPlaylistResult> results) {
    String subtitleUrl = Secrets.CDN_RESOURCE_URL
            + "transcoded/" + media.getVideoAsset().getId()
            + "/subtitles/en/captions.m3u8";

    sb.append("#EXT-X-MEDIA:TYPE=SUBTITLES,GROUP-ID=\"subs\",")
      .append("NAME=\"English\",LANGUAGE=\"en\",DEFAULT=NO,AUTOSELECT=YES,")
      .append("FORCED=NO,URI=\"").append(subtitleUrl).append("\"\n\n");

    for (VariantPlaylistResult result : results) {
        sb.append("#EXT-X-STREAM-INF:BANDWIDTH=...")
          .append(",SUBTITLES=\"subs\"\n");
        // ...
    }
}
```

This runs at transcoding finish, before captions exist, but the URIs are deterministic. `DEFAULT=NO` keeps players from fetching the playlist until captions are ready and selected.

If you want accurate language labels from Whisper, you would instead regenerate the master in the completion listener (and deal with CloudFront cache invalidation). For v1, fixed `English`/`en` is simpler.

**Delivery responses**

In both `DefaultDeliverySecurityConfig.populateResponse` and `SignedCookieDeliverySecurityConfig.populateResponse`, add:

```java
res.put("captionsUrl", media.getCaptionsUrl());
res.put("captionsSrtUrl", media.getCaptionsSrtUrl());
```

The watch response then returns:

```json
{
  "url": "https://cdn.../playlists/master.m3u8",
  "captionsUrl": "https://cdn.../subtitles/en/captions.m3u8",
  "captionsSrtUrl": "https://cdn.../subtitles/en/captions.srt"
}
```

`GET /v1/media/{id}` returns the same caption fields through `MediaDTO`.

### 4.4 SDK and frontend

- `sdk-js-server/src/types/types.ts`: add optional `captionsUrl?: string` and `captionsSrtUrl?: string` to `Media`.
- The player does not need to add a `<track>` for HLS-native captions. hls.js/Safari discover the `EXT-X-MEDIA` group from the master and expose a text track. Use `captionsUrl` only to show/hide the CC toggle or enable the track programmatically.
- If you also want a `<track>` fallback, point it at `captions.vtt` and ensure CORS plus CloudFront signed cookies are sent (`crossorigin="use-credentials"`). For native HLS, this is optional.
- Only show the CC toggle when `captionsUrl` is non-null. Media becomes `READY` before transcription finishes, so clients should refresh media details or listen for the existing `media-updates`/SSE event when captions become available (optional: emit a `MEDIA_CAPTIONS_READY` notification from the listener).

### 4.5 Docs

Update `docs/vod-flow.md`:
- transcription sequence: add SRT/VTT/playlist upload and `transcription-completed`
- message reference: add the `transcription-completed` topic
- playback sequence: master now contains `EXT-X-MEDIA TYPE=SUBTITLES`
- code map: add `TranscriptionCompletedListener`, `caption_generator.py`

---

## 5. Presigned URLs: what exactly goes where

| URL | Direction | Where it lives | Expiry |
| --- | --- | --- | --- |
| `srtUploadUrl`, `vttUploadUrl`, `playlistUploadUrl` | backend → transcriber | `TranscriptionJob` (finalize) | 24h |
| `captions.m3u8` CDN URL | transcriber → backend | `TranscriptionCompletedEvent` as **S3 key**, backend builds CDN URL | none |
| `captions.srt` CDN URL | backend → client | `MediaDTO` / watch response | none |

Do not store presigned URLs in the database or return them from the media APIs — they expire. Publish the S3 key and let asset-onboarding construct the stable CDN URL.

Note that the transcriber still needs S3 **read** credentials for `transcripts/{assetId}/chunk_N.json`. Presigned PUT URLs remove the need for write permission, but not read permission. If you want no AWS credentials in the transcriber at all, the chunk JSONs would have to be passed through the job/event instead of S3.

Also note: the audio chunk URL in the current transcription job is a raw CDN URL (`AudioChunkEventFactory.java:53`). If the CDN is private, that download will fail without signed cookies. Consider adding a presigned GET for the audio chunk to each job as a separate fix.

---

## 6. Ordering and race conditions

1. **Finalize vs. chunk jobs.** `totalChunks` + bounded polling in the transcriber handles multiple consumers. With the current single consumer, FIFO already gives the right order.
2. **READY before captions.** Do not delay `MediaStatus.READY` for transcription. A 2-hour video can take much longer to transcribe than to transcode. Let playback start; captions appear later.
3. **Master references a not-yet-existing playlist.** Acceptable with `DEFAULT=NO`. If your player eagerly fetches all subtitle renditions, either always upload a placeholder empty playlist at transcoding time or regenerate the master after completion.
4. **Failed chunk publish.** `AudioChunksWatcher` logs and drops a chunk after retries, so `totalChunks` can be too high. Always use a timeout in the finalize poll and proceed with available chunks.
5. **Duplicate finalize messages.** Uploads overwrite the same keys and the completion event is idempotent.
6. **Live media.** Guard the master subtitle injection and completion listener to `MediaType.STATIC` / `AssetType.VIDEO` only.

---

## 7. Security and delivery

- Captions are in the same transcoded bucket as video segments and are protected by the existing CloudFront signed-cookie configuration. The watch response already sets `CloudFront-*` cookies.
- `<track>` or hls.js requests for captions must send those cookies. Configure allowed CORS origins and `Access-Control-Allow-Credentials` on the CloudFront distribution if the player is on another origin.
- HLS AES-128 encryption is applied to video segments by `FFMPEGConfigVODEncrypted`. Subtitle playlists/VTT are left unencrypted for compatibility; access control is via signed cookies. If captions must be encrypted too, add `#EXT-X-KEY` to `captions.m3u8` and have the player decrypt WebVTT — verify support in your target players first.
- Set `Content-Type` exactly as listed above. A `.vtt` served as `application/octet-stream` will be rejected by browsers.

---

## 8. Testing plan

**Python unit tests**
- SRT/VTT timestamp formatting around minute/hour boundaries.
- Duplicate cues from retried chunks are removed.
- Overlapping cues are clamped.
- Playlist `#EXT-X-TARGETDURATION` is an integer ≥ total duration.
- Empty transcript produces no files and no completion event.

**Java tests**
- `generateMasterPlaylist` includes `EXT-X-MEDIA` and `SUBTITLES="subs"` on every variant.
- `MediaMapper` maps all three caption fields.
- Completion listener is idempotent.

**Integration / E2E**
1. Upload a short video with speech.
2. Wait for `READY`; verify `GET /v1/media/{id}` has `captionsUrl = null`.
3. Wait for transcription; verify the three S3 objects exist with correct content types.
4. Verify `transcription-completed` was consumed and `GET /v1/media/{id}` now returns both URLs.
5. `GET /v1/watch/{mediaId}` returns the caption URLs.
6. Play in hls.js debug mode and Safari: confirm the subtitle rendition appears, cues align, and seek works.
7. Confirm live media has no subtitle rendition.
8. Confirm a revoked/expired signed cookie cannot fetch captions.

---

## 9. Implementation order

1. `common-lib`: extend `TranscriptionJob`, add `TranscriptionCompletedEvent`.
2. VOD worker: presigned PUT helper, chunk counter, finalize message in `App.java`.
3. Transcriber: `caption_generator.py`, finalize handler, presigned uploads, completion event, reliability fixes.
4. asset-onboarding: Media fields + DTO/mapper, completion listener, Kafka topic/factory, master playlist subtitle group, watch response fields.
5. SDK types + docs.
6. E2E validation.

---

## 10. Optional phase 2: segmented WebVTT

The single-file playlist is valid HLS and keeps presigning simple, but a very long VTT is downloaded in one go when captions are enabled. For production-scale VOD, segment the VTT into ~6s files aligned with video segments:

```
subtitles/en/captions.m3u8
subtitles/en/seg_00000.vtt
subtitles/en/seg_00001.vtt
...
```

Because the segment count is unknown before transcription, presigned PUT URLs for every segment cannot be generated up front. Options:
- Keep S3 write credentials in the transcriber (simplest), or
- Issue an S3 presigned **POST policy** scoped to the `subtitles/en/` prefix (more complex), or
- Move caption bundle generation into a service that already has write access.

FFmpeg is already installed in the transcriber image, so it can produce the segmented VTT and playlist correctly, including `X-TIMESTAMP-MAP`. Keep the SRT upload via presigned URL exactly as in phase 1.

---

## 11. Prerequisites / existing blockers

These should be fixed as part of the work, otherwise captions will be unreliable:

1. `docker-compose.yml:370` uses `context: /transcriber_worker` (absolute). Change to `./transcriber_worker`.
2. `process_job` swallows exceptions and ACKs failed chunks.
3. `basic_nack(requeue=True)` can loop forever on poison messages.
4. `httpx` is imported but not declared in `pyproject.toml`.
5. The transcriber is not started with `depends_on`/`restart`, unlike the other workers.

---

## 12. Decisions to confirm

1. **Single-file VTT playlist vs segmented VTT** — recommended single-file for v1 because it works with presigned URLs; segmented is a phase-2 optimisation.
2. **Caption label/language** — fixed `English`/`en` (simple) or detect with Whisper and regenerate the master (accurate labels, cache invalidation work).
3. **Should `READY` wait for captions?** — recommended no.
4. **API naming** — `captionsUrl` for the HLS playlist and `captionsSrtUrl` for the download. Confirm these names, or use a nested `captions: { hls, srt, language }` object.
5. **Access** — captions behind CloudFront signed cookies (same as video), or public.
