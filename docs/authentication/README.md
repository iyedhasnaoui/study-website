# Authentication module

The authentication flow is deliberately split into the same layers used by the rest of the Spring application.

## REST endpoints

| Method | Path | Purpose | Authentication |
| --- | --- | --- | --- |
| `POST` | `/api/auth/register` | Store a pending registration and queue a verification email; always return the same 202 message for valid details. | Public |
| `POST` | `/api/auth/verify-email` | Verify the single-use email token and registration password; activate a new account with only `USER`. | Public, email/password proof |
| `POST` | `/api/auth/login` | Check the email and password, then issue a random bearer token with a 24-hour expiry. | Public |
| `DELETE` | `/api/auth/session` | Delete the current token and sign the user out. | Bearer token |
| `DELETE` | `/api/users/me` | Delete an empty account after removing its sessions and roles. | Bearer token |

## Responsibilities

- `controller/auth/AuthController` maps the register, login and logout HTTP requests.
- `controller/user/UserAccountController` maps deletion of the authenticated user's own account.
- `dto/auth` contains the validated JSON request and safe response shapes. Passwords and password hashes never appear in responses.
- `service/auth/AuthService` owns registration and credential checks.
- `service/auth/EmailVerificationService` stores pending registrations, verifies proof, activates users, and removes expired registrations.
- `service/auth/VerificationOutbox` persists encrypted verification tokens atomically with registration and retries failed or interrupted delivery.
- `service/auth/VerificationMailer` uses configured SMTP after commit; a scheduled worker recovers durable pending mail.
- `service/auth/AuthTokenService` creates tokens, stores only their SHA-256 hashes and resolves valid sessions.
- `security/BearerTokenAuthenticationFilter` reads the `Authorization: Bearer ...` header and creates the Spring Security principal.
- `model/AuthSession` and `repository/AuthSessionRepository` persist revocable login sessions.
- `controller/ApiExceptionHandler` turns validation and authentication failures into consistent JSON errors.

The React client stores the current session in `sessionStorage`, automatically sends the bearer token and real user ID, and removes the local session after logout.

New signup no longer signs in automatically. The client displays a check-your-inbox message, and the email link opens a confirmation page requiring the password chosen at signup. Existing accounts keep working. See [Email verification setup and security](../SECURITY_DEPLOYMENT_REPORT.md#4-configure-and-verify-email-delivery) for SMTP settings, the optional local inbox, schema migration, expiry, retries, and API changes.

## Development administrator promotion

With the `dev` profile active, `POST /api/dev/promote/{userId}` requires a valid bearer token for an existing administrator. Anonymous callers receive 401 and ordinary users receive 403. The controller also verifies the caller's current ADMIN role in the database before looking up or modifying the target account. The endpoint remains unavailable outside the dev profile.

The first administrator must be provisioned by a trusted operator directly in the database; public registration continues to assign only USER. Subsequent promotions can use the existing endpoint and retain the same success response and duplicate-role handling.

For local PostgreSQL bootstrap, confirm the intended registered account's ID and run the following through a trusted database session, replacing `123` with that ID:

```sql
INSERT INTO user_roles (user_id, role)
SELECT id, 'ADMIN' FROM users WHERE id = 123
ON CONFLICT (user_id, role) DO NOTHING;
```

This is an operator procedure, not an application endpoint or an automatic startup action.

## Durable email delivery deployment

Apply [verification-outbox-schema.sql](verification-outbox-schema.sql) as schema owner and grant runtime table DML before deployment. Set `VERIFICATION_OUTBOX_KEY` in the backend environment to a persistent Base64-encoded random 32-byte secret, shared across replicas. Missing/invalid keys prevent startup; keep the key across restarts, protect it separately from database backups, and never use the test key. Tokens are encrypted with AES-256-GCM while queued; pending enrollment retains token hashes only.

SMTP failure, an executor full queue, and restart no longer discard committed mail. Due rows retry with backoff until the original 24-hour expiry, then are cleaned up. Delivery is at least once: a crash after SMTP acceptance but before database commit can cause a duplicate. Actual inbox delivery and a PostgreSQL/restart recovery test remain deployment checks. See the [deployment report](../SECURITY_DEPLOYMENT_REPORT.md) for migration, key rotation, monitoring, and rollback details.
