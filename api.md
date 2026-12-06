# Matrimony Application – API Endpoint List

## Interactive Swagger docs

Open [Swagger UI](http://127.0.0.1:8080/api/docs) after starting Spring Boot with
`MATRIMONY_API_DOCS_ENABLED=true`. The JSON schema is at `/api/openapi`.
Follow the [local setup guide](README.md) to start PostgreSQL and the backend.
The docs default to off and are intended for local testing.

1. Open **Authentication → Request a login code**, choose **Try it out**, and
   replace the sample email with a verified demo account such as
   `demo.ananya.v2@example.test`. New accounts can use **Start signup** instead.
2. Copy the newest code from [local Mailpit](http://127.0.0.1:8025/).
   Execute the matching verification endpoint with your real code. For an admin
   account, complete the authenticator step too.
3. Execute **Check your current session and role**. Keep using the same browser so
   it sends your sign-in cookie. Swagger fetches the CSRF token before writes.
4. Open an endpoint and edit its example. Replace UUID placeholders with real IDs
   from the relevant list or search response. Choose a file for photo uploads.
   Try the WebSocket from the app's chat page.

Use a disposable account for deletion and other mutations. The displayed JSON
values are examples for testing. The server still validates input and checks
membership, plan, ownership, and admin access as appropriate.

## 1. Authentication

Members sign in with email or Indian mobile OTP. On success, the backend
sets the signed access JWT in the `MATRIMONY_ACCESS` cookie. The cookie
stays in the browser or API client's cookie jar. Requests use JWT validation
and the account's current role and status. Sign-out revokes the active
token in PostgreSQL. The access token expires after 30 minutes by default.
Set `AUTH_ACCESS_MINUTES` to a value from 1 to 60 to change this.
Sign in again when the token expires.

Before a successful login, the OTP request, resend, OTP verification, CSRF,
and admin authenticator endpoints remain reachable. The authenticator endpoint
checks the short-lived first-factor challenge before issuing an admin JWT.
Sign-out also accepts an expired credential so it can clear the cookies.
Swagger reads are available when local documentation is enabled. Member
operations require a valid JWT and admin operations require `ADMIN`.

Vite forwards same-origin `/api` requests to Spring Boot in local development.
In deployment, serve the frontend and API from one HTTPS origin and use
`index.html` as the fallback for React routes. Preserve the public scheme
and host through the trusted reverse proxy, including WebSocket upgrades.
The account screen checks the sign-in state before showing account data.

### Browser security

- Every browser write uses CSRF protection, including signup and signup
  resend. Fetch `GET /api/auth/csrf`. Keep the `MATRIMONY_CSRF` cookie and send
  the returned `token` in the returned `headerName` (currently
  `X-CSRF-TOKEN`). A missing or invalid token returns HTTP 403 with
  `CSRF_FAILED`. Fetch a fresh token after login or logout. The React app and
  the OTP CLI do this automatically.
- Browsers use one origin for the UI, API, and chat. Spring rejects
  cross-origin requests and preflights. Vite has cross-origin sharing
  disabled. API clients such as Postman can send requests without an Origin
  header while keeping the access and CSRF cookies and the CSRF header.
- Spring Boot, Vite, and Vite preview set framing, content-type, referrer,
  resource-sharing, and device-permission headers. The frontend CSP allows
  local assets and blob photo previews. Vite development allows inline
  scripts and styles for fast refresh. Vite preview uses a stricter CSP.
  Configure your production static host to send the preview response headers
  and allow the deployment's same-origin `wss://` endpoint in `connect-src`.
- Sign-in and CSRF cookies use HttpOnly, SameSite=Lax, and path `/`. For an
  HTTPS deployment, set `AUTH_COOKIE_SECURE=true` to enable Secure cookies
  with the `__Host-` prefix. Supply `AUTH_JWT_KEY` as a Base64-encoded random
  signing key of at least 32 bytes. Spring sends HSTS on HTTPS responses.
  Send HSTS from the HTTPS edge for the frontend too.

Signup requires exactly one of `email` or `mobile`, plus `consentAccepted: true`,
`marriageIntentConfirmed: true`, and `consentVersion: "signup-v2"`.
The signup notice explains that the chosen contact method is used for verification and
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
revealing whether an account exists. After the cooldown, email and demo mobile requests generate a new code. A live
SMS provider can reuse its current code until it expires. Signup can resume for a pending credential after the cooldown.
Login uses the email address or mobile number enrolled on the account.
Five wrong attempts invalidate a code.

Local email and demo mobile codes reach [Mailpit](http://127.0.0.1:8025/)
when SMTP points to `127.0.0.1:1025`. Mobile demo codes are addressed to
`mobile-auth@example.test`. Use the newest email for the displayed address
and current action.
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

Verifying the signup code activates the member account and issues the
access cookie. Mobile sign-in accepts an Indian mobile number in `+91` format
or as ten local digits. The browser then opens profile setup. API clients
should keep the cookie from the successful HTTP 204 response and fetch a
fresh CSRF token for later writes.

### Administrator sign-in

The administrator's verified email OTP returns HTTP 202 with
`{"next":"ADMIN_TOTP"}` and sets the five-minute `MATRIMONY_ADMIN_PENDING`
challenge cookie. Keep the challenge cookie, fetch a fresh CSRF token, and
post `{"code":"123456"}` to `/api/auth/admin/verify-totp`. A successful HTTP
204 response issues the admin access cookie. Five rejected attempts close the
challenge, and PostgreSQL prevents reuse of an accepted authenticator time
step.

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
code, read the matching mail, and verify it using the same cookie jar.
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

Profile creation returns 201. Updates replace the submitted profile details and
return 200. Both writes require the access cookie and a CSRF token. The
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
signed-in member's access cookie and a CSRF token. The member needs a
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
Saving preferences runs the automatic profile checks. Complete profiles with
a sanitized photo can go live before the photo is approved. Matching a submitted
profile on normalized full name and date of birth, or reusing an exact processed
photo across accounts, sends the profile to the admin queue. These checks find
exact matches and need human judgment for cases such as two people who share a
name and birth date. Edits return the profile to draft and require resubmission.

Admins review pending photos separately at `/admin/review`. A photograph
stays private while awaiting content review. An admin who overrides a duplicate
flag must give a reason. Rejections also require a reason.
The old `/photos` URL redirects to the profile photo card.

Admin routes include `GET /api/admin/photos/pending`,
`GET /api/admin/profiles/pending`, `PATCH /api/admin/photos/{id}`,
`PATCH /api/admin/profiles/{id}` and `GET /api/admin/audit`.
Both PATCH requests accept `status` (APPROVED or REJECTED) and a `reason`.
Routine approvals can omit the reason. Login verification and moderation outcomes are recorded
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

Search and profile detail summaries include a `previewUrl` for the newest
approved photo when the viewer has Plus and a photo is available. This link serves a blurred, watermarked image
to the requesting member and expires after two minutes. The server checks
the viewer's current plan, photo and profile approval, and block status on image requests.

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

A new interest emails recipients who have an email address after PostgreSQL commits
the request. Mobile-only recipients see new interests in the app.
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
| GET    | `/api/chats`               | Approved member (includes locked rooms) |
| GET    | `/api/chats/{id}/messages` | Accepted participants with Plus |
| POST   | `/api/chats/{id}/messages` | Accepted participants with Plus |
| WS     | `/api/chats/{id}/socket`   | Signed-in accepted participants with Plus |

The chat ID is the accepted interest ID. Both participants need active
member accounts, approved profiles, and current Plus access. The WebSocket
sends the access cookie and requires the app's origin. The backend checks
the token and the pair's access before opening the socket and when processing
chat traffic.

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

## 9. Trust and privacy

Members can continue to profile setup after confirming either email or mobile.
Optional phone verification and identity verification are available under Account.
An email or mobile code proves access to that contact channel. A live identity
check follows a separately consented provider flow.

| Method and path | Purpose |
| --- | --- |
| `GET /api/account/verification` | Phone and identity status for the signed-in member |
| `POST /api/account/verification/phone/send` | Send a code to an E.164 number using `{"phone":"+…"}` |
| `POST /api/account/verification/phone/check` | Verify the latest six-digit `{"code":"…"}` |
| `POST /api/account/verification/identity/start` | Record explicit `{"consentAccepted":true}` and open a hosted check |
| `POST /api/account/verification/identity/refresh` | Read and apply the provider's decision |
| `GET /api/account/me/export` | Download the signed-in account's ZIP archive |

See [Trust phase setup](security/trust-phase.md) for demo and provider
configuration, and [Incident response](security/incident-response.md) for
operational steps.

## Better matching

The Matching page requires an approved member profile. It uses the same two-way block and visibility rules as Search.

| Method | Path | Purpose |
| --- | --- | --- |
| GET | `/api/matching` | Read your settings, shortlist, saved searches, and shared visits to your profile |
| PUT | `/api/matching/settings` | Save `birthStar` (1–27) and `birthPada` (1–4) together or clear both, and set `shareVisits` |
| PUT / DELETE | `/api/matching/shortlist/{profileId}` | Add or remove a profile in your own shortlist |
| POST | `/api/matching/searches` | Save `{ name, filters }` for reuse, with current search pagination removed |
| DELETE | `/api/matching/searches/{id}` | Remove a search owned by the signed-in member |

Mutations use the session and CSRF protection. Saving an existing search name updates your own filters. A shared visit is recorded when an opted-in member opens an accessible profile detail. Each pair appears once per direction, with the latest visit time. Turning sharing off erases the visits that member shared. Downloading your data includes your settings, saved lists and shared visits. Account erasure cascades through all four matching tables.

`GET /api/profiles/{profileId}` includes shortlist membership, directional preference scores and their average when both members have set preferences. The six criteria are gender, age, height, city, education and marital status. A directional score is matched criteria divided by configured criteria. The mutual score gives both directions equal weight and rounds after averaging. The detail includes criteria and outcomes without publishing the other person's saved preference values.

The porutham panel compares a bride and groom using the nakshatra and pada each supplied. Both members get the same ten checks. The calculation uses the Tamil almanac's directional Vasya table and the count-based convention described here. Each check is Agrees, Moderate, or Review. The agreement count is separate from the preference match, and no pass threshold is applied. Birth chart generation and full horoscope readings are outside this feature.

- [AstroLogics South Indian matching reference](https://developers.astrologics.in/docs/south-indian-matching)
- [Kannan Panchangam matching tables](https://kannanpanchangam.com/wp-content/uploads/2024/05/குரோதி-வருட-கண்ணன்-பஞ்சாங்கம்-ஆங்கிலம்.pdf#page=111)

## Safer contact

Search and member profile responses include `verificationBadge`. Live phone and
identity checks display distinct badge labels. Demo badges appear in demo mode
and are labeled as demo checks. An approved photo can display a separate
**Photo reviewed** label. New photo approvals require
`photoChecksConfirmed: true` on the admin photo PATCH request. The moderator
confirms that the photo shows one clear face and contains no visible contact
details or identity documents. The upload service also rejects fully transparent PNGs. Existing
content type, size, metadata removal, and private storage checks still apply.

After accepting an interest, each member can agree to exchange a verified
phone number or email address. Consent is separate for each channel. A
viewer with active Plus can reveal the other member's contact only when
both have agreed to exchange that channel.

| Method | Path | Purpose |
| --- | --- | --- |
| GET | `/api/profiles/{profileId}/contact-sharing` | Read phone and email readiness and agreement states |
| PUT / DELETE | `/api/profiles/{profileId}/contact-sharing` | Give or withdraw phone sharing consent |
| GET | `/api/profiles/{profileId}/contact-sharing/number` | Reveal a mutually shared verified number with Plus |
| PUT / DELETE | `/api/profiles/{profileId}/contact-sharing/email` | Give or withdraw email sharing consent |
| GET | `/api/profiles/{profileId}/contact-sharing/email` | Reveal a mutually shared verified email with Plus |

The pair must remain active, approved, and unblocked. Consent changes use
CSRF protection. Reveal responses use `Cache-Control: no-store`. The optional
private contact number is excluded. Consent follows the verified credential,
so updating the credential invalidates earlier consent for that channel.
Blocking removes agreements. Export includes the member's own agreements.

## Voice and video calls

Both members activate Plus and open the same accepted-interest chat. **Voice call** requests the
microphone and **Video call** requests the microphone and camera once the
invitation is accepted. The receiver can accept or decline. The call panel
also offers microphone and camera controls, report, and block. A member must be
online in that chat to receive a call.

Calls use the authenticated chat WebSocket for ephemeral signaling. Client
frames carry `type: "call"`, `callId`, and `action` (`INVITE`, `ACCEPT`,
`DECLINE`, `END`, `OFFER`, `ANSWER`, or `ICE`). Invitations include
`media: "VOICE"` or `"VIDEO"`. SDP and ICE candidates are relayed only
between the two selected browser tabs after acceptance. The call ends on
hangup, socket closure, session loss, blocking, or account erasure.
Invitations expire after 40 seconds and connected calls can last up to one hour.
The app sends media using WebRTC and keeps no audio or video recordings.
Reports use the existing moderation queue.

`GET /api/chats/{chatId}/call-config` serves a no-store WebRTC configuration
to participants in an accessible accepted chat. The loopback demo uses a
direct connection. Calls on other origins need HTTPS and a TURN relay
configured with these backend environment variables:

- `CALL_TURN_URLS` is a comma-separated list of `turn:` or `turns:` URLs.
- `CALL_TURN_SECRET` is the coturn shared secret. Keep it in the deployment
  environment. The backend supplies short-lived relay credentials to each
  authorized browser and selects relay-only ICE for the media connection.

Test a public deployment from devices on different networks to verify the TURN
service and media firewall configuration. A web tunnel can carry web traffic
and WebSocket signaling. The media relay needs its own reachable address.
See the [WebRTC TURN guide](https://webrtc.org/getting-started/turn-server) and
[coturn shared-secret authentication](https://github.com/coturn/coturn/wiki/turnserver).

## Test plans and billing

Open **Plans** as a member. Free includes Search, Matching, interests, and safety actions. One test
purchase of **Plus** enables approved photo previews, consensual contact reveals,
chat and calls with eligible matches, and shortlist CSV downloads for 30 days. The sample
subtotal is ₹299, GST is ₹53.82 at an illustrative 18%, and the total is ₹352.82.
Select Tamil Nadu for the CGST/SGST example or Karnataka for the IGST example.
Each purchase snapshots its amounts and place of supply. Invoices and refund
credit notes are print-ready HTML downloads labeled as samples.

| Method | Path | Purpose |
| --- | --- | --- |
| GET | `/api/billing` | Current test plan, pricing and your order history |
| POST | `/api/billing/orders` | Start checkout with `placeOfSupply` |
| POST | `/api/billing/orders/{id}/test-payment` | Simulate success or failure in local demo using `success` |
| POST | `/api/billing/orders/{id}/checkout` | Create or recover a hosted test checkout link |
| POST | `/api/billing/orders/{id}/refresh` | Check provider payment and refund state |
| POST | `/api/billing/orders/{id}/refund` | Request the full test refund |
| GET | `/api/billing/orders/{id}/invoice` | Download the sample invoice after capture |
| GET | `/api/billing/orders/{id}/credit-note` | Download the sample credit note after refund |
| GET | `/api/billing/shortlist.csv` | Download your visible shortlist with active Plus |

The local V2 demo uses simulated checkout. To use hosted checkout, set
`PAYMENTS_MODE=razorpay-test`, `RAZORPAY_TEST_KEY_ID` and
`RAZORPAY_TEST_KEY_SECRET` on the backend. Keys stay out of the frontend.
Open the hosted link, complete a test payment, and select **Check payment**
in Plans. The server confirms the reference, linked captured payment, amount
and currency using the provider API. **Check refund status** reconciles
pending refunds. Refund requests carry a stable idempotency key and Plus
access ends when the provider reports a processed full refund. Unset
`PAYMENTS_MODE` defaults to demo with the verification demo flag, or disabled
otherwise. `PAYMENTS_MODE=disabled` switches off checkout.

This phase is test-only. Standard links in Test Mode can be tested using
Razorpay test methods. Google Pay/UPI needs live gateway onboarding. Live
tax collection and legal invoices need the merchant's validated GST setup.
See [Razorpay Standard Payment Links](https://razorpay.com/docs/api/payments/payment-links/create-standard),
[Razorpay refund idempotency](https://razorpay.com/docs/api/refunds/normal-refunds-idempotent),
and [CBIC invoice and credit note rules](https://cbic-gst.gov.in/gst-invoice-rules.html).
