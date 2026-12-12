# User Service API Test Plan

## Scope and runtime

- Service: `user` Spring Boot module (`user/pom.xml`)
- Configured local base URL: `http://localhost:8080` (`user/src/main/resources/application.properties`)
- Runtime check: `GET /v3/api-docs` returned HTTP 200; the OpenAPI server URL is `http://localhost:8080`.
- Active profile: not established from available configuration/runtime data.
- IntelliJ console/log access: unavailable through the current tools; no user-service file log destination has been established.
- Route discovery: controller mapping scan plus live OpenAPI. OpenAPI marks internal controllers hidden, so those routes are included from source mappings.
- Safety: the configured datasource defaults to `vsnt_users`; its isolation/ownership is unknown. No successful create/update/delete workflow or notification-producing request was sent. Baseline scenarios used safe reads, invalid credentials, missing headers, or malformed bodies.

## Endpoint inventory and baseline scenarios

`EXPECTATION_NEEDS_CONFIRMATION` is used where the business contract/status cannot be established safely from source or API documentation. There are 22 distinct method/path pairs.

| ID | Method and path | Handler | Inputs / access from source | Expected behavior and verification results |
|---|---|---|---|---|
| API-001 | `POST /v1/auth/login` | `AuthController.login` | JSON `email`, `password`; public | S01: synthetic nonexistent account; initial 500, post-fix 401 (PASS; FIX-002 verified). |
| API-002 | `POST /v1/auth/register` | `AuthController.register` | JSON `username`, `email`, `password`; public; creates a user and enqueues email OTP | S01: malformed JSON; initial 500, post-fix 400 (PASS; FIX-001 verified). Successful registration remains blocked pending isolated DB/notification sink. |
| API-003 | `POST /v1/auth/verify-email` | `AuthController.verifyEmail` | JSON `email`, `otp`; public | S01: nonexistent email/code; 400 on initial and post-restart runs (PASS). |
| API-004 | `POST /v1/auth/resend-otp` | `AuthController.resendOtp` | JSON `email`; public; can enqueue notification for a pending account | S01: nonexistent synthetic email; 200 with generic message on initial and post-restart runs (PASS). |
| API-005 | `GET /v1/user/me` | `UserController.getCurrentUser` | `X-USER-ID`; requires existing verified user | S01: omit `X-USER-ID`; 401 on both runs (PASS). |
| API-006 | `GET /v1/user/all?ids=...` | `UserController.getAllUsers` | required repeated/comma-separated `ids` query | S01: synthetic nonexistent ID → 200 `[]`; D02: missing `ids` initial 500, post-fix 400 (PASS). |
| API-007 | `GET /v1/user/{id}` | `UserController.getUserDetails` | path `id`; no controller-level auth | S01: synthetic nonexistent ID; 404 on both runs (PASS). |
| API-008 | `PATCH /v1/user/{id}` | `UserController.updateUser` | path `id`; JSON `UserDTO`; no controller-level auth | S01: malformed JSON; initial 500, post-fix 400 (PASS; FIX-001 verified). Valid update blocked without isolated data. |
| API-009 | `PUT /v1/user/reset-password?token=...` | `UserController.updatePassword` | JSON `ResetPasswordDTO`; query token | S01: valid-shaped harmless body, missing token; 400 on both runs (PASS). |
| API-010 | `GET /v1/organisation/me` | `OrganisationController.getMyOrganisation` | `Authorization: Bearer <access JWT>` | S01: missing Authorization; initial 500, post-fix 401 (PASS; FIX-001 verified). |
| API-011 | `POST /v1/organisation` | `OrganisationController.createOrganisation` | JSON `name`; bearer access JWT; creates organization | S01 malformed JSON: initial 500, post-fix 400. D01 valid JSON/no Authorization: corrected post-restart request 401 (PASS; FIX-001 verified). Successful create blocked. |
| API-012 | `GET /v1/token/refresh-token` | `TokenController.refreshAccessToken` | `X-REFRESH-TOKEN` | S01 missing token; initial 500, post-fix 400 (PASS; FIX-003 verified). |
| API-013 | `GET /v1/authorise/validate-key` | `AuthorisationController.apiKeyAuth` | UUID `X-ACCESS-KEY`, `X-ACCESS-SECRET`; internal gateway validation protocol | After restart, invalid synthetic credentials returned HTTP 200 with `valid:false`; gateway returned client-facing 401. Malformed UUID returned 400. Unit and live checks PASS (FIX-004). |
| API-014 | `GET /v1/authorise/webhook-subscriptions?orgId=...&eventType=...` | `AuthorisationController.allWebHookSubscriptions` | required `orgId`, `eventType` | S01 synthetic organization/event → 200 `[]`; D02 missing `eventType`: initial 500, post-fix 400 (PASS). |
| API-015 | `POST /internal/v1/api-credentials` | `InternalApiCredentialController.generateAPIKey` | bearer access JWT; creates a key | S01 missing Authorization; initial 500, post-fix 401 (PASS). |
| API-016 | `GET /internal/v1/api-credentials` | `InternalApiCredentialController.listAPIKeys` | bearer access JWT | S01 missing Authorization; initial 500, post-fix 401 (PASS). |
| API-017 | `DELETE /internal/v1/api-credentials/{accessKey}` | `InternalApiCredentialController.revokeAPIKey` | UUID path; bearer access JWT; revokes a key | S01 synthetic UUID/missing Authorization; initial 500, post-fix 401 (PASS). |
| API-018 | `POST /internal/v1/webhooks/register` | `WebhookController.register` | JSON event type/callback URL; bearer access JWT; creates webhook | S01 malformed JSON: initial 500, post-fix 400. D01 valid JSON/no Authorization: corrected post-restart request 401 (PASS). Successful create blocked. |
| API-019 | `DELETE /internal/v1/webhooks/{id}` | `WebhookController.delete` | ID path; bearer access JWT; deletes webhook | S01 synthetic ID/missing Authorization; initial 500, post-fix 401 (PASS). |
| API-020 | `PUT /internal/v1/webhooks/{id}` | `WebhookController.update` | ID path; JSON event type/callback URL; bearer access JWT; updates webhook | S01 malformed JSON: initial 500, post-fix 400. D01 valid JSON/no Authorization: corrected post-restart request 401 (PASS). |
| API-021 | `GET /internal/v1/webhooks` | `WebhookController.getWebhooks` | bearer access JWT; optional `page` (default 0), `limit` (default 10; 1–100) | S01 missing Authorization; initial 500, post-fix 401 (PASS). |
| API-022 | `GET /internal/v1/webhooks/{id}` | `WebhookController.getWebhook` | ID path; bearer access JWT | S01 synthetic ID/missing Authorization; initial 500, post-fix 401 (PASS). |

## Test order and state controls

1. Run safe, read-only and missing-credential scenarios first. Use reserved synthetic identifiers only; do not try to infer or enumerate real account IDs.
2. Submit malformed JSON only on write-capable routes, allowing Spring MVC to reject the body before controller/service execution.
3. Do not register users, resend OTPs for real addresses, verify/update/delete real records, create organizations/keys/webhooks, or reset passwords until an isolated test database and non-delivering notification configuration are confirmed.
4. Mark unavailable valid-auth and stateful scenarios `BLOCKED` if no safe, valid test principal/organization exists.
5. Record every response and compare it with the source/API contract. Do not infer that a non-2xx result is a defect without comparing expected behavior.

## Safe success-path scenarios not run

The datasource defaults to `vsnt_users`; its isolation/ownership is unknown. No state-changing or secret-returning success flow was attempted.

| Blocked scenarios | Reason |
|---|---|
| API-001-S02, API-003-S02, API-004-S02 | Require a verified/pending account; login persists a refresh token, verification changes account state, resend may enqueue email. |
| API-002-S02 | Registration writes the user and queues OTP delivery. |
| API-005-S02, API-007-S02, API-008-S02, API-009-S02 | Require an existing test user; profile/password updates mutate account data. |
| API-010-S02, API-011-S02 | Require a valid bearer identity and/or create an organization. |
| API-012-S02 | Requires a valid refresh token belonging to a test user. |
| API-013-S02, API-014-S02 | Require valid key/webhook fixtures; response may include sensitive credential material. |
| API-015-S02–API-017-S02 | Require a valid organization identity; generation/revocation mutate key state. |
| API-018-S02–API-022-S02 | Require valid organization identity and webhook fixtures; create/update/delete mutate state, reads require scoped records. |

## Execution summary

- Routes discovered: 22 (4 auth, 5 user, 2 organisation, 2 authorisation, 1 token, 3 internal credential, 5 internal webhook).
- Baseline scenarios planned/executed: 22.
- Supplemental diagnostics planned/executed: 6 (API-006-D02, API-011-D01, API-013-D02, API-014-D02, API-018-D01, API-020-D01).
- Pre-restart probes executed: 4 (API-001-R01, API-002-R01, API-011-R01, API-012-R01); they returned baseline behavior and established that the first process had not reloaded the changes. After the user's restart, the complete regression suite passed as recorded below.
- Authenticated/stateful success scenarios blocked: 21.
- Corrected post-restart regression before FIX-004: 28 scenarios; 27 passed, 0 failed, 1 expectation needed confirmation. All 22 mapped routes were exercised.
- FIX-004 follow-up after the route sweep: 2 user-controller tests and 3 gateway-filter tests passed; live API probes verified the user-service validation result, gateway 401, and malformed-UUID 400.
- Across baseline, diagnostics, probes, post-restart regression, and FIX-004 follow-up: 63 HTTP API requests. The pre-fix route sweep recorded 7 expected, 14 unexpected, and 1 unconfirmed result; all confirmed issues were retested after fixes.
- The three pre-restart curl diagnostics with request bodies were superseded by post-restart tests using JSON serialization; corrected valid-body/missing-Authorization requests returned 401.
- Logs unavailable; diagnosis uses reproducible HTTP results and source inspection only.
