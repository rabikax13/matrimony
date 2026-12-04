# Trust and privacy setup

## Local demo

Run from the project root. This uses a separate Compose project and separate
volumes. Keep its local `.env.v2-demo` for future restarts. If it is missing,
create it from this template. Use `openssl rand -hex 24` for each password
and `openssl rand -base64 32` separately for each email key.

```dotenv
DB_PASSWORD=replace-with-generated-password
MINIO_ROOT_PASSWORD=replace-with-another-generated-password
EMAIL_ENCRYPTION_KEY=replace-with-generated-base64-key
EMAIL_HMAC_KEY=replace-with-a-different-generated-base64-key
VERIFICATION_DEMO=true
MATRIMONY_APP_PORT=4273
MATRIMONY_MAILPIT_PORT=8027
MATRIMONY_FRONTEND_URL=http://127.0.0.1:4273
```

```sh
docker compose --env-file .env.v2-demo -p matrimony-v2-demo up -d --build
```

1. Open http://127.0.0.1:4273/signup and choose **Continue with email**
   or **Continue with mobile**. Email accepts any valid address. Mobile sets
   the country code to `+91`; enter the ten digits of an Indian mobile number.
   Use details you control for local tests and confirm both signup choices.
2. Open http://127.0.0.1:8027/. For email, find the signup code for the chosen
   address. For mobile, find **Your Matrimony demo mobile signup code** for
   `mobile-auth@example.test`. Verify the latest code to open profile setup.
   Confirm that the chosen channel also works on the sign-in screen after sign-out.
3. Open **Account → Verification**. Optional identity verification uses separate
   consent. **Run demo identity check** simulates a provider's decision without
   requesting an ID document. It does not grant a live identity-verified badge.
4. Open **Account → Download my data**. The ZIP includes the signed-in member's
   account details, consent, verification outcome and, if present, private
   stored photos.
5. On a disposable test account only, select **Delete account**, type `DELETE`,
   and confirm. The app signs the member out. Export requires an active session.

To test uploads on this separate stack, create its private MinIO bucket once:

```sh
docker compose --env-file .env.v2-demo -p matrimony-v2-demo exec minio sh -ec '
  export MC_HOST_local="http://$MINIO_ROOT_USER:$MINIO_ROOT_PASSWORD@127.0.0.1:9000"
  mc ready local
  mc mb --ignore-existing local/matrimony-private-photos
'
```

Keep demo mode and the Mailpit inbox local. Demo mobile sign-in sends its code
to Mailpit rather than the phone and does not prove ownership of a real number.
Before inviting real members, configure the real provider and use a separate
environment and database.

## Live provider setup

Set `VERIFICATION_DEMO=false` for a live deployment. Keep credentials in the
backend runtime environment. Leave the public frontend on HTTPS and configure
your production email sender for members who choose email.

- **SMS** uses Twilio Verify. Configure `TWILIO_VERIFY_SERVICE_SID`,
  `TWILIO_API_KEY`, and `TWILIO_API_SECRET` using a Verify-scoped key. Configure
  a six-digit service. If your approved route requires a Verify template,
  set `TWILIO_VERIFY_TEMPLATE_SID`. Confirm the sender and registration
  requirements for Indian numbers with the provider before live testing.
- **Identity** uses a hosted Didit User Verification workflow, selected by
  `DIDIT_WORKFLOW_ID`, and an API key with permission to create, read, and erase
  sessions in `DIDIT_API_KEY`. Confirm onboarding eligibility, permitted ID
  types and retention with the provider. Set `MATRIMONY_FRONTEND_URL` to the
  public HTTPS origin, with `/verification` served by the frontend. Browser
  callback parameters carry no authority. The backend checks the decision
  against the provider session and its own reference.
- **Grievance officer** is public configuration. Set
  `VITE_GRIEVANCE_OFFICER_NAME` and `VITE_GRIEVANCE_EMAIL` to the actual officer's
  approved public details and rebuild the frontend. Check `/grievance` while
  signed out. The correct officer and inbox require an operator appointment.
- **Erasure** deletes local account data and queues deletion of provider
  sessions and photo objects after commit. Monitor retry queues and provide a
  working provider deletion key. Review provider records that remain under
  their own retention policies, and your backup retention, before inviting real
  members.

The export includes data associated with the requesting account and member
profile, its photos, consent and verification history, its own messages, and
its interactions. It excludes session credentials, OTPs, encryption keys,
provider documents and other members' private fields. If an object is
temporarily unavailable, the ZIP lists the missing file in
`photos-unavailable.txt`.

References: [Twilio Verify](https://www.twilio.com/docs/verify/api/verification),
[TRAI sender guidance](https://www.trai.gov.in/advice-to-senders),
[Didit hosted sessions](https://didit.me/blog/create-didit-verification-session/),
[Didit session deletion](https://help.didit.me/data-privacy/delete-verification-data).
