# Agent guidance: receive media webhooks in a Next.js app

Use this brief when implementing webhook subscriptions and media-event handling
in a Next.js application integrated with this video platform. The goal is to
reliably receive server-to-server media updates, verify their authenticity, and
reflect them in the app. Do not treat a webhook as a browser notification or
put signing secrets in client-side code.

## 1. Start by checking the actual app and platform contract

Before coding, inspect the Next.js version, router (App Router or Pages Router),
deployment runtime, authentication setup, persistence layer, and existing API
conventions. Keep webhook handling in a server-only route handler/API route.

Use this repository's current implementation as the platform reference:

- Webhook management is through the admin API at `/api/admin/v1/webhooks`:
  `POST /`, `GET /?page=0&limit=10`, `GET /{id}`, `PUT /{id}`, and
  `DELETE /{id}`. The caller's signed access JWT determines the organization;
  do not send a caller-selected `X-USER-ID` or organization ID.
- Create/update requests contain `callbackUrl` and `eventType`. Callback URLs
  must be HTTPS on port 443 and resolve only to public addresses; event delivery
  repeats DNS checks and rejects redirects. The generated signing secret is
  returned once on creation and is not included in list/get/update responses.
  Store it securely at creation time. Existing subscriptions are cleared by the
  deployment migration and must be registered again. Do not use the legacy
  user-service routes.
- Determine the externally reachable gateway URL and exact gateway route
  prefix from the target deployment/configuration. Do not assume that the
  service-local path is the public URL.
- Current event names include `MEDIA_PROCESSING`, `MEDIA_PUBLISHED`,
  `LIVE_STARTED`, and `LIVE_ENDED`. Confirm any additional names against the
  event-service handlers before offering them in UI.

If a particular endpoint or field differs in the deployed environment, follow
the deployed API contract and document the discrepancy rather than silently
guessing.

## 2. Subscription lifecycle

Implement subscription management only where it belongs in the app's product
flow. Calls to the platform subscription API must be made server-side using the
app's existing platform credentials/session identity. Never expose an API key,
admin credential, or webhook signing secret in a `NEXT_PUBLIC_*` variable or
browser response.

For registration:

1. Require an authenticated, authorized user (typically an organisation admin).
2. Create a stable, public-HTTPS callback URL for this environment, for example
   `https://app.example.com/api/webhooks/media`.
3. Register the desired event type(s). If the platform accepts one event type
   per subscription, create one subscription per event type.
4. Persist the returned subscription ID and generated signing secret in a
   server-only secret store/database. Limit access to the secret, encrypt it at
   rest where appropriate, and never log it.
5. Make registration idempotent from the app's perspective to avoid creating
   duplicate subscriptions on retries or repeated setup.

Deletion should call the platform's delete endpoint and remove/disable the
local secret only after handling the result safely. Handle update semantics
carefully: the current update endpoint changes callback URL/event type, but
does not rotate or return a new secret.

## 3. Webhook receiver contract

The platform sends an HTTP `POST` with a JSON body and these headers:

- `X-Event-Type`: event name, such as `MEDIA_PUBLISHED`.
- `X-Event-Id`: delivery/event identifier.
- `X-Webhook-Signature`: `sha256=<hex HMAC-SHA256>`.
- `Content-Type: application/json`.

The public JSON envelope currently contains:

```json
{
  "id": "event-id",
  "eventType": "MEDIA_PUBLISHED",
  "source": "...",
  "timestamp": "...",
  "entityId": "...",
  "userId": "...",
  "data": {}
}
```

`data` is event-specific. Inspect the corresponding event handler/DTO and use
runtime validation (for example Zod) rather than assuming one universal media
shape. Treat `id`, `eventType`, and `data` as untrusted until verified. The
platform signs the serialized JSON body it sends, so verification must use the
exact raw request bytes/string, not `JSON.stringify(await request.json())`.

## 4. Secure signature validation

In the route handler:

1. Read the raw body exactly once (App Router: `await request.text()` before
   parsing JSON; Pages Router: disable the default body parser and read raw
   bytes).
2. Select the expected secret from server-side configuration/storage. If there
   may be multiple subscriptions/secrets, use a trusted local mapping; do not
   let an unauthenticated body choose an arbitrary secret or tenant.
3. Compute HMAC-SHA256 over the exact raw body using the subscription secret.
4. Parse `X-Webhook-Signature` strictly as `sha256=<hex>`, reject malformed or
   missing values, and compare decoded MAC bytes using a constant-time
   comparison (`timingSafeEqual` in Node, after checking equal lengths).
5. Only after signature verification, parse and schema-validate JSON, and check
   that header and body event types agree.
6. Reject unexpected methods/content types, and cap request body size. Keep
   production callback URLs HTTPS.

Do not use a plain string equality comparison for signatures. Do not log raw
bodies, secrets, signatures, or sensitive media metadata. If the deployment
uses an Edge runtime, verify the available Web Crypto API and constant-time
comparison approach; otherwise prefer the Node.js runtime for this handler.

## 5. Durable, idempotent event processing

The receiver should return a 2xx response promptly only after the event is
durably accepted. A robust pattern is:

1. Verify and validate the request.
2. Insert the event into a durable inbox/table/queue with a unique constraint
   on the event ID (and subscription ID if IDs are not globally unique).
3. If already present, treat it as a duplicate and return 2xx without applying
   the update twice.
4. Return 2xx after commit/enqueue; process slower work asynchronously.
5. Update application media state through an idempotent worker/service, and
   record processing status/errors for retry and support diagnostics.

The sender may retry unsuccessful deliveries; handlers must tolerate duplicate
and out-of-order events. Use event timestamp plus domain transition rules rather
than assuming arrival order. Respond with a non-2xx status for invalid
signatures or requests that were not durably accepted. Avoid returning 2xx for
work that was lost. Keep processing bounded and do not wait on UI/browser
actions.

The current delivery worker uses short HTTP timeouts and propagates failures to
its queue retry/dead-letter path. Do not rely on exactly-once delivery, a fixed
retry schedule, or a particular retry count unless the deployed service
configuration confirms it.

## 6. Media updates and UI

Map supported event payloads into explicit application-domain updates. Typical
use cases are showing processing state on `MEDIA_PROCESSING`, enabling playback
or refreshing media details on `MEDIA_PUBLISHED`, and updating live status on
`LIVE_STARTED` / `LIVE_ENDED`. Fetch canonical media details from the platform
API when the event does not contain fields the UI needs; events are notifications,
not necessarily a complete media record.

Keep client updates separate from webhook ingestion. The webhook route should
persist the event; the UI can then refresh/poll app data, use existing
server-sent events/WebSockets, or use cache revalidation. Do not forward the
webhook signing secret or internal event payload to a browser unless the app
explicitly needs a sanitized view.

## 7. Tests and operational checks

Add tests for:

- valid signature over exact raw bytes;
- invalid, missing, malformed, and wrong-secret signatures;
- changed whitespace/body bytes causing signature rejection;
- malformed JSON and invalid event schema;
- duplicate event ID (idempotent 2xx, no duplicate state change);
- persistence failure (non-2xx so the sender can retry);
- unsupported event type and header/body mismatch;
- authorization and secret isolation across organisations/subscriptions;
- event-specific transitions and stale/out-of-order events.

Provide a local test sender that signs the exact request body, but keep its
secret and any tunnel URL out of source control. Add structured logs/metrics for
event ID, event type, acceptance/processing outcome, and latency—never secrets
or full payloads. Verify the deployed callback is reachable over HTTPS and
returns 2xx promptly.

## Definition of done

- Subscription creation/deletion is authenticated and does not leak credentials.
- The generated signing secret is stored securely and is not exposed to browser
  code.
- A Next.js server route verifies HMAC from the raw body with constant-time
  comparison before trusting the event.
- Events are durably accepted, deduplicated, and applied idempotently.
- Supported media transitions are validated, tested, and visible in the app
  without making playback depend on webhook availability.
