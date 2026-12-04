import { useEffect, useState } from 'react'
import type { FormEvent } from 'react'
import { checkResponse, csrfHeaders } from './auth'

interface VerificationStatus {
  emailVerified: boolean
  phoneVerified: boolean
  maskedPhone: string | null
  demoPhone: boolean
  demo: boolean
  smsAvailable: boolean
  identityAvailable: boolean
  identityStatus: string
}

interface IdentityResult {
  status: string
  url: string | null
}

const endpoint = '/api/account/verification'
const identityStatus: Record<string, string> = {
  NOT_STARTED: 'Unverified',
  PENDING: 'In progress',
  VERIFIED: 'Verified',
  DEMO_VERIFIED: 'Demo completed',
  DECLINED: 'Declined',
  EXPIRED: 'Expired',
}

async function postVerification(path: string, data?: object) {
  const headers = await csrfHeaders()
  if (data) headers.set('Content-Type', 'application/json')
  const response = await fetch(endpoint + path, {
    method: 'POST',
    headers,
    body: data && JSON.stringify(data),
  })
  await checkResponse(response)
  return response
}

export default function TrustVerification() {
  const [status, setStatus] = useState<VerificationStatus | null>(null)
  const [loadAttempt, setLoadAttempt] = useState(0)
  const [phone, setPhone] = useState('')
  const [code, setCode] = useState('')
  const [sent, setSent] = useState(false)
  const [changing, setChanging] = useState(false)
  const [consent, setConsent] = useState(false)
  const [hostedUrl, setHostedUrl] = useState<string | null>(null)
  const [error, setError] = useState('')
  const [busy, setBusy] = useState(false)
  const [message, setMessage] = useState('')

  useEffect(() => {
    const controller = new AbortController()
    void (async () => {
      try {
        const response = await fetch(endpoint, { cache: 'no-store', signal: controller.signal })
        await checkResponse(response)
        const status: VerificationStatus = await response.json()
        if (!controller.signal.aborted) setStatus(status)
      } catch (failure) {
        if (!controller.signal.aborted) setError(failure instanceof Error ? failure.message : 'Could not load verification.')
      }
    })()
    return () => controller.abort()
  }, [loadAttempt])

  async function run(action: () => Promise<void>) {
    if (busy) return
    setError('')
    setMessage('')
    setBusy(true)
    try {
      await action()
    } catch (failure) {
      setError(failure instanceof Error ? failure.message : 'The verification request failed.')
    } finally {
      setBusy(false)
    }
  }

  function sendCode(event?: FormEvent<HTMLFormElement>) {
    event?.preventDefault()
    void run(async () => {
      await postVerification('/phone/send', { phone: '+91' + phone })
      setSent(true)
      setCode('')
      setMessage(status?.demo ? 'Demo phone code sent to Mailpit.' : 'Code sent by SMS.')
    })
  }

  function verifyCode(event: FormEvent<HTMLFormElement>) {
    event.preventDefault()
    void run(async () => {
      await postVerification('/phone/check', { code })
      setSent(false)
      setChanging(false)
      setCode('')
      setPhone('')
      setLoadAttempt(value => value + 1)
      setMessage(status?.demo ? 'Demo phone verified.' : 'Phone number verified.')
    })
  }

  function updateIdentity(start: boolean) {
    void run(async () => {
      const response = await postVerification(start ? '/identity/start' : '/identity/refresh',
        start ? { consentAccepted: consent } : undefined)
      const result: IdentityResult = await response.json()
      setStatus(previous => previous && { ...previous, identityStatus: result.status })
      setHostedUrl(result.url)
      if (start && result.url) window.location.assign(result.url)
      else setMessage('Identity verification status updated.')
    })
  }

  if (!status) return <>
    <h1 id="page-title">Account verification</h1>
    {error ? <>
      <p role="alert" className="error">{error}</p>
      <button type="button" onClick={() => { setError(''); setLoadAttempt(value => value + 1) }}>Try again</button>
    </> : <p role="status">Loading verification…</p>}
  </>

  const pendingIdentity = status.identityStatus === 'PENDING'
  const verifiedIdentity = status.identityStatus === 'VERIFIED' || (status.demo && status.identityStatus === 'DEMO_VERIFIED')
  return (
    <div className="account-panel verification-panel" aria-busy={busy}>
      <h1 id="page-title">Account verification</h1>
      <p>Manage optional verifications. Your original sign-in email or mobile number stays the same.</p>
      {status.emailVerified && <p>Email verified</p>}
      <section aria-labelledby="phone-verification-title">
        <h2 id="phone-verification-title">Phone number</h2>
        {status.phoneVerified && !changing ? <>
          <p>{status.demoPhone ? 'Demo phone verified' : 'Verified'}{status.maskedPhone ? ' · ' + status.maskedPhone : ''}</p>
          <button type="button" className="secondary-button" onClick={() => setChanging(true)}>Change verified phone</button>
        </> : !status.smsAvailable
          ? <p>Phone verification is unavailable. Please contact the operator through <a href="/grievance">Grievance contact</a>.</p>
          : sent ? <form onSubmit={verifyCode}>
            <label htmlFor="phone-code">Phone verification code</label>
            <input id="phone-code" autoComplete="one-time-code" inputMode="numeric" pattern="[0-9]{6}"
              maxLength={6} required value={code} onChange={event => setCode(event.target.value)} disabled={busy} />
            <button disabled={busy}>Verify phone</button>
            <button type="button" className="secondary-button" disabled={busy} onClick={() => sendCode()}>Send a new code</button>
            <button type="button" className="secondary-button" disabled={busy}
              onClick={() => { setSent(false); setCode(''); setMessage(''); setError('') }}>Use a different number</button>
          </form>
            : <form onSubmit={sendCode}>
              <label htmlFor="verification-phone">Indian mobile number</label>
              <div className="auth-mobile-input">
                <span aria-hidden="true">+91</span>
                <input id="verification-phone" type="tel" autoComplete="tel-national" inputMode="numeric"
                  required value={phone} pattern="[6-9][0-9]{9}" placeholder="10-digit mobile number"
                  aria-describedby="verification-phone-hint" disabled={busy}
                  onChange={event => setPhone(event.target.value.trim().replace(/^\+91/, '').replace(/[ ().-]/g, ''))} />
              </div>
              <p id="verification-phone-hint" className="field-hint">{status.demo
                ? 'India (+91). The demo sends the code to local Mailpit.'
                : 'India (+91). We send a verification code by SMS. Your number stays private.'}</p>
              <button disabled={busy}>Send phone code</button>
            </form>}
      </section>
      <section aria-labelledby="identity-verification-title">
        <h2 id="identity-verification-title">Identity verification</h2>
        <p>Status · {identityStatus[status.identityStatus] ?? 'Unavailable'}</p>
        {pendingIdentity ? <>
          <p>Complete the hosted check, then check the result here.</p>
          {hostedUrl && <a className="primary-link secondary-button" href={hostedUrl}>Resume identity check</a>}
          <button type="button" className="secondary-button" disabled={busy}
            onClick={() => updateIdentity(false)}>Check identity status</button>
        </> : !verifiedIdentity && (status.identityAvailable ? <>
          <p>{status.demo ? 'This demo uses a simulated result and does not grant a real identity-verified badge. Use test information.'
            : 'Didit checks your identity on its secure hosted page. Matrimony keeps the result, your consent and a provider reference.'}</p>
          <label className="consent-choice">
            <input type="checkbox" checked={consent} disabled={busy} onChange={event => setConsent(event.target.checked)} />
            <span>I consent to this identity check and have read the <a href="/privacy">privacy notice</a>.</span>
          </label>
          <button type="button" disabled={!consent || busy} onClick={() => updateIdentity(true)}>
            {status.demo ? 'Run demo identity check' : 'Start identity check'}
          </button>
        </> : <p>Identity verification is being set up.</p>)}
      </section>
      {message && <p role="status">{message}</p>}
      {error && <p role="alert" className="error">{error}</p>}
      <a className="primary-link" href="/account">Continue to your account</a>
    </div>
  )
}
