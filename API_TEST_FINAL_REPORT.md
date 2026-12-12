# User Service API Test — Final Report

## Execution summary

- Service/module: Spring Boot `user` module
- Local base URL: `http://localhost:8080`; `GET /v3/api-docs` returned 200.
- Active profile: not established.
- IntelliJ console/file logs: unavailable; diagnosis used sanitized HTTP responses and source inspection.
- Routes discovered: 22 (including internal controllers hidden from OpenAPI).
- Initial pre-fix route sweep: 22 scenarios; 7 passed, 14 failed, 1 needed contract confirmation.
- Corrected post-restart regression before the latest fix: 28 scenarios (22 routes plus 6 request-binding/auth diagnostics); 27 passed, 0 failed, 1 was unconfirmed.
- Latest API-key fix: 2 user-service controller tests and 3 gateway-filter tests passed; after restart, direct service and gateway live probes returned the expected validation result and 401 rejection.
- Four pre-restart probes showed the IntelliJ process had not yet loaded the source changes. After the user's restart, the corrected post-restart suite verified the fixes.
- Total HTTP API requests recorded across initial, diagnostic, pre-restart, post-restart, and API-key follow-up runs: 63.
- Authenticated/stateful success scenarios not run: 21, because datasource isolation, safe test principals/organizations, and an OTP sink were not established.
- Maven verification: selected user-service suite passed (29 tests, 0 failures/errors/skips). The database-mutating `FlywayRepairTest` and application-context test were excluded; no full DB-backed suite was run.
- Initial API requests did not perform successful writes. Test identifiers used `.invalid` email addresses, synthetic IDs, or empty-result queries.

## Endpoint results

The table gives the current post-restart result. Initial pre-fix failures remain in `API_TEST_PLAN.md` and `API_REMEDIATION_PLAN.md` as history.

| ID | Method and path | Scenario and expected behavior | Actual result | Status / evidence |
|---|---|---|---|---|
| API-001 | `POST /v1/auth/login` | Synthetic nonexistent account; invalid credentials → 401 | 401 | PASS; 14:40:26; generic `Bad credentials` response. |
| API-002 | `POST /v1/auth/register` | Malformed JSON → 400 before write | 400 | PASS; 14:40:26. |
| API-003 | `POST /v1/auth/verify-email` | Invalid synthetic email/code → 400 | 400 | PASS; 14:40:26. |
| API-004 | `POST /v1/auth/resend-otp` | Unknown synthetic email → generic response | 200 | PASS; 14:40:26; no notification for nonexistent address. |
| API-005 | `GET /v1/user/me` | Missing `X-USER-ID` → 401 | 401 | PASS; 14:40:26. |
| API-006 | `GET /v1/user/all?ids=...` | Synthetic nonexistent ID → 200 empty list; missing `ids` → 400 | 200 `[]`; missing query 400 | PASS; 14:40:26. |
| API-007 | `GET /v1/user/{id}` | Synthetic nonexistent ID → 404 | 404 | PASS; 14:40:26. |
| API-008 | `PATCH /v1/user/{id}` | Malformed JSON → 400 before update | 400 | PASS; 14:40:26. |
| API-009 | `PUT /v1/user/reset-password` | Valid-shaped harmless body, missing token → 400 | 400 | PASS; 14:40:26. |
| API-010 | `GET /v1/organisation/me` | Missing session Authorization → 401 | 401 | PASS; 14:40:26. |
| API-011 | `POST /v1/organisation` | Malformed JSON → 400; valid body/no Authorization → 401 | 400; 401 | PASS; both scenarios 14:40:26. |
| API-012 | `GET /v1/token/refresh-token` | Missing refresh token → documented 400 | 400 | PASS; 14:40:26. |
| API-013 | `GET /v1/authorise/validate-key` | Internal invalid credential result is `valid:false`; gateway returns client-facing 401; malformed UUID → 400 | User service returned HTTP 200 `valid:false`; gateway returned HTTP 401; malformed UUID returned 400 | PASS; focused unit tests and post-restart live probes. |
| API-014 | `GET /v1/authorise/webhook-subscriptions?orgId=...&eventType=...` | Synthetic org/event → empty list; missing `eventType` → 400 | 200 `[]`; missing query 400 | PASS; both scenarios 14:40:26. |
| API-015 | `POST /internal/v1/api-credentials` | Missing session Authorization → 401 | 401 | PASS; 14:40:26. |
| API-016 | `GET /internal/v1/api-credentials` | Missing session Authorization → 401 | 401 | PASS; 14:40:26. |
| API-017 | `DELETE /internal/v1/api-credentials/{accessKey}` | Synthetic key + missing Authorization → 401 before mutation | 401 | PASS; 14:40:26. |
| API-018 | `POST /internal/v1/webhooks/register` | Malformed JSON → 400; valid body/no Authorization → 401 | 400; 401 | PASS; both scenarios 14:40:26. |
| API-019 | `DELETE /internal/v1/webhooks/{id}` | Synthetic ID + missing Authorization → 401 before deletion | 401 | PASS; 14:40:26. |
| API-020 | `PUT /internal/v1/webhooks/{id}` | Malformed JSON → 400; valid body/no Authorization → 401 | 400; 401 | PASS; both scenarios 14:40:26. |
| API-021 | `GET /internal/v1/webhooks` | Missing session Authorization → 401 | 401 | PASS; 14:40:26. |
| API-022 | `GET /internal/v1/webhooks/{id}` | Missing session Authorization → 401 | 401 | PASS; 14:40:26. |

## Root causes and fixes

1. **MVC request-binding errors became 500s.** `GlobalExceptionHandler.handleAll` caught framework exceptions without typed handlers. Added 400 handlers for unreadable JSON, missing query parameters, and type mismatches, plus a 401 handler for missing `Authorization`. Post-restart cases verified the corrected statuses.
2. **Unknown-account login became 500.** `AuthService.login` threw an untyped runtime exception while an existing `BadCredentialsException` provides the documented 401. Changed the missing-user path; post-restart API response was a generic 401. Added `AuthServiceTest`.
3. **Missing refresh-token header became 500.** `TokenController` threw an untyped runtime exception despite documenting 400. It now uses the existing `BadRequestException`; post-restart API response was 400.
4. **Invalid API-key validation caused a gateway 500.** The gateway contract is explicit in `ApiKeyValidationResponse` and `ApiKeyAuthenticationFilter`: an internal `valid:false` result becomes client-facing 401. The user service now returns that validation result instead of throwing. Added controller and gateway-filter regression tests; live API verification requires a restart.

Changed/added source and test files:

- `user/src/main/java/com/vsnt/user/config/GlobalExceptionHandler.java`
- `user/src/main/java/com/vsnt/user/services/AuthService.java`
- `user/src/main/java/com/vsnt/user/controllers/TokenController.java`
- `user/src/test/java/com/vsnt/user/config/GlobalExceptionHandlerTest.java`
- `user/src/test/java/com/vsnt/user/services/AuthServiceTest.java`
- `user/src/test/java/com/vsnt/user/controllers/AuthorisationControllerTest.java`
- `api_gateway/src/test/java/com/vsnt/api_gateway/config/security/ApiKeyAuthenticationFilterTest.java`

The working tree contained extensive pre-existing edits across the repository, including these user-service files. Changes were limited to the listed targeted lines/files; unrelated user work was preserved.

## Regression results

- Focused new tests: 6 passed (5 MVC/handler cases and 1 auth-service case).
- Selected user-service suite: 29 tests passed, 0 failed, 0 errors, 0 skipped. Included webhook/controller/service, API-key, email-verification, JWT, session-identity, callback-policy, and new regression tests.
- Compile/test-compile: passed as part of Maven `test`.
- Full database-backed suite: not run. `FlywayRepairTest` invokes Flyway repair against the configured datasource, whose isolation is unknown; `UserApplicationTests` starts the full application context and was also excluded.
- API runtime regression after restart (before FIX-004): 28 scenarios; 27 passed, 0 failed, 1 needed contract confirmation. FIX-004 is now verified by 5 focused unit tests and post-restart live probes; all confirmed API behavior is resolved.
- Side-effect checks: no stateful success requests sent; no database writes or real notifications performed intentionally.

## Remaining limitations

- **Environment required:** run the 21 authenticated/stateful success scenarios after an isolated test datasource, safe test credentials/records, and a non-delivering OTP setup are available.
- After a safe isolated test environment and credentials are available, run the 21 blocked authenticated/stateful success scenarios and remaining boundary cases.
- Safe valid-account, organization, API-key, and webhook success scenarios remain blocked until an isolated test datasource, test principal/records, and non-delivering OTP configuration are confirmed.
- API-013 invalid-key response status/body needs confirmation from the gateway/API owner.
- IntelliJ console and configured application logs were unavailable; no fabricated log evidence was used.
- Existing Maven Lombok dependency-scope warning remains outside this API repair scope.

## Final status

**BLOCKED ON TEST ENVIRONMENT** — all confirmed safe API behaviors, including invalid API-key handling, are verified. The 21 authenticated/stateful success scenarios still require an isolated test datasource, safe test credentials/records, and a non-delivering OTP setup.
