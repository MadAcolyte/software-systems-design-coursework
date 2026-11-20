# Refactoring notes

Updated 19 November 2026. The plan written on 18 November is complete or superseded: update endpoints use the path ID, `TemplateRepo` uses `Long`, campaign changes lock the row, targets are checked against the organization, login returns one result, and the manager decoder, date helpers, shared fixtures and loopback test server exist. This file now lists what changed in the latest clean-code pass and what is still open.

Verification after the last change: `.\mvnw.cmd clean test` passed with 161 backend and 36 desktop tests. With JDK 23 or newer, add `-Dmaven.compiler.proc=full` so Lombok runs.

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

## Open: needs a decision first

Each of these changes the API, the stored data or a product rule.

1. ~~Return response records instead of JPA entities~~ — done on branch `fix/response-records`: `CampaignResponse`, `TemplateResponse`, `UserResponse` and the small `UserSummary` / `TemplateSummary`. Campaign responses no longer carry `organization`, target `lastLoginAt`, or the template body; templates return `createdById` instead of a nested user.
2. **User and template creation.** Clients choose the IDs (`existsById` then persist, which races), and `POST /users` accepts a `passwordHash`. Decide on server-generated IDs, accepting a plain password hashed by `PasswordHasher`, and whether `UserService` / `TemplateService` should own this, as `CampaignService` does for campaigns.
3. **`CampaignOutcome.FAILED`** means "the employee clicked", while `DeliveryStatus.FAILED` means "the email was not sent". Renaming the outcome value (for example to `CLICKED_LINK`) needs an `UPDATE` of existing `campaign_results` rows.
4. **`GET /campaigns/{id}/summary`** returns the same campaign as `GET /campaigns/{id}` with stricter roles. Give it a real summary or remove it. `ManagerApiClient.summary` wraps it, but no desktop screen calls that method.
5. **Schema migrations.** `ddl-auto=update` cannot rename or drop columns. Flyway would make item 3 and future changes repeatable.

## Open: small, no decision needed

- `ManagerResultsController` creates `new ManagerApiClient()` itself, unlike `ManagerController`, so it cannot receive a test client the same way.
- Role checks exist in three forms: `@PreAuthorize` expressions, `CampaignAccess`, and `GmailOAuthService.requireEngineer`.
- Repositories live in a shared `repository` package while everything else is grouped by feature. Moving `CampaignRepo` into `campaign` and so on would match the rest.
- Desktop `Constants` mixes HTTP headers, JSON keys, messages and FXML paths. Move feature-only values to the class that uses them as those files are touched.
