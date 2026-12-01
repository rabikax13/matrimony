# Matrimony Application – API Endpoint List

## 1. Authentication

V1 uses email OTP and a server-side Spring Security session. The React app sends
same-origin API requests, keeps the session cookie in the browser, and fetches
a CSRF token for login, verification, and logout. In local development Vite
forwards `/api` to Spring Boot. In deployment, serve the frontend and API
through the same HTTPS origin, with SPA fallback to `index.html` for
`/signup`, `/login`, and `/account`. The account screen checks the session
before it shows account data.

Signup requires `email`, `consentAccepted: true`,
`marriageIntentConfirmed: true`, and `consentVersion: "signup-v1"`.
The signup notice explains that the email is used for verification and
sign-in, and that signup IP and access logs are kept for security. Missing or
false confirmations produce field errors. Signup saves the notice version,
both confirmations, the server timestamp, and the observed IP. Old accounts
keep their existing data without a backfilled consent record.

Spring Boot writes daily access logs under `matrimony-backend/logs/access/`
when launched from the backend directory. Set `MATRIMONY_ACCESS_LOG_DIR` to an
absolute path for deployment. Logs record IP, timestamp, method, URL path,
status, and duration without query strings, request bodies, or headers. Local
files rotate daily and are retained for up to 365 days. Keep this directory on
persistent, restricted storage in deployment. If a proxy sits in front of the
app, the logged and stored IP is the immediate peer unless trusted proxy
configuration supplies the verified client address.

Public signup always creates a `MEMBER`. An operator can provision an
`ADMIN` by changing the role of an existing verified account in the database
using its account UUID. The account must sign out and sign in again to acquire
the new role. `GET /api/admin/session` verifies admin access.

Each client IP shares one limit of 10 requests per minute across signup,
login and signup resend, and a separate limit of 30 requests per minute across
signup and login verification. The API returns HTTP 429 with a `Retry-After`
header. Code requests return a generic HTTP 202 with a 60-second resend hint in
`Retry-After`. This allows the interface to display the cooldown without
revealing whether an account exists. After the cooldown, resending replaces
the previous code. Signup can resume for a pending email after the cooldown.
Login codes are sent only to accounts with a verified email.
Five wrong attempts invalidate a code.

For local testing, use the IPv4 Mailpit inbox at `http://127.0.0.1:8025` when
SMTP points to `127.0.0.1:1025`. Use the newest email for the displayed
address and the current action (signup verification or login).
The IP limits are held in memory per backend process. When deploying behind a
proxy, enforce client-IP limits at the trusted edge or configure the backend to
receive the verified client address. Do not trust client-supplied forwarding
headers.

| Method |            Endpoint         | Access                            |
|--------|-----------------------------|-----------------------------------|
| POST   | `/api/auth/signup`          | Anyone                            |
| POST   | `/api/auth/verify-otp`      | Anyone with pending signup        |
| POST   | `/api/auth/resend-otp`      | Anyone with pending signup        |
| GET    | `/api/auth/csrf`            | Anyone                            |
| POST   | `/api/auth/login`           | Anyone with a CSRF token          |
| POST   | `/api/auth/login/verify-otp` | Anyone with a login OTP and CSRF token |
| GET    | `/api/auth/session`         | Logged-in user                    |
| POST   | `/api/auth/logout`          | Logged-in user with a CSRF token  |

## 2. Profiles and Preferences

| Method | Endpoint              | Access        |
|--------|-----------------------|---------------|
| GET    | `/api/profiles/me`    | Profile owner |
| PUT    | `/api/profiles/me`    | Profile owner |
| PUT    | `/api/preferences/me` | Profile owner |
| POST   | `/api/photos`         | Profile owner |
| DELETE | `/api/photos/{id}`    | Photo owner   |

## 3. Search and Interests

| Method | Endpoint                  | Access            |
|--------|---------------------------|-------------------|
| GET    | `/api/search`             | Approved member   |
| GET    | `/api/profiles/{id}`      | Approved member   |
| POST   | `/api/interests`          | Approved member   |
| GET    | `/api/interests/received` | Approved member   |
| GET    | `/api/interests/sent`     | Approved member   |
| PATCH  | `/api/interests/{id}`     | Interest receiver |

## 4. Chat

| Method | Endpoint                   | Access                     |
|--------|----------------------------|----------------------------|
| GET    | `/api/chats`               | Approved member            |
| GET    | `/api/chats/{id}/messages` | Accepted chat participants |
| POST   | `/api/chats/{id}/messages` | Accepted chat participants |

## 5. Safety

| Method | Endpoint          | Access           |
|--------|-------------------|------------------|
| POST   | `/api/blocks`     | Logged-in member |
| POST   | `/api/reports`    | Logged-in member |
| DELETE | `/api/account/me` | Account owner    |

## 6. Admin

| Method | Endpoint                      | Access|
|--------|-------------------------------|-------|
| GET    | `/api/admin/session`          | Admin |
| GET    | `/api/admin/profiles/pending` | Admin |
| GET    | `/api/admin/profiles`         | Admin |
| PATCH  | `/api/admin/profiles/{id}`    | Admin |
| GET    | `/api/admin/reports`          | Admin |
| GET    | `/api/admin/reports/{id}`     | Admin |

**Important access rules:**
- Only approved members can search other profiles.
- Only the owner can edit their own profile.
- Only the receiver can accept or decline an interest.
- Chat is permitted only after mutual interest acceptance.
- Parents can manage profiles only with the member's consent and authorized permissions.
- Admin endpoints require admin authorization.