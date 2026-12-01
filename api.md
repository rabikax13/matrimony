# Matrimony Application – API Endpoint List

## 1. Authentication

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