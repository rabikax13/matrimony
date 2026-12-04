import './LegalPages.css'

type LegalPath = '/privacy' | '/terms' | '/grievance'

const pageTitles = {
  '/privacy': 'Privacy policy',
  '/terms': 'Terms of use',
  '/grievance': 'Grievance contact',
}

const officerName = import.meta.env.VITE_GRIEVANCE_OFFICER_NAME?.trim()
const configuredEmail = import.meta.env.VITE_GRIEVANCE_EMAIL?.trim()
const contactEmail = configuredEmail && /^[^\s@/?#&]+@[^\s@/?#&]+\.[^\s@/?#&]+$/.test(configuredEmail)
  ? configuredEmail
  : undefined

export function LegalFooter({ path }: { path: string }) {
  return <footer className="legal-footer">
    <nav aria-label="Legal and support">
      {Object.entries(pageTitles).map(([href, title]) => <a href={href} key={href}
        aria-current={path === href ? 'page' : undefined}>{title}</a>)}
    </nav>
  </footer>
}

export function LegalPage({ path }: { path: LegalPath }) {
  return <>
    <h1 id="page-title">{pageTitles[path]}</h1>
    {path === '/privacy' ? <PrivacyPolicy /> : path === '/terms' ? <TermsOfUse /> : <GrievanceContact />}
  </>
}

function PrivacyPolicy() {
  return <>
    <p>We use your information to run Matrimony, verify accounts, suggest profiles, and keep the service safe.</p>
    <section>
      <h2>Information we collect</h2>
      <p>We collect the email address or mobile number you use to sign up, your signup confirmations, and your signup IP address. If you complete a profile, we store the details
        and photos you provide, your partner preferences, and any private contact number you choose to add. We also store your
        interests, chats, blocks, and reports. Test billing records include the order amount, sample place of supply,
        payment state, and refund state. Hosted test checkout collects payment details on Razorpay’s page.</p>
    </section>
    <section>
      <h2>Who can see your information</h2>
      <p>Other approved members can see the profile details available through Search, including your name, age, city,
        and About me. Your email, phone numbers, and exact date of birth are kept out of those views.
        Verification badges show the type of check completed. After an interest is accepted, each member can
        choose which verified contact details to share. Viewing shared details requires Plus and consent from both members.
        Either member can stop further access.
        Matching can store your shortlist, saved searches, and optional birth star and pada. Both members can see
        their porutham comparison if both supply birth details. Preference comparisons show which criteria match.
        Members whose profile you view can see that visit if you turn on visit sharing.
        Photos are stored privately. Approved previews are available to members with Plus. Both members need an active
        Plus plan and an accepted interest to use chat or invite each other to voice and video calls.
        If you accept a call, the call is transmitted through your browser using WebRTC. Matrimony does not record
        call audio or video. Moderators can view the reports they handle.</p>
    </section>
    <section>
      <h2>Sign-in and security</h2>
      <p>We send one-time codes to the email address or mobile number you choose. We send account notifications by email
        when we have your email address. A session cookie keeps you signed in. We encrypt the contact details you provide. Access logs record information
        such as IP addresses and request times and are configured to expire after 365 days.</p>
    </section>
    <section>
      <h2>Phone and identity verification</h2>
      <p>In live mode, an SMS provider sends a code if you choose mobile signup. If you choose to verify your identity,
        we ask for separate consent and redirect you to our verification provider. The provider collects the evidence
        for the check. Matrimony stores the outcome, consent, and a reference for managing the check.</p>
    </section>
    <section>
      <h2>Download, update or delete your data</h2>
      <p>From <a href="/account">Account</a>, select <strong>Download my data</strong> for a ZIP containing your
        account information and photos. You can also edit your profile and preferences or select
        <strong> Delete account</strong>. Deletion removes your account and related app records and queues private
        photos and hosted identity sessions for removal. Previously delivered messages, provider logs, and service
        access logs follow their own retention.</p>
      <p>For help with your data or a complaint, see <a href="/grievance">Grievance contact</a>.</p>
    </section>
  </>
}

function TermsOfUse() {
  return <>
    <p>Matrimony is for people looking for marriage. Use it respectfully and share accurate information about yourself.</p>
    <section>
      <h2>Eligibility</h2>
      <p>The minimum age on Matrimony is 18 for women and 21 for men. Use an email address or mobile number you control and only upload photos
        you have the right to share.</p>
    </section>
    <section>
      <h2>Member conduct</h2>
      <p>Do not impersonate anyone, harass other members, solicit money, or post spam. Respect another member’s decision
        to decline an interest or stop a conversation. Keep private contact details out of your public profile and chat.</p>
    </section>
    <section>
      <h2>Moderation and safety</h2>
      <p>Profiles and photos are subject to review. You can block or report a profile from the profile or chat screen.
        Use your judgment when speaking to or meeting another member. Profile approval and identity verification are separate checks.</p>
    </section>
    <section>
      <h2>Closing your account</h2>
      <p>You can delete your account from <a href="/account">Account</a>. See the <a href="/privacy">Privacy policy</a> for
        what is erased and <a href="/grievance">Grievance contact</a> for help.</p>
    </section>
  </>
}

function GrievanceContact() {
  return <>
    <p>Use this page for privacy requests, questions about your account, and complaints you need to raise with the Matrimony team.</p>
    <section>
      <h2>Grievance officer</h2>
      {officerName && <p>{officerName}</p>}
      {contactEmail
        ? <p>Email <a href={'mailto:' + contactEmail}>{contactEmail}</a>.</p>
        : <p>A contact email hasn’t been configured yet.</p>}
    </section>
    <section>
      <h2>What to include</h2>
      <p>Describe what happened, when it happened, any relevant profile or account ID, and how you’d like us to help.
        Keep passwords, verification codes, and unrelated personal information out of your message.</p>
    </section>
    <section>
      <h2>Report a member in the app</h2>
      <p>If you’re signed in, open the member’s profile or chat and select <strong>Report profile</strong> to send the
        case to the moderation team. You can also <strong>Block profile</strong> to stop contact.</p>
    </section>
  </>
}
