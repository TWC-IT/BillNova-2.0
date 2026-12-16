# BillNova: bug-fix log

## Security
1. **Reset-token = access-token.** A password-reset JWT is signed with the access key and was accepted by `JwtAuthFilter` as a login (principal `null`, role `ROLE_null`). Reset tokens now carry a `purpose` claim and `validateAccessToken` rejects them.
2. **Any access token could reset a password** (`validateForgotPasswordToken` did not check the purpose). Fixed.
3. **Reset tokens were reusable for 15 min.** They now embed a fingerprint of the current password hash, so they die once the password changes.
4. Password reset now also clears lock-out and revokes all refresh tokens.
5. `forgot-password` revealed which usernames exist (404). It now answers identically.
6. Refresh-token hash was written to the debug log. Removed.
7. Admin e-mail HTML now escapes the username / URL.
8. `logout` required a valid access token, so an expired session could never log out (cookie stayed). `/logout` is now public (it only uses the refresh cookie).

## Auth / login
9. **Account lock-out never worked**: `recordFailure`/`recordSuccess` mutated detached entities outside a transaction (`@Transactional` on private methods does nothing). They now `save()`.
10. Locked accounts were reported as "bad credentials" (user-details threw `UsernameNotFoundException`); each attempt also extended the lock. Now `LockedException` (HTTP 423) and no extension.
11. `refresh` response lacked `username`.
12. Mail sender was field-injected next to constructor injection; now constructor-injected. Typo in disabled-account message fixed.

## Error handling / API
13. **`BusinessException`, `ResourceNotFoundException`, `DuplicateResourceException` had no handler**: every business error was a logged HTTP 500. Now 422 / 404 / 409. Also added handlers for optimistic-lock (409), data-integrity (409, no SQL leaked) and `ConstraintViolationException` (400).
14. `IllegalArgumentException` / `IllegalStateException` thrown by services (HTTP 500) are now `BusinessException`.
15. `ResourceNotFoundException` produced messages like "Project not found with id:  not found with value: x".
16. **`PageResponse.totalElements` was the size of the current page** (and `int`). Now the real total (`long`).
17. List endpoints accepted any `sortBy` (500 on unknown column), negative pages and unlimited `size`. New `PageableFactory` whitelists sort fields and clamps paging (also applied to the new `/payments` list).

## Data / persistence
18. **`BaseEntity.version = 0L`** made Spring Data call `merge()` instead of `persist()` for new rows, so the instance returned to the caller never received its id. Now `null`.
19. **Change order delete was a hard `delete()`**; the FK `ON DELETE CASCADE` wiped its invoices and allocations. Now a soft delete, blocked while invoices exist.
20. Unique e-mail constraints on clients/contacts also covered soft-deleted rows (cannot re-add a deleted client). New migration **V9** uses partial unique indexes (`WHERE is_deleted = FALSE`).
21. Duplicate e-mail check was not case-normalised and missing on update; contact creation did not verify the client (FK error 500).
22. Deleting a client / contact that projects reference broke every project listing (404). Delete is now blocked, client delete cascades soft-delete to its contacts.
23. Project listing failed completely if one client was missing; now shows `-`.
24. `getAllByClientId` rows had no `id`.
25. Free text was lower-cased (project/client/template names, descriptions, **template HTML**). Lower-casing template content turned `${clientName}` into `${clientname}` so PDFs rendered blank. Removed everywhere (e-mail stays lower-cased).
26. `TemplateService.update`: NPE when name/content omitted, false "duplicate" when saving a template under its own name, stale entity after `demoteCurrentDefault()` (clearAutomatically).

## Money logic
27. Draft change-order edits changed the project total, and issuing added the amount again. Deleting a draft CO subtracted an amount that was never added. Total now only moves when a CO is issued/deleted-while-issued.
28. Changing a project's contract amount did not update `totalAmount`; the "already invoiced" guard counted change-order and LOST invoices.
29. LOST invoices still counted as billed (could not re-bill); payments were accepted on LOST invoices; reversing a payment on a LOST invoice turned it back into ISSUED.
30. `Project.amountReceived`, `ChangeOrder.receivedAmount`, `ChangeOrder.invoicedAmount` and `Payment.unallocatedAmount` were never maintained. Now kept in sync (CO flips to PAID / back to ISSUED).
31. `amount.equals(BigDecimal.ZERO)` let `0.00` and negative payments through.
32. Deleting a payment removed allocations via orphan-removal while the payment was only soft-deleted (cascade conflict). Allocations are now soft-deleted and ignored by dashboards / PDFs.
33. `InvoiceService.update`: NPE when `status` omitted; `invoiceDate` ignored.
34. Invoice list did 2 queries per row (N+1); now 2 per page.
35. Missing validation: change-order amount (wrong message "Project id is required"), update amounts, negative contract amounts.

## PDF
36. `assert client != null` -> NPE for removed clients; `findById(null)` for base-contract invoices; new `SpringTemplateEngine` per request; contact fields never set; company name/address/GST/phone were hard-coded placeholders (now `app.company.*`).

## Config / repo hygiene
37. **`server:` block was nested under `spring:`** (port, compression, graceful shutdown silently ignored). Moved to top level.
38. `spring.dotenv` is not a Spring Boot feature; replaced with `spring.config.import: optional:file:.env[.properties]`.
39. Nested `@Valid` missing on `Security.jwt` (JWT secret length never validated).
40. Hard-coded `localhost:5173` reset URL and admin e-mail are now env-overridable. `env.example` completed.
41. `logs/*.log` were committed; removed and git-ignored. Unused iText 5 (AGPL) dependency removed. `javax.swing` import removed from `UserRepository`.

## Needs your decision (not changed)
* `DashboardResponse.totalNonInvoicedAmount` is filled with *pending payment* (invoiced - paid), not "non-invoiced". Rename or recompute?
* Templates are Thymeleaf evaluated from DB content: only trusted admins should be able to edit them (template injection risk).
* Rate limiting is configured (`requests-per-minute`) but not implemented.
* Refresh cookie is `SameSite=Lax`: if the frontend ever lives on a different site than the API, the cookie will not be sent.
* `DashboardService.getDashboard` loads all payments/projects into memory; use aggregate queries when data grows.
* No endpoint moves a project DRAFT -> ONGOING -> COMPLETED.

## Payments & invoicing: second pass (patch 0006)
42. Invoice list paged unstably (`ORDER BY invoice_date` only): rows with the same date could repeat or vanish between pages. Now `invoice_date DESC, created_at DESC, id DESC`.
43. `%` / `_` typed in the invoice search matched everything; now literal.
44. A LOST invoice that still carried payments could be deleted, orphaning the payments. Deleting any invoice with live (non-reversed) allocations is now blocked.
45. `billingStatus` was written once at creation: after a sibling invoice was lost/deleted the remaining one stayed FULL_AND_FINAL. Recomputed for the whole billing target after create/update/delete/lost.
46. Single-invoice response had no paid/remaining amount, billing status, client or project name. Added (`amountPaid`, `remainingAmount`, `billingStatus`, `clientId`, `changeOrderId`, names).
47. Payment allocations were totalled unrounded (10.004 + 10.004 > 20.00) but stored rounded; now compared rounded.
48. `PaymentResponse` now returns `unallocatedAmount`; `metaData` limited to 255 chars (DB column) with a 400 instead of a database error.
49. PDF download is named after the invoice number (`INV-2026-012.pdf`) instead of its UUID.
50. Error responses are always `application/json`, so a failed `Accept: application/pdf` request returns the real 422 message instead of HTTP 500 (patch 0005).

### Known gaps, not changed (need a product decision)
* No idempotency on `POST /payments`: a double-click can record a partial payment twice.
* A payment's unallocated remainder can never be allocated later; there is no "payments of an invoice" endpoint.
* `paymentDate` can be in the future or before the invoice date.
* Dashboard "invoiced" excludes LOST invoices, project "invoicedAmount" includes them (reported separately as `totalLostAmount`).
* Invoice numbers use the year of today, not of `invoiceDate`.
