export function LandingPage() {
  return <>
    <section className="landing-hero" aria-labelledby="page-title">
      <div className="landing-intro">
        <h1 id="page-title">Find someone<br className="landing-break" /> <em>worth meeting.</em></h1>
        <p>Meet people who are looking for marriage. Explore profiles, find shared preferences, and get to know each other at your own pace.</p>
        <div className="landing-actions">
          <a href="/signup" className="primary-link">Create your profile <span aria-hidden="true">↗</span></a>
          <a href="/login" className="secondary-link">Sign in</a>
        </div>
      </div>
      <div className="landing-photo">
        <img src="/together-wedding.jpg" alt="A bride and groom during an Indian wedding ceremony" fetchPriority="high" />
      </div>
    </section>
    <section className="landing-steps" aria-labelledby="how-it-works">
      <h2 id="how-it-works">How it works</h2>
      <div className="landing-step-list">
        <article><h3>Create a profile</h3><p>Verify your mobile number or email and share what matters to you.</p></article>
        <article><h3>Explore your matches</h3><p>Search, shortlist, and see how your partner preferences line up.</p></article>
        <article><h3>Connect when ready</h3><p>Exchange interests for free. Plus opens chat and calls. Contact details are shared only by mutual agreement.</p></article>
      </div>
    </section>
  </>
}
