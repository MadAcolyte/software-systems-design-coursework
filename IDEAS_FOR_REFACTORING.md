# Refactoring notes

Updated 24 November 2026. The plan written on 18 November is complete or superseded: update endpoints use the path ID, `TemplateRepo` uses `Long`, campaign changes lock the row, targets are checked against the organization, login returns one result, and the manager decoder, date helpers, shared fixtures and loopback test server exist. This file lists what changed in the clean-code passes and what is still open.

Verification after the last change: `.\mvnw.cmd clean test` passed with 259 backend and 60 desktop tests. With JDK 23 or newer, add `-Dmaven.compiler.proc=full` so Lombok runs.

## Done in the clean-code pass (24 November 2026)

No route changed. Campaign JSON shrank back to the `CampaignResponse` shape the desktop already reads.

| Area | Change |
|---|---|
| Campaign JSON | The `fix/response-records` merge had dropped the `CampaignController` change, so campaigns were again serialized as entities (target `lastLoginAt` and organization, template `createdBy` and body). It returns `CampaignResponse` again. |
| Users | Deleting the organization's last engineer is now refused, like demoting them (`requireAnotherEngineer`). `/users/directory` returns `UserSummary`. |
| Training | Entities throw `InvalidInputException` / `ConflictException` directly, so the services no longer catch and rethrow `IllegalArgumentException`. New `TrainingRulesTest`. |
| Gmail | `GmailClients.connect` is the one place that gets a mailbox token and builds a credential-safe error message (was copied in the sender and both readers). Overloads used only by tests were removed. |
| Desktop API | One `http.ApiException`, `http.ApiErrorMessages`, `http.JsonFields` and `auth.SessionApiClient` replace the transport code copied into five API clients. Each client only declares its paths, its four error texts and its JSON mapping. Every 2xx counts as success. |
| Desktop tasks | `BackgroundTask` replaces the identical `EmployeeRequest`, `EngineerRequest` and `ManagerRequest`. |

## Done in the clean-code pass (19 November 2026)

No route, JSON shape or database column changed.

| Area | Change |
|---|---|
| Errors | Domain exceptions in `error` (`InvalidInput`, `PermissionDenied`, `NotFound`, `Conflict`) with one global `ApiExceptionHandler`. Standard Java exceptions now surface as 500 instead of a believable 4xx. |
| Campaign rules | `CampaignValidator` became `CampaignAccess` (who may act). `Campaign` checks its own status: `requireActive`, `requireDeletableBy`, `requireSingleOrganization` (was `requireScopedConfiguration`). |
| Names | `enqueue` / `sendCampaign` → `queueDeliveries`; `authorize` → `startAuthorization`; `CampaignState` → `ParticipantState`; `complete(result)` → `complete(finalOutcome)`. |
| Update access | `updateCampaign` checks `requireManager` before the template and user lookups, so a foreign manager gets 403, not 404. |
| Controller | `CampaignController` has a class-level `/campaigns` mapping, role constants and endpoints grouped by user. |
| Email | `OutgoingEmail` record replaces four string parameters; `EmailAddresses` is the one address rule. `GmailSender` throws `MessageNotSentException` or `DeliveryOutcomeUnknownException`, and the worker picks FAILED or UNKNOWN by type instead of HTTP status. A token-refresh failure is now FAILED, because nothing was sent. |
| Unused code | Removed `CampaignResult.markSent`, the test-only `Campaign(Long id, …)` constructor, `BearerAuthFilter.USER_ATTRIBUTE` and the desktop `getSession()` methods. |
| Wiring | Constructor injection with `final` fields in all controllers and `CampaignService`. |
| Gmail OAuth | `GmailOAuthService` split into the flow, `PendingAuthorizations` (single-use, expiring attempts) and `Pkce`. |
| Desktop | `Choice` → `TemplateOption`; `Person.role` is a `UserRole` (unknown roles are rejected as invalid data); manager handlers are named `…Campaign` in code and FXML. |

## Done in the package pass (27 November 2026)

No route, JSON shape or database column changed. 259 backend tests pass.

| Area | Change |
|---|---|
| Repositories | The shared `repository` package is gone: each repository sits next to its entity (`campaign`, `gmail`, `persuasion`, `template`, `training`, `user`). |
| Persuasion | `conversation` (`ReplyConversation`, `ConversationTurn`) and `config` (`AiConfigController`) merged into `persuasion`, the only feature that uses them. |
| Login | `LoginResult` (two values) replaced by `CredentialVerifier.matches`, which returns a boolean. |

## Open: needs a decision first

Each of these changes the API, the stored data or a product rule.

1. ~~Return response records instead of JPA entities~~ — done; every controller returns records.
2. ~~User and template IDs~~ — done (28 November 2026): `@SequenceOrAssignedId` takes new IDs from `users_seq` / `phishing_templates_seq`, starting at 1000 above the hand-picked rows, and keeps an ID that is already set (seed data, tests). The rules moved from the controllers into `UserService` and `TemplateService`.
3. **`CampaignOutcome.FAILED`** means "the employee clicked", while `DeliveryStatus.FAILED` means "the email was not sent". Renaming the outcome value (for example to `CLICKED_LINK`) needs an `UPDATE` of existing `campaign_results` rows.
4. ~~`GET /campaigns/{id}/summary` duplicated the campaign fetch~~ — it now returns real statistics (outcome and delivery counts plus one row per employee) for managers, and the Results screen uses it.
5. **Schema migrations.** `ddl-auto=update` cannot rename or drop columns. Flyway would make item 3 and future changes repeatable.

## Open: small, no decision needed

- `ManagerResultsController` creates `new ManagerApiClient()` itself, unlike `ManagerController`, so it cannot receive a test client the same way.
- Role checks exist in three forms: `@PreAuthorize` expressions, `CampaignAccess`, and `GmailOAuthService.requireEngineer`.
- `PUT /config/ai` stores `pollIntervalMs`, but `IncomingReplyWorker` reads its `@Scheduled` delay once at startup, so a changed interval has no effect until restart. Either drop the field from the screen or schedule the worker programmatically.
- Desktop `Constants` mixes HTTP headers, JSON keys, messages and FXML paths. Move feature-only values to the class that uses them as those files are touched.
