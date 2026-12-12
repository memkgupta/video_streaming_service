# AI embedding provider and re-indexing

## Provider choice

The Compose deployment uses a bundled Ollama service on the private `app-net`
network. `ai-service` connects to `http://ollama:11434` in Compose. When running
the service directly on the host, the default endpoint is `http://localhost:11434`;
set `AI_EMBEDDING_BASE_URL` explicitly if Ollama is elsewhere. No host-specific
`host.docker.internal` address is required. Compose waits for Ollama to become
healthy, pulls the configured embedding model, and only then starts `ai-service`.
The model cache is stored in the `ollama_data` volume.

The defaults are `nomic-embed-text` with 768 dimensions. Configure the provider
with `AI_EMBEDDING_BASE_URL`, `AI_EMBEDDING_MODEL`, and
`AI_EMBEDDING_DIMENSIONS`; configure OpenAI chat with `OPENAI_API_KEY` and
optionally set `AI_CHAT_MODEL` (defaults to `gpt-4o-mini`). Do not change the model or dimensions while old and new vectors
are being written to the same index.

## When a model or dimensions change

Embeddings are model-specific. Changing the model or vector dimensions requires
re-generating every indexed chunk from its original transcript; converting the
stored vectors or merely changing the database column is not a valid migration.
The current implementation uses the `document_embeddings` table, so use a
separate backup/rename and backfill window:

1. Record the old `AI_EMBEDDING_MODEL` and `AI_EMBEDDING_DIMENSIONS` values and
   take a tested backup of the `vectordb` database.
2. Stop `ai-service` so it cannot mix embeddings from the old and new models.
   Keep the old table and backup until the migration is verified.
3. Rename the old table (for example, run
   `ALTER TABLE document_embeddings RENAME TO document_embeddings_legacy_384;`)
   or provision a new versioned table with the configured vector dimension.
   Ensure the active `document_embeddings` table is created with the new
   dimension before indexing resumes; the service's pgvector store creates it
   when absent.
4. Deploy the new model and matching dimension, then replay/re-index all source
   transcripts through the ingestion path. A successful deployment alone does
   not migrate existing rows. If the deployment has no way to replay every
   transcript, do not treat the migration as complete until a backfill path is
   provided.
5. Verify the indexed row count and representative retrievals against source
   transcripts. Only then remove the legacy table and backup according to the
   data-retention policy.

To roll back, stop indexing, restore the database backup (or rename the failed
new table out of the way and rename `document_embeddings_legacy_384` back to
`document_embeddings`), then deploy the old model and dimension together.
Never query a mixture of vectors produced by different embedding models as one
index.

The original hardcoded configuration used `nomic-embed-text` with 384
dimensions. Moving to the 768-dimensional default is therefore a re-indexing
migration for any deployment that already has vectors; a fresh database can use
the defaults directly.

## Phase 2: tenant ownership metadata

The persisted media record in `asset-onboarding` is the source of each
transcript's organization. When it creates the transcoding job, it adds that
`orgId`; the VOD worker and transcriber carry it through to each Kafka transcript
event. `ai-service` indexes that value directly, with no ownership HTTP call per
chunk. This design trusts the internal processing pipeline to forward the
organization from the persisted media record.

The index stores `orgId`, `mediaId`, `assetId`, `chunkNumber`, `startTime`,
`endTime`, `language`, `embeddingModel`, and `aiModelVersion` on each chunk.
`AI_MODEL_VERSION` identifies the indexing format/model deployment and should
be changed when an incompatible indexing change is made. The event's IDs,
organization, and timestamps are validated. If validation or indexing fails,
that chunk is not indexed and a safe media/asset/chunk log entry is emitted;
durable retries and a dead-letter route remain Phase 3 work.

The query endpoint requires `X-Org-Id`, which the gateway removes from incoming
client requests and sets only from validated API-key ownership. The query must
match both `orgId` and `mediaId`; requests without gateway-injected tenant
context fail closed. The gateway also attaches `X-Gateway-Auth`, validated by
`ai-service` using the separate `AI_GATEWAY_SHARED_SECRET`. Set a different
random value for this secret. Compose requires it for the relevant services.
Do not expose `ai-service` directly to
untrusted networks.

### Re-index existing rows after adding tenant metadata

Existing rows have no trusted `orgId` and are not tenant-safe. They will not
match tenant-scoped searches, but do not rely on that as a migration strategy.
Before enabling tenant-scoped Q&A for existing media:

1. Deploy the updated onboarding, VOD, transcriber, and AI services together.
   Verify newly generated transcript events include the `orgId` from the
   persisted media record.
2. Back up `vectordb`, stop Q&A traffic, and stop the AI Kafka consumer so old
   and new index generations cannot be mixed.
3. Remove or rename the existing `document_embeddings` table. Do not add
   guessed ownership metadata to existing rows. Keep the backup/legacy table
   until verification is complete.
4. Replay or reprocess every source transcript chunk through the updated
   pipeline so `asset-onboarding` supplies the organization claim. Never
   manually assign an organization to old embeddings.
5. Verify row counts and representative retrievals for at least two
   organizations, including that an organization cannot retrieve another
   organization's media. Only then restore Q&A traffic and remove the legacy
   backup according to the retention policy.

If any transcript cannot be replayed, its existing vector remains unavailable
to tenant-scoped Q&A until a trusted backfill path is supplied. To roll back,
stop indexing and querying, restore the database backup, and roll back the
application and model configuration together.
