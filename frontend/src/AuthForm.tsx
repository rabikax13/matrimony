import { useEffect, useRef, useState } from 'react'
import type { FormEvent } from 'react'
import { AuthError, landingPage, postAuth, readSession } from './auth'

const CONSENT_VERSION = 'signup-v1'
type Field = 'email' | 'code' | 'consentAccepted' | 'marriageIntentConfirmed'

function AuthForm({ mode }: { mode: 'signup' | 'login' }) {
  const isSignup = mode === 'signup'
  const [step, setStep] = useState<'email' | 'code' | 'authenticator'>('email')
  const [email, setEmail] = useState('')
  const [code, setCode] = useState('')
  const [busy, setBusy] = useState(false)
  const [consentAccepted, setConsentAccepted] = useState(false)
  const [marriageIntentConfirmed, setMarriageIntentConfirmed] = useState(false)
  const [error, setError] = useState('')
  const [fieldErrors, setFieldErrors] = useState<Partial<Record<Field, string>>>({})
  const [notice, setNotice] = useState('')
  const [resendUntil, setResendUntil] = useState(0)
  const [secondsLeft, setSecondsLeft] = useState(0)
  const codeInput = useRef<HTMLInputElement>(null)

  useEffect(() => {
    if (!resendUntil) return
    const timer = window.setInterval(() => {
      const remaining = Math.max(0, Math.ceil((resendUntil - Date.now()) / 1000))
      setSecondsLeft(remaining)
      if (remaining === 0) window.clearInterval(timer)
    }, 250)
    return () => window.clearInterval(timer)
  }, [resendUntil])

  useEffect(() => {
    if (step === 'code' || step === 'authenticator') codeInput.current?.focus()
  }, [step])

  function clearMessages() {
    setError('')
    setFieldErrors({})
    setNotice('')
  }

  async function run(action: () => Promise<void>, field: Field) {
    clearMessages()
    setBusy(true)
    try {
      await action()
    } catch (failure) {
      if (failure instanceof AuthError && failure.body.code === 'ADMIN_CHALLENGE_EXPIRED') {
        setStep('email')
        setCode('')
      }
      const fields = failure instanceof AuthError ? failure.body.fieldErrors : undefined
      const visibleFields: Field[] = field === 'email' && isSignup && step === 'email'
        ? ['email', 'consentAccepted', 'marriageIntentConfirmed']
        : [field]
      const errors: Partial<Record<Field, string>> = {}
      for (const key of visibleFields) {
        const message = fields?.[key]?.[0]
        if (message) errors[key] = message
      }
      if (errors.code) {
        setCode('')
        codeInput.current?.focus()
      }
      if (Object.keys(errors).length) setFieldErrors(errors)
      else setError(fields?.consentVersion?.[0] ??
        (failure instanceof Error ? failure.message : 'Something went wrong. Please try again.'))
    } finally {
      setBusy(false)
    }
  }

  function requestCode(event?: FormEvent<HTMLFormElement>) {
    event?.preventDefault()
    const resend = step === 'code'
    if (resend && secondsLeft > 0) return
    void run(async () => {
      const address = email.trim()
      const result = isSignup && !resend
        ? await postAuth('signup', { email: address, consentAccepted, marriageIntentConfirmed, consentVersion: CONSENT_VERSION })
        : await postAuth(isSignup ? 'resend-otp' : 'login', { email: address })
      const wait = result.retryAfter > 0 ? result.retryAfter : 60
      setResendUntil(Date.now() + wait * 1000)
      setSecondsLeft(wait)
      setEmail(address)
      setCode('')
      setStep('code')
      if (resend) setNotice('Request accepted. Use the latest email for this address.')
      codeInput.current?.focus()
    }, 'email')
  }

  function verify(event: FormEvent<HTMLFormElement>) {
    event.preventDefault()
    void run(async () => {
      const result = step === 'authenticator'
        ? await postAuth('admin/verify-totp', { code })
        : await postAuth(isSignup ? 'verify-otp' : 'login/verify-otp', { email, code })
      setCode('')
      if (isSignup) {
        window.location.replace('/profile')
      } else if (result.needsAuthenticator) {
        setStep('authenticator')
      } else {
        const session = await readSession()
        if (session) {
          window.location.replace(await landingPage(session))
          return
        }
        setStep('email')
        setError('Your session could not be saved. Allow cookies and request a new code.')
      }
    }, 'code')
  }

  if (step === 'authenticator') {
    return (
      <>
        <h1 id="page-title">Admin verification</h1>
        <form onSubmit={verify} aria-busy={busy}>
          <p>Enter the current six-digit code from your authenticator app.</p>
          <label htmlFor="admin-code">Authenticator code</label>
          <input ref={codeInput} id="admin-code" inputMode="numeric" autoComplete="one-time-code"
            pattern="[0-9]{6}" required readOnly={busy} value={code}
            onChange={event => { setCode(event.target.value.replace(/\s/g, '')); clearMessages() }}
            aria-invalid={Boolean(fieldErrors.code)} aria-describedby={fieldErrors.code ? 'admin-code-error' : undefined} />
          {fieldErrors.code && <p id="admin-code-error" className="error" role="alert">{fieldErrors.code}</p>}
          <button disabled={busy}>Verify administrator</button>
        </form>
        {error && <p className="error" role="alert">{error}</p>}
        {!isSignup && new URLSearchParams(window.location.search).get('account') === 'deleted' &&
        <p className="erasure-notice" role="status">Your account was deleted. Any remaining photo copies are queued for removal.</p>}
      <p className="switch-page"><a href="/login">Start sign-in again</a></p>
      </>
    )
  }

  return (
    <>
      <h1 id="page-title">{step === 'code'
        ? (isSignup ? 'Enter your signup code' : 'Enter your login code')
        : (isSignup ? 'Create your account' : 'Sign in')}</h1>
      {!isSignup && new URLSearchParams(window.location.search).get('account') === 'deleted' &&
        <p className="erasure-notice" role="status">Your account was deleted. Any remaining photo copies are queued for removal.</p>}
      <p className="switch-page">
        {isSignup
          ? <>Already verified your email? <a href="/login">Sign in</a>.</>
          : <>First time here? <a href="/signup">Create an account</a> to get your signup code.</>}
      </p>
      {step === 'email' ? (
        <form onSubmit={requestCode} aria-busy={busy}>
          <p>{isSignup ? 'Enter your email to create an account.' : 'Enter the email address you verified during signup.'}</p>
          <label htmlFor="email">Email address</label>
          <input id="email" type="email" autoComplete="email" required readOnly={busy}
            value={email} onChange={(event) => { setEmail(event.target.value); clearMessages() }}
            aria-invalid={Boolean(fieldErrors.email)} aria-describedby={fieldErrors.email ? 'email-error' : undefined} />
          {fieldErrors.email && <p id="email-error" className="error" role="alert">{fieldErrors.email}</p>}
          {isSignup && (
            <fieldset className="signup-confirmations">
              <legend>Before you sign up</legend>
              <p id="signup-notice">We use your email to verify your account and sign you in. We save your signup IP and keep access logs for security.</p>
              <p>Read the <a href="/privacy" target="_blank" rel="noopener">Privacy policy</a> and{' '}
                <a href="/terms" target="_blank" rel="noopener">Terms of use</a> before you continue.</p>
              <label className="checkbox-row">
                <input type="checkbox" required disabled={busy} checked={consentAccepted}
                  onChange={(event) => { setConsentAccepted(event.target.checked); clearMessages() }}
                  aria-invalid={Boolean(fieldErrors.consentAccepted)}
                  aria-describedby={fieldErrors.consentAccepted ? 'signup-notice consent-error' : 'signup-notice'} />
                <span>I accept the data-use notice.</span>
              </label>
              {fieldErrors.consentAccepted && <p id="consent-error" className="error" role="alert">{fieldErrors.consentAccepted}</p>}
              <label className="checkbox-row">
                <input type="checkbox" required disabled={busy} checked={marriageIntentConfirmed}
                  onChange={(event) => { setMarriageIntentConfirmed(event.target.checked); clearMessages() }}
                  aria-invalid={Boolean(fieldErrors.marriageIntentConfirmed)}
                  aria-describedby={fieldErrors.marriageIntentConfirmed ? 'intent-error' : undefined} />
                <span>I confirm that I am here to seek marriage.</span>
              </label>
              {fieldErrors.marriageIntentConfirmed && <p id="intent-error" className="error" role="alert">{fieldErrors.marriageIntentConfirmed}</p>}
            </fieldset>
          )}
          <button disabled={busy}>{busy ? 'Sending…' : isSignup ? 'Send signup code' : 'Send login code'}</button>
        </form>
      ) : (
        <form onSubmit={verify} aria-busy={busy}>
          <p>
            {isSignup ? 'For a pending signup, look for ' : 'For an already verified email address, look for '}
            <strong>{isSignup ? 'Your Matrimony verification code' : 'Your Matrimony login code'}</strong>
            {' addressed to '}<strong>{email}</strong>. Use the newest code within 10 minutes.
          </p>
          <label htmlFor="code">{isSignup ? 'Verification code' : 'Login code'}</label>
          <input ref={codeInput} id="code" type="text" inputMode="numeric" autoComplete="one-time-code"
            pattern="[0-9]{6}" required readOnly={busy}
            value={code} onChange={(event) => { setCode(event.target.value.replace(/\s/g, '')); clearMessages() }}
            aria-invalid={Boolean(fieldErrors.code)} aria-describedby={fieldErrors.code ? 'code-error' : undefined} />
          {fieldErrors.code && <p id="code-error" className="error" role="alert">{fieldErrors.code}</p>}
          <button disabled={busy}>{isSignup ? 'Verify email' : 'Verify and sign in'}</button>
          <div className="actions">
            <button type="button" onClick={() => requestCode()} disabled={busy || secondsLeft > 0}>
              {secondsLeft > 0 ? `Resend in ${secondsLeft}s` : 'Request a new code'}
            </button>
            <button type="button" onClick={() => {
              setStep('email')
              setEmail('')
              setCode('')
              setConsentAccepted(false)
              setMarriageIntentConfirmed(false)
              setResendUntil(0)
              setSecondsLeft(0)
              clearMessages()
            }} disabled={busy}>Change email</button>
          </div>
          {fieldErrors.email && <p className="error" role="alert">{fieldErrors.email}</p>}
        </form>
      )}
      {error && <p className="error" role="alert">{error}</p>}
      {notice && <p role="status">{notice}</p>}
    </>
  )
}

export default AuthForm
