# AI Reliability and Completion Plan

**Status:** Proposed  
**Scope:** Make VOD transcription and single-video Q&A dependable and tenant-safe before expanding AI features. AI failures must not hold up video playback.

## Goals

- Make the existing transcription and Q&A flow deployable and recoverable.
- Enforce organization isolation throughout transcript indexing and retrieval.
- Return bounded, explainable answers with useful timestamp citations.
- Make moderation failures visible and prevent failed analysis from being treated as approval.
- Defer advanced and live AI features until the foundation is reliable.

## Phase 1 — Make the existing Q&A path deployable

1. Choose and configure the embedding provider. The current embedding URL is hardcoded to `host.docker.internal`, while the root Compose file does not start Ollama. Decide whether to bundle an embedding service on the Compose network or use a managed provider.
2. Configure the endpoint, model, and embedding dimensions through environment settings. Add readiness checks and a restart policy for the provider and AI service.
3. Plan a vector-store migration. Changing the embedding model or dimensions requires re-indexing existing rows; document the procedure.
4. Fail clearly when the embedding or Gemini provider is misconfigured. Avoid logging secrets or transcript content.

**Relevant files:** `ai_service/src/main/java/com/vsnt/ai_service/config/AIConfig.java`, `docker-compose.yml`.

## Phase 2 — Enforce tenant isolation

1. Establish a trusted source for each transcript's organization ownership. Derive `orgId` server-side; do not trust a client-provided value or an unverified event field.
2. Store sufficient indexing metadata: `orgId`, `mediaId`, `assetId`, chunk number, start/end time, language, and AI/model version.
3. Require tenant context on queries. Pass the gateway-injected organization ID into the query service and filter retrieval by both organization and media.
4. Re-index existing embeddings after adding ownership metadata. Rows without trusted ownership metadata must not be treated as tenant-safe.
5. Verify that the gateway overwrites or strips any client-supplied tenant header before injecting the authenticated organization ID.

**Relevant areas:** `transcriber_worker`, `ai_service/src/main/java/com/vsnt/ai_service/config/KafkaConsumer.java`, `ai_service/src/main/java/com/vsnt/ai_service/controllers/QueryController.java`, `ai_service/src/main/java/com/vsnt/ai_service/services/QueryService.java`, and the gateway API-key filter.

## Phase 3 — Make transcript indexing recoverable

1. Stop catching and swallowing indexing exceptions in the Kafka listener.
2. Configure bounded retries and a dead-letter route so provider outages do not silently lose transcript chunks.
3. Add an idempotency key—such as media, asset, chunk, and AI version—so retries do not create duplicate indexed chunks.
4. Distinguish a valid empty/no-speech transcript from an indexing failure.
5. Expose indexing status or terminal failure separately from media playback status.

**Relevant files:** `ai_service/src/main/java/com/vsnt/ai_service/config/KafkaConsumer.java`, `ai_service/src/main/java/com/vsnt/ai_service/config/KafkaConfig.java`, and the transcription event flow.

## Phase 4 — Make Q&A bounded and explainable

1. Set an explicit retrieval result limit and relevance threshold.
2. Return a no-relevant-content response without calling Gemini when context is empty or below the threshold.
3. Return timestamped citations based on transcript chunk metadata.
4. Treat transcript text as untrusted source material: clearly delimit it from instructions, cap context size, and test prompt-injection attempts.
5. Remove prompt printing. Log request IDs and safe operational metadata instead of transcripts.
6. Review whether Gemini's Google Search option is needed for this video-grounded feature and document what content is sent to external providers.

**Relevant file:** `ai_service/src/main/java/com/vsnt/ai_service/services/QueryService.java`.

## Phase 5 — Add release checks and supported client access

1. Add AI-specific unit and integration tests for tenant isolation, provider errors, retries, duplicate ingestion, empty context, timestamps, and prompt-injection behavior.
2. Add `ai_service` to the root Maven build or create a separate CI build/test gate for it.
3. Add an SDK method and typed response if Q&A is part of the supported product API.
4. Before paid or broad production use, add per-organization feature flags, quotas/rate limits, and provider-usage metering.

## Parallel track — Define and harden moderation

The moderation worker is wired into root Compose, but moderation is conditional on the media's moderation flag. Before relying on it as production protection:

1. Make model availability explicit. The violence model currently returns a zero score when trained weights are missing; deployment health and moderation results must make that limitation visible.
2. Ensure chunk-processing errors cannot be interpreted as a clean moderation result. Failed analysis should become a visible review/error state, not silently count as zero risk.
3. Decide whether flagged media may be transcoded and played while awaiting review. Implement the chosen policy; the current review action is unfinished.
4. Test the complete upload → moderation → result → playback/transcoding state flow.

**Relevant files:** `moderation_worker/app/core/chunk_worker.py`, `moderation_worker/app/models/violence_model.py`, `asset_onboarding/src/main/java/com/vsnt/asset_onboarding/listeners/moderation/StaticModerationUpdateHandler.java`, and `asset_onboarding/src/main/java/com/vsnt/asset_onboarding/listeners/moderation/actions/ReviewAction.java`.

## Defer until the foundation passes

Keep live captions/moderation, metadata and chapter generation, clips, and recommendations out of the launch path until their end-to-end flows, tenant boundaries, retry behavior, cost controls, and quality tests are in place.

## Definition of done

- A fresh deployment starts with a healthy embedding provider; transcript ingestion and queries work without host-specific manual setup.
- Indexing failures are retried or visible through a dead-letter/status path.
- A query cannot retrieve another organization's transcript and returns timestamped citations for relevant answers.
- Empty or irrelevant transcript context does not trigger a Gemini call.
- AI failures never prevent a video from becoming playable.
- Moderation failures are visible and cannot be mistaken for approval.
