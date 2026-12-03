# Matrimony Application – API Endpoint List

## 1. Authentication

V1 uses email OTP and a server-side Spring Security session. The React app sends
same-origin API requests and keeps the session cookie in the browser. In
local development Vite forwards `/api` to Spring Boot. In deployment, serve
the frontend and API through the same HTTPS origin and use `index.html` as
the fallback for React routes. Preserve the public scheme and host through
the trusted reverse proxy, including for chat WebSocket upgrades. The
account screen checks the session before it shows account data.

### Browser security

- Every browser write uses the session's CSRF token, including signup and
  signup resend. Fetch `GET /api/auth/csrf` and send the returned `headerName`
  and `token` with the same cookie. A missing or invalid token returns HTTP
  403 with `CSRF_FAILED`. Fetch again after login or logout because the
  session token changes. The React app and the OTP CLI do this automatically.
- Browsers use one origin for the UI, API, and chat. Spring rejects
  cross-origin requests and preflights. Vite has cross-origin sharing
  disabled. API clients such as Postman can send requests without an Origin
  header while still keeping the session cookie and CSRF token.
- Spring Boot, Vite, and Vite preview set framing, content-type, referrer,
  resource-sharing, and device-permission headers. The frontend CSP allows
  local assets and blob photo previews. Vite development allows inline
  scripts and styles for fast refresh. Vite preview uses a stricter CSP.
  Configure your production static host to send the preview response headers
  and allow the deployment's same-origin `wss://` endpoint in `connect-src`.
- Spring sends HSTS on HTTPS responses. In deployment, enable
  `SESSION_COOKIE_SECURE=true` and send HSTS from the HTTPS edge for the
  frontend too. The session cookie is HttpOnly and uses SameSite=Lax.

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
using its account UUID. Provision that account's authenticator before promoting it.
`GET /api/admin/session` verifies admin access.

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
| POST   | `/api/auth/signup`          | Anyone with a CSRF token          |
| POST   | `/api/auth/verify-otp`      | Pending signup with a CSRF token   |
| POST   | `/api/auth/resend-otp`      | Anyone with a CSRF token          |
| GET    | `/api/auth/csrf`            | Anyone                            |
| POST   | `/api/auth/login`           | Anyone with a CSRF token          |
| POST   | `/api/auth/login/verify-otp` | Anyone with a login OTP and CSRF token |
| GET    | `/api/auth/session`         | Logged-in user                    |
| POST   | `/api/auth/logout`          | Current session with a CSRF token |

### First signup

Verifying the signup email code activates the member account and opens an
authenticated session. The browser then opens the profile setup page.
API clients should keep the replacement session cookie from the successful
HTTP 204 response and fetch a fresh CSRF token for later writes.

### Administrator sign-in

The administrator's verified email OTP returns HTTP 202 with
`{"next":"ADMIN_TOTP"}`. This is a five-minute challenge, not an authenticated
session. Fetch a new CSRF token with the same cookie and post
`{"code":"123456"}` to `/api/auth/admin/verify-totp`. A successful response
opens an admin session. Five rejected attempts close the challenge, and
PostgreSQL prevents reuse of an accepted authenticator time step.

To provision an administrator, first complete signup and copy the active
account UUID. Generate a unique secret on your own terminal:

```sh
python3 -c 'import base64,secrets; print(base64.b32encode(secrets.token_bytes(20)).decode())'
```

Add it to the administrator's authenticator app as a time-based key
(SHA-1, six digits, 30 seconds). Set `ADMIN_TOTP_SECRETS` in the backend run
environment to `ACCOUNT_UUID=BASE32_SECRET`. For multiple admins use
comma-separated entries with a different secret for each account. Keep
values out of Git and logs. Set the role in PostgreSQL using the account UUID:
`UPDATE accounts SET role = 'ADMIN' WHERE id = '<account-uuid>' AND status = 'ACTIVE';`.
Restart the backend, then sign in again and open `/admin/review`.

### Terminal OTP testing

With Spring Boot and IPv4 Mailpit running, the local Python CLI can request a
code, read the matching mail, and verify it with the same session cookie.
Use fake addresses. A code is valid for 10 minutes. The 60-second delay only
controls when another code can be sent.

```sh
python3 scripts/otp_cli.py signup --email otp-cli@example.com --accept-notice --confirm-marriage-intent
python3 scripts/otp_cli.py login --email otp-cli@example.com
```

Use `--verify-only` when the latest code for that email and purpose is already
in Mailpit. Signup and login can use `--cookie-jar` with a new path to keep the session
for later curl requests. This session is separate from the browser's session.
Keep the file private and outside the project.

## 2. Profiles and Preferences

| Method | Endpoint              | Access        |
|--------|-----------------------|---------------|
| GET    | `/api/profiles/me`    | Profile owner |
| POST   | `/api/profiles/me`    | Signed-in member without a profile |
| PUT    | `/api/profiles/me`    | Profile owner |
| POST   | `/api/profiles/me/submit` | Profile owner |
| POST   | `/api/profiles/me/confirm-review` | Profile owner |
| GET    | `/api/preferences/me` | Profile owner |
| PUT    | `/api/preferences/me` | Profile owner |
| GET    | `/api/account/me/contact-number` | Signed-in member |
| PUT    | `/api/account/me/contact-number` | Signed-in member |
| POST   | `/api/photos`         | Profile owner |
| DELETE | `/api/photos/{id}`    | Photo owner   |

Profile creation returns 201. Updates replace the submitted profile details and
return 200. Both writes require the session cookie and a CSRF token. The
backend uses the session account ID for ownership. GET and PUT return 404 if
the caller has no profile, and a second POST returns 409.

Required profile fields are `fullName`, `gender` (`FEMALE` or `MALE`),
`dateOfBirth` (ISO date), `maritalStatus`, `heightCm`, `city`, `education`, and
`occupation`. `annualIncome` and `aboutMe` are optional. New profiles start as
drafts. Photos and partner preferences belong to their own endpoints.
Age is evaluated using the date in Asia/Kolkata, with minimums of 18 for
`FEMALE` and 21 for `MALE`. An ineligible date gets a 400 error under
`fieldErrors.dateOfBirth`. The profile form also checks the birth date
as you enter it. Profile and preference heights use whole centimeters from
50 to 275. Profile text fields reject phone numbers (including common English
and Tamil digit words), email addresses, links, and social handles.
The response identifies the field to edit.

The preferences API accepts optional partner gender, age and height bounds,
city, education, and marital status. Blank choices mean no preference. PUT
creates or replaces the signed-in member's preferences after they confirm
their submitted profile, and GET returns 404 until preferences exist. Related numeric bounds
are validated together. The React screens are at /profile and /preferences.

### Private contact number

On the profile page, use **Save contact number** to add or replace an optional
number. Enter a 10-digit Indian number or include a country code.
`PUT /api/account/me/contact-number` accepts `contactNumber` and requires a member
session and CSRF token. PostgreSQL stores the encrypted value in
`account_private.contact_number_encrypted`. The GET endpoint returns only
`hasContactNumber`. The member profile and search responses contain no phone
number.

### Private photo uploads

`POST /api/photos` takes multipart form data with a `file` part. Use a
signed-in member's session cookie and a CSRF token. The member needs a
profile. The backend checks the actual file contents, accepts JPEG or PNG
only, and limits uploads to 5 MiB and 12 megapixels. It rebuilds the image
from decoded pixels, stripping EXIF/GPS and other original metadata.

The response includes the photo ID, actual content type, pending approval
status, and upload time. PostgreSQL keeps the photo record and private
storage key. The image bytes go to the object bucket. The API does not
return a storage key or a public URL.

For a local test, start an S3-compatible server such as MinIO and create
a private bucket named `matrimony-private-photos` with anonymous access
disabled. Set `PHOTO_S3_ACCESS_KEY` and `PHOTO_S3_SECRET_KEY` in the backend
run environment using credentials allowed to write and delete objects in
that bucket. Defaults are `PHOTO_S3_ENDPOINT=http://127.0.0.1:9000`,
`PHOTO_S3_REGION=us-east-1`, and `PHOTO_S3_BUCKET=matrimony-private-photos`.
Restart Spring Boot, then in Postman use **Body → form-data** and set
`file` to type **File**. After a successful upload, pgAdmin's
`public.photos` shows the metadata row. The bucket console shows the image.
If local uploads return `PHOTO_STORAGE_UNAVAILABLE`, check that MinIO is
running and `http://127.0.0.1:9000/minio/health/ready` responds with HTTP 200.
If your local setup includes `.local-photo-storage/start.py`, run it with
Python from the directory containing `.local-photo-storage` and keep it running
alongside Spring Boot.

New uploads include the sanitized original and two private JPEG derivatives:
a blurred, watermarked preview and a clearer watermarked review copy.
`GET /api/photos` lists the owner's photos with two-minute preview links.
Links require a signed-in session for the requesting account. Administrators
can view the review copy through the moderation queue. The API never serves
the original. Legacy uploads get an on-demand derivative from their private
original. The bucket credentials need read access as well as write and delete.

Members fill in their profile and choose a photo on `/profile`. **Submit
profile for review** stores the details, uploads the selected photo, and
calls `POST /api/profiles/me/submit` to mark the profile pending. Submission
requires a photo with pending or approved status. **Save profile** then
calls `POST /api/profiles/me/confirm-review`, unlocking the partner preferences
form. The owner profile response includes `approvalStatus` and `reviewConfirmed`.
Saving preferences ends with a confirmation and a link to the account page.
The old `/photos` URL redirects to the photo card.

Administrators review pending photos and profiles at `/admin/review`. Profile
approval requires the member's saved preferences, profile confirmation,
and an approved photo. Rejection requires a reason. Profile edits return the
profile to draft and require a new submission and confirmation.

Admin routes include `GET /api/admin/photos/pending`,
`GET /api/admin/profiles/pending`, `PATCH /api/admin/photos/{id}`,
`PATCH /api/admin/profiles/{id}` and `GET /api/admin/audit`.
Both PATCH requests accept `status` (APPROVED or REJECTED) and an optional
`reason` for approval. Login verification and moderation outcomes are recorded
in PostgreSQL without storing codes or secrets.

## 3. Search and Interests

| Method | Endpoint                  | Access            |
|--------|---------------------------|-------------------|
| GET    | `/api/search`             | Approved member   |
| GET    | `/api/profiles/{id}`      | Approved member   |
| POST   | `/api/interests`          | Approved member   |
| GET    | `/api/interests/received` | Approved member   |
| GET    | `/api/interests/sent`     | Approved member   |
| PATCH  | `/api/interests/{id}`     | Interest receiver |

### Profile search

Use the existing member session to call `GET /api/search`. Both your profile
and the profiles returned must be approved, and their accounts must be active
members. Your own profile is excluded.

Searches (including pagination) have a default budget of 30 requests per
minute. Viewing other members' profiles has a separate budget of 60 requests
per minute, including requests for unavailable profiles. The PostgreSQL
counter is shared by all sessions for that account. The budgets reset
independently one minute after the first request in each window. Excess
requests return HTTP 429, `RATE_LIMITED`, and `Retry-After` in seconds.
The search and profile screens display the countdown and enable **Try again**
when it ends. For a local test, set `SEARCH_RATE_LIMIT_PER_MINUTE` or
`PROFILE_VIEW_RATE_LIMIT_PER_MINUTE` to a smaller positive value in the
backend run environment and restart Spring Boot.

Optional filters are `gender` (`FEMALE` or `MALE`), `minAge` and `maxAge`
(18–150), `minHeightCm` and `maxHeightCm` (50–275), `city`, `education`, and
`maritalStatus`. Bounds are inclusive. Text filters match the full value
regardless of case. Specify any filters you want to apply in the request.

For example, `GET /api/search?city=Chennai&minAge=25&maxAge=35&size=20` returns
a `profiles` array of summaries with profile ID, name, gender, age, marital
status, height, city, education, and occupation. Results are ordered by
profile creation time, newest first. The default page size is 20 and the
maximum is 50. Repeat the same filters and pass the returned `nextCursor` as
`cursor` to get the next page. A null cursor marks the last page.

Each result includes a `matchScore` from 0 to 100 based on the signed-in
member's saved partner preferences. Gender, age range, height range, city,
education, and marital status count equally when set. An unset criterion
does not count. The score is the percentage of configured criteria that
match, rounded to a whole number. If none are set, `matchScore` is null.
Scores are calculated when you search. Filters and newest-first ordering
continue to control which results appear on each page.

The member screens are `/search`, `/profiles/{id}`, and `/interests`.
`GET /api/profiles/{id}` returns a `profile` summary, `aboutMe`, and any
interest between the viewer and that profile. The summary includes age and
the viewer's match score. Private contact details and exact birth dates are
excluded.

### Interests

`POST /api/interests` accepts `{"profileId":"<receiver-profile-id>"}` and
creates a pending interest. Both profiles must be approved active members.
PostgreSQL allows only one interest per profile pair in either direction,
and rejects self-interest. Duplicates return 409. The receiver can respond
once through `PATCH /api/interests/{id}` with `{"status":"ACCEPTED"}` or
`{"status":"DECLINED"}`. Writes require CSRF. The sent and received lists use
the current member's session and display the other member's profile summary
and interest status.

A new interest emails the recipient after PostgreSQL commits the request.
The email links to the protected Received tab, which opens after sign-in.
The application uses the existing SMTP settings and `SMTP_FROM`. Set
`MATRIMONY_FRONTEND_URL` to the frontend origin for email links. Local links
default to `http://localhost:5173`, and local emails appear in Mailpit.
An SMTP failure is logged and the saved interest stays visible in the UI.

Run the 10,000-profile index benchmark with
`psql -X -d <local-test-database> -f scripts/benchmark_profile_search.sql`
from the repository root. It compares query plans before and after V10
using a separate schema and rolls back the schema and all generated rows.

## 4. Chat

| Method | Endpoint                   | Access                     |
|--------|----------------------------|----------------------------|
| GET    | `/api/chats`               | Approved member            |
| GET    | `/api/chats/{id}/messages` | Accepted chat participants |
| POST   | `/api/chats/{id}/messages` | Accepted chat participants |
| WS     | `/api/chats/{id}/socket`   | Signed-in accepted chat participants |

The chat ID is the accepted interest ID. Both participants need active
member accounts and approved profiles. The WebSocket uses the existing
session cookie and requires the app's origin. The backend checks the
session and pair before opening the socket and on each message.

The **Chats** page lists available conversations. **Open chat** also
appears on accepted interests. The message list returns up to 50 items
and a `nextBefore` cursor for loading older messages. REST and socket
writes both accept `{"id":"<new-message-uuid>","text":"Hello"}`. REST
writes require CSRF. Retrying the same message ID and text returns the
saved message. Socket responses include a `message` or an `error` event.
Each message passes the shared contact filter before it is stored or
delivered. The filter blocks phone numbers, email addresses, links and
social handles it detects. The socket broadcasts only committed messages.

## 5. Safety

| Method | Endpoint          | Access           |
|--------|-------------------|------------------|
| POST   | `/api/blocks`     | Logged-in member |
| POST   | `/api/reports`    | Logged-in member |
| DELETE | `/api/account/me` | Account owner    |

Both safety endpoints require an active, approved member and CSRF. Each
takes a `profileId` UUID. `POST /api/blocks` returns 204 and can be retried.
A block hides both profiles from each other in search, profile details,
interests and chats. It also closes an open chat connection for both parties.
Existing interest and message records are retained.

`POST /api/reports` takes a `reason` of `HARASSMENT`, `SPAM`,
`INAPPROPRIATE_CONTENT`, `FAKE_PROFILE` or `OTHER`. An optional
`description` can have up to 1,000 characters. It returns 201. An already
open report by the same reporter about the same profile returns 409.
Reporting and blocking are separate actions.

### Delete your account

`DELETE /api/account/me` requires a signed-in session, CSRF, and the JSON
body `{"confirmation":"DELETE"}`. The backend takes the account ID from
the session and returns 204 after the database transaction and sign-out.
Other sessions for the account lose access and open chats close. A fresh
signup with the same email creates a new account.

The database removes the account, private contact data, profile, related
consents and OTPs, preferences, photo metadata, interests and messages,
blocks, reports and audit rows targeting erased records. Unrelated audit
rows remain. A durable photo erasure job purges all stored versions of
originals and derivatives under the profile's private storage prefix.
The job retries storage failures. The object-storage identity needs
`s3:ListBucketVersions`, `s3:DeleteObjectVersion`, and `s3:DeleteObject`
for the photo bucket. Previously delivered email and independent access
logs follow their own retention. If a deleted admin had a TOTP entry,
the operator can remove the obsolete mapping from their deployment configuration.

The React routes `/privacy`, `/terms` and `/grievance` are readable without
a session and are linked in the footer. Set `VITE_GRIEVANCE_EMAIL` in
`frontend/.env.local` or in the frontend build environment to display the
public grievance email. Restart Vite locally or rebuild in deployment
after changing it.

## 6. Admin

| Method | Endpoint                      | Access|
|--------|-------------------------------|-------|
| GET    | `/api/admin/session`          | Admin |
| GET    | `/api/admin/profiles/pending` | Admin |
| PATCH  | `/api/admin/profiles/{id}`    | Admin |
| GET    | `/api/admin/reports`          | Admin |
| GET    | `/api/admin/reports/{id}`     | Admin |
| PATCH  | `/api/admin/reports/{id}`     | Admin |

The Reports screen uses `GET /api/admin/reports?status=OPEN` by default
and `status=REVIEWED` for resolved reports. `PATCH` with CSRF marks a
report reviewed, records who reviewed it and when, and writes one
`MEMBER_REPORT_REVIEWED` entry in the existing admin audit log.

**Important access rules:**
- Only approved members can search other profiles.
- Only the owner can edit their own profile.
- Only the receiver can accept or decline an interest.
- Chat is permitted only after mutual interest acceptance.
- Parents can manage profiles only with the member's consent and authorized permissions.
- Admin endpoints require admin authorization.


## 7. Browser and private API tests

### Browser journey

The browser suite creates two disposable members and one disposable admin.
It verifies signup codes through Mailpit, submits two photos and profiles,
saves preferences, signs the admin in with email and authenticator codes,
approves the profiles, sends and accepts an interest, and exchanges live
messages. The suite also checks guest redirects, rejects socket requests
from a guest or admin and from a member with a pending interest, and
confirms that contact information stays out of chat history.

With Java, Node, Python 3, PostgreSQL command-line tools, Mailpit, and MinIO
installed, run from the frontend directory:

```sh
npm ci
npx playwright install chromium
npm run test:e2e
```

To use installed Google Chrome and watch the browser, run
`MATRIMONY_E2E_BROWSER_CHANNEL=chrome MATRIMONY_E2E_HEADED=1 npm run test:e2e`.
The runner creates its own database, photo bucket, mail inbox and local
ports, then stops the test services on exit. If the executables are in
different locations, set `MATRIMONY_E2E_PG_BIN` to the local PostgreSQL bin
directory, `MATRIMONY_E2E_MAILPIT` to the Mailpit binary, or
`MATRIMONY_E2E_MINIO` to the MinIO binary.

### Private API access

`PrivateApiAccessIntegrationTest` inventories the actual Spring API
mappings. Every private controller route rejects anonymous access. The
member and admin role boundaries, ownership of profile and account data,
photo links, interest recipients, chat participants, blocks, reports,
logout, and deletion have dedicated assertions. From the frontend directory,
run `npm run test:access`. This starts an isolated PostgreSQL database and
runs the six access checks. This suite uses Spring's test client and does not
start a browser, mailbox, or object storage.

## 8. Security scanning and dependency updates

See [Security checks](security/README.md) for the local ZAP report and
GitHub Dependabot setup.
