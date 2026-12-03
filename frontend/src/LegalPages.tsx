import './LegalPages.css'

type LegalPath = '/privacy' | '/terms' | '/grievance'

const pageTitles = {
  '/privacy': 'Privacy policy',
  '/terms': 'Terms of use',
  '/grievance': 'Grievance contact',
}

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
      <p>We collect your email, signup confirmations, and signup IP address. If you complete a profile, we store the details
        and photos you provide, your partner preferences, and any private contact number you choose to add. We also store your
        interests, chats, blocks, and reports.</p>
    </section>
    <section>
      <h2>Who can see your information</h2>
      <p>Other approved members can see the profile details available through Search, including your name, age, city,
        and About me. Your email, private contact number, and exact date of birth are kept out of those views.
        Photos are stored privately and can be reviewed by authorized moderators. Members you have an accepted interest
        with can see your messages in that conversation. Moderators can view the reports they handle.</p>
    </section>
    <section>
      <h2>Sign-in and security</h2>
      <p>We use your email to send one-time codes and account notifications, and a session cookie to keep you signed in.
        The app stores your email and optional private contact number in encrypted form. Access logs record information
        such as IP addresses and request times and are configured to expire after 365 days.</p>
    </section>
    <section>
      <h2>Update or delete your data</h2>
      <p>You can edit your profile and preferences in your account. To erase your account, go to <a href="/account">Account</a> and
        choose <strong>Delete account</strong>. The app removes your account and related records, including interests and
        chats involving your profile, and erases private photo copies through a background cleanup.
        Previously delivered emails, copies others saved, and access logs follow their own retention.</p>
      <p>For help with your data or a complaint, see <a href="/grievance">Grievance contact</a>.</p>
    </section>
  </>
}

function TermsOfUse() {
  return <>
    <p>Matrimony is for people looking for marriage. Use it respectfully and share accurate information about yourself.</p>
    <section>
      <h2>Eligibility</h2>
      <p>The minimum age on Matrimony is 18 for women and 21 for men. Use your own email address and only upload photos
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
        Use your judgment when speaking to or meeting another member. Profile approval covers the submitted profile and photo content.</p>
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
      <h2>Contact the team</h2>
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
