# Trust and privacy setup

## Local demo

Follow the [local setup guide](../README.md) and set `VERIFICATION_DEMO=true` in the backend environment. Docker runs the database. Start Spring Boot, Vite, and Mailpit on the host. Start local MinIO if you plan to upload or export photos.

1. Open [signup](http://127.0.0.1:5173/signup) and choose **Continue with email** or **Continue with mobile**. Email accepts a valid email address. Mobile sets the country code to `+91` and accepts ten local digits for an Indian mobile number.
2. Open [Mailpit](http://127.0.0.1:8025/). For email, find the signup code for the chosen address. For mobile, find **Your Matrimony demo mobile signup code** for `mobile-auth@example.test`. Verify the latest code to open profile setup. Confirm that the chosen channel also works on the sign-in screen after sign-out.
3. Open **Account → Verification**. Optional identity verification uses separate consent. **Run demo identity check** simulates a provider decision without requesting an ID document. Only live verification grants the identity-verified badge.
4. Open **Account → Download my data**. The ZIP includes the signed-in member's account details, consent, verification outcome, and any available private photos.
5. On a disposable test account, select **Delete account**, type `DELETE`, and confirm. The app signs the member out and the export requires a new authenticated account.

Demo mobile codes arrive in Mailpit. Use a real provider and a separate environment before testing with real members; keep the demo and its inbox local.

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
