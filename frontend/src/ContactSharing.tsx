import { useEffect, useState } from 'react'
import { AuthError, checkResponse, csrfHeaders } from './auth'
import { errorText, useDiscovery } from './useDiscovery'

interface Agreement {
  yourReady: boolean
  theirReady: boolean
  youAgreed: boolean
  theyAgreed: boolean
}

interface SharingState {
  yourPhoneReady: boolean
  theirPhoneReady: boolean
  youAgreed: boolean
  theyAgreed: boolean
  email: Agreement
  plusActive: boolean
}

type Channel = 'phone' | 'email'

function agreement(state: SharingState, channel: Channel): Agreement {
  return channel === 'email' ? state.email : {
    yourReady: state.yourPhoneReady, theirReady: state.theirPhoneReady,
    youAgreed: state.youAgreed, theyAgreed: state.theyAgreed,
  }
}

function mayReveal(state: Agreement) {
  return state.yourReady && state.theirReady && state.youAgreed && state.theyAgreed
}

function SharingPanel({ endpoint, channel }: { endpoint: string; channel: Channel }) {
  const phone = channel === 'phone'
  const label = phone ? 'phone number' : 'email address'
  const consentUrl = phone ? endpoint : endpoint + '/email'
  const revealUrl = endpoint + (phone ? '/number' : '/email')
  const titleId = 'contact-sharing-' + channel
  const { result, retry } = useDiscovery<SharingState>(endpoint)
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState('')
  const [notice, setNotice] = useState('')
  const [contact, setContact] = useState<string | null>(null)

  useEffect(() => {
    if (contact === null) return
    const abort = new AbortController()
    const verifySharing = async () => {
      try {
        const response = await fetch(endpoint, { cache: 'no-store', signal: abort.signal })
        await checkResponse(response)
        const state: SharingState = await response.json()
        if ((!state.plusActive || !mayReveal(agreement(state, channel))) && !abort.signal.aborted) {
          setContact(null)
          retry()
        }
      } catch {
        if (!abort.signal.aborted) setContact(null)
      }
    }
    const interval = window.setInterval(() => void verifySharing(), 5000)
    const hideWhenAway = () => {
      if (document.hidden) setContact(null)
    }
    document.addEventListener('visibilitychange', hideWhenAway)
    return () => {
      abort.abort()
      window.clearInterval(interval)
      document.removeEventListener('visibilitychange', hideWhenAway)
    }
  }, [endpoint, contact, retry, channel])

  async function run(action: 'agree' | 'withdraw' | 'reveal') {
    setBusy(true)
    setError('')
    setNotice('')
    setContact(null)
    try {
      if (action === 'reveal') {
        const response = await fetch(revealUrl, { cache: 'no-store' })
        await checkResponse(response)
        const shared: { number?: string; email?: string } = await response.json()
        setContact((phone ? shared.number : shared.email) ?? null)
      } else {
        const response = await fetch(consentUrl, { method: action === 'agree' ? 'PUT' : 'DELETE', headers: await csrfHeaders() })
        await checkResponse(response)
        setNotice(action === 'agree' ? 'Your agreement was saved.' : 'You stopped sharing with this member.')
        retry()
      }
    } catch (failure) {
      setError(errorText(failure))
      if (failure instanceof AuthError && [403, 404, 409].includes(failure.status)) retry()
    } finally {
      setBusy(false)
    }
  }

  const state = result.state === 'ready' ? agreement(result.data, channel) : null
  const plus = result.state === 'ready' && result.data.plusActive

  return <section className="discovery-panel contact-sharing" aria-labelledby={titleId}>
    <h2 id={titleId}>{phone ? 'Share phone numbers' : 'Share email addresses'}</h2>
    <p>Both members must agree to share their verified {phone ? 'phone numbers' : 'email addresses'}.
      {' '}Revealing the other member’s contact details requires Plus.</p>
    {result.state === 'loading' && <p role="status">Checking contact sharing…</p>}
    {result.state === 'error' && <>
      <p role="alert" className="error">{errorText(result.error)}</p>
      <button type="button" className="secondary-button" onClick={retry}>Try again</button>
    </>}
    {state && <>
      {!state.yourReady && <p>{phone
        ? <><a href="/verification">Verify your phone</a> to enable sharing.</>
        : 'Email sharing requires a verified sign-in email.'}</p>}
      {state.yourReady && !state.theirReady && <p>The other member needs a verified {label} first.</p>}
      {state.yourReady && state.theirReady && <p>
        {mayReveal(state) ? 'You both agreed to share.'
          : state.youAgreed ? 'Waiting for the other member to agree.'
            : state.theyAgreed ? 'The other member agreed. Sharing is up to you.' : 'Waiting for both members to agree.'}
      </p>}
      <div className="discovery-actions">
        {state.youAgreed
          ? <button type="button" className="secondary-button" disabled={busy} onClick={() => void run('withdraw')}>Stop sharing</button>
          : state.yourReady && state.theirReady &&
            <button type="button" disabled={busy} onClick={() => void run('agree')}>
              Agree to share my verified {phone ? 'phone' : 'email'}
            </button>}
        {mayReveal(state) && (plus ? contact
          ? <button type="button" className="secondary-button" onClick={() => setContact(null)}>Hide {label}</button>
          : <button type="button" disabled={busy} onClick={() => void run('reveal')}>Reveal {label}</button>
          : <a href="/plans">See Plus plans to reveal this {label}</a>)}
        <button type="button" className="secondary-button" disabled={busy} onClick={() => { setContact(null); retry() }}>
          Refresh sharing status
        </button>
      </div>
      {mayReveal(state) && plus && contact && <p className="shared-phone" role="status">
        Verified {label} <a href={(phone ? 'tel:' : 'mailto:') + contact}>{contact}</a>
      </p>}
      {state.youAgreed && <p className="field-hint">Stopping sharing prevents future access. The other member may have saved details they already saw.</p>}
    </>}
    {notice && <p role="status">{notice}</p>}
    {error && <p role="alert" className="error">{error}</p>}
  </section>
}

export function ContactSharing({ profileId }: { profileId: string }) {
  const endpoint = '/api/profiles/' + encodeURIComponent(profileId) + '/contact-sharing'
  return <>
    <SharingPanel channel="phone" endpoint={endpoint} />
    <SharingPanel channel="email" endpoint={endpoint} />
  </>
}
