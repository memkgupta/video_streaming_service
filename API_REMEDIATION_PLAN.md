# User Service API Remediation Plan

Initial sweep completed on 2026-12-12 against `http://localhost:8080`. No application code was changed before the sweep. IntelliJ console/log output was not accessible; no file log location is configured for the user module. Findings are based on HTTP responses and source inspection. The running datasource may be shared, so successful stateful flows remain blocked.

## FIX-001 — MVC request/authentication errors are returned as HTTP 500

- Status: IMPLEMENTED — VERIFIED AFTER RESTART
- Priority: HIGH
- Affected endpoints: API-002, API-006, API-008, API-010, API-011, API-013, API-014, API-015, API-016, API-017, API-018, API-019, API-020, API-021, API-022
- Affected scenarios: API-002-S01, API-006-D02, API-008-S01, API-010-S01, API-011-S01, API-011-D01, API-013-D02, API-014-D02, API-015-S01, API-016-S01, API-017-S01, API-018-S01, API-018-D01, API-019-S01, API-020-S01, API-020-D01, API-021-S01, API-022-S01
- Observed behavior: malformed JSON, missing required query parameters, malformed UUID input, and missing Authorization on protected routes produced HTTP 500 in the original runtime. After restart, corrected request cases returned the expected client/auth statuses.
- Expected behavior: malformed JSON, missing query parameters, and malformed UUID values should be 400; a missing required user-session Authorization header should be an authentication rejection (401). These expectations follow Spring request binding and `UserSessionIdentityService`, which maps absent/invalid bearer identity to 401.
- Evidence:
  - Request timestamps: original runtime 2026-12-12 14:08:35–14:08:36 +05:30 and 14:16:10 +05:30; corrected post-restart regression 14:40:26 +05:30.
  - HTTP responses: the original runtime returned 500 for malformed-body, missing-header, missing-query, and malformed-UUID cases. After restart, malformed JSON/missing query/malformed UUID returned 400, and missing Authorization returned 401. Corrected valid-body/no-Authorization requests also returned 401.
  - Relevant log excerpt: IntelliJ console unavailable; no configured user-service log file found.
  - Stack trace location: unavailable. Source path: Spring MVC argument/body binding reaches `GlobalExceptionHandler.handleAll(Exception)`.
- Root cause: `GlobalExceptionHandler` only handles project `APIException` and `ResponseStatusException` specifically. Its catch-all maps unhandled Spring MVC exceptions, including unreadable request bodies, missing required headers/query parameters, and type mismatches, to 500.
- Relevant files and symbols: `user/src/main/java/com/vsnt/user/config/GlobalExceptionHandler.java` (`handleAll`); controllers listed above; `UserSessionIdentityService.requireUserId`.
- Proposed change: add narrow exception mappings for malformed request bodies, missing required headers/query parameters, and request type mismatches. Return 400 for malformed inputs and 401 for absent Authorization on session-protected routes, without changing the catch-all behavior for genuine server failures.
- Regression risks: incorrect mapping of non-authentication required headers; ensure `X-REFRESH-TOKEN` and API-key validation headers retain their intended contract and do not leak exception details.
- Verification steps: focused handler/MVC tests for malformed JSON, missing Authorization, missing query parameters, and type mismatches; user module tests/build; rerun affected routes and the complete route sweep after IntelliJ restart.
- Implementation notes: added narrow handlers in `GlobalExceptionHandler` for unreadable JSON, missing query parameters/type mismatches (400), and missing `Authorization` (401); other missing required headers remain 400. Added regression coverage in `GlobalExceptionHandlerTest`.
- Verification result: `GlobalExceptionHandlerTest` PASS (5 tests); selected user-service suite PASS (29 tests, zero failures); post-restart API regression PASS for the scenarios in FIX-001. API-013's explicit gateway contract was subsequently implemented and verified with focused unit tests under FIX-004; live verification is pending restart.

## FIX-002 — Login for an unknown account returns HTTP 500 instead of 401

- Status: IMPLEMENTED — VERIFIED AFTER RESTART
- Priority: HIGH
- Affected endpoints: API-001
- Affected scenarios: API-001-S01
- Observed behavior: login with a synthetic non-existent email returned HTTP 500.
- Expected behavior: API documentation declares 401 for invalid credentials.
- Evidence:
  - Request timestamp: 2026-12-12 14:08:35 +05:30.
  - HTTP response: 500.
  - Relevant log excerpt: IntelliJ console unavailable; no configured user-service log file found.
  - Stack trace location: unavailable. Source path: `AuthService.login` handles a null user with `new RuntimeException("User not found")`; `GlobalExceptionHandler.handleAll` returns 500.
- Root cause: the missing-account path is not represented by the existing 401 `BadCredentialsException` used for incorrect passwords.
- Relevant files and symbols: `user/src/main/java/com/vsnt/user/services/AuthService.java` (`login`), `user/src/main/java/com/vsnt/user/exceptions/BadCredentialsException.java`.
- Proposed change: use the existing 401 credential exception for the unknown-account path, preserving the same externally visible behavior as an incorrect password.
- Regression risks: avoid account enumeration through differing status/message between unknown email and wrong password.
- Verification steps: add a unit test for unknown-account login, run user tests/build, then rerun API-001 against the reloaded service.
- Implementation notes: unknown-account login now throws the existing generic `BadCredentialsException`, matching the wrong-password response and avoiding account enumeration. Added `AuthServiceTest`.
- Verification result: `AuthServiceTest` PASS; selected user-service suite PASS (29 tests, zero failures); post-restart login using a correctly serialized synthetic nonexistent account returned generic 401 `Bad credentials`.

## FIX-003 — Missing refresh-token header returns HTTP 500 instead of documented 400

- Status: IMPLEMENTED — VERIFIED AFTER RESTART
- Priority: MEDIUM
- Affected endpoints: API-012
- Affected scenarios: API-012-S01
- Observed behavior: request without `X-REFRESH-TOKEN` returned HTTP 500.
- Expected behavior: `TokenController` OpenAPI response declarations document 400 for missing/invalid refresh-token header.
- Evidence:
  - Request timestamp: 2026-12-12 14:08:35 +05:30.
  - HTTP response: 500.
  - Relevant log excerpt: IntelliJ console unavailable; no configured user-service log file found.
  - Stack trace location: unavailable. Source path: `TokenController.refreshAccessToken` explicitly throws `RuntimeException` when the header is absent; `GlobalExceptionHandler.handleAll` returns 500.
- Root cause: missing-header handling uses an untyped runtime exception rather than the service's 400 `BadRequestException`.
- Relevant files and symbols: `user/src/main/java/com/vsnt/user/controllers/TokenController.java` (`refreshAccessToken`), `BadRequestException`.
- Proposed change: return the existing 400 bad-request error for the absent refresh-token header.
- Regression risks: preserve current behavior for invalid/expired tokens and valid refresh flow.
- Verification steps: focused controller test for missing header, user tests/build, then rerun API-012 against the reloaded service.
- Implementation notes: absent `X-REFRESH-TOKEN` now throws the existing `BadRequestException`. Covered by `GlobalExceptionHandlerTest`.
- Verification result: `GlobalExceptionHandlerTest` PASS; selected user-service suite PASS (29 tests, zero failures); post-restart request without `X-REFRESH-TOKEN` returned documented 400.

## FIX-004 — Invalid API-key credentials cause a gateway 500

- Status: VERIFIED AFTER RESTART
- Priority: MEDIUM
- Affected endpoints: API-013
- Affected scenarios: API-013-S01
- Observed behavior: an invalid synthetic key/secret returned HTTP 500.
- Expected behavior: the gateway's `ApiKeyValidationResponse` includes `valid`, and `ApiKeyAuthenticationFilter` explicitly maps `valid=false` to client-facing HTTP 401. The user service must return that internal validation result rather than signal an upstream server error.
- Evidence:
  - Request timestamp: 2026-12-12 14:08:35 +05:30.
  - HTTP response: 500.
  - Relevant log excerpt: IntelliJ console unavailable; no configured user-service log file found.
  - Stack trace location: unavailable. Source path: `AuthorisationController.apiKeyAuth` throws `RuntimeException("Invalid Access Key Or Secret Key")` when validation returns null.
- Root cause: `AuthorisationController.apiKeyAuth` threw `RuntimeException` when no matching key was found; the gateway interpreted it as an upstream service failure.
- Relevant files and symbols: `user/src/main/java/com/vsnt/user/controllers/AuthorisationController.java` (`apiKeyAuth`); `api_gateway/src/main/java/com/vsnt/api_gateway/config/security/ApiKeyAuthenticationFilter.java` (`valid=false` rejection).
- Proposed change: return an internal validation result with `valid:false`; gateway converts it to client-facing 401.
- Regression risks: changing a service-to-service response may affect gateway credential handling.
- Verification steps: focused controller and gateway filter tests; restart user service and rerun API-013.
- Implementation notes: invalid credentials return HTTP 200 with `{ "roles": [], "valid": false }` on the internal validation endpoint.
- Verification result: user controller tests PASS (2 valid/invalid-key cases); gateway filter tests PASS (3 tests, including `valid:false` → 401 without forwarding). After restart, direct user-service probe returned HTTP 200 `{ "roles": [], "valid": false }`; malformed UUID returned 400; gateway probe returned HTTP 401 for the same synthetic invalid key.

## Baseline execution record

- Routes: 22.
- Pre-fix baseline requests: 22; expected: 7, unexpected: 14, expectation unconfirmed: 1.
- Supplemental diagnostics: 6. The earlier curl body cases were superseded by corrected JSON-serialized post-restart requests; missing-query/type failures were reproduced before the fix.
- Post-restart regression before FIX-004: 28 scenarios; 27 passed, 0 failed, 1 API-key contract unconfirmed.
- FIX-004 regression: 5 focused user-service and gateway tests passed; after restart, live user-service and gateway probes returned expected 200 `valid:false` and 401 respectively; malformed UUID returned 400.
- Total HTTP API requests across baseline, diagnostics, pre-restart probes, post-restart regression, and FIX-004 follow-up probes: 63.
- Stateful/authenticated success scenarios not executed: 21 (documented in `API_TEST_PLAN.md`) because safe isolation, principals, and notification sink are unavailable.
- Four pre-restart probes confirmed the service had not loaded the initial source changes. The user restarted the IntelliJ-managed service; the corrected full regression then ran successfully.
- Selected Maven suite: 29 tests, 0 failures/errors/skips; excluded `FlywayRepairTest` (it invokes Flyway repair against the configured DB) and the Spring application-context test. No full database-backed suite was run.
