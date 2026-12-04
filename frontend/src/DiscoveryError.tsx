import { useEffect, useState } from 'react'
import { AuthError } from './auth'
import { errorText } from './useDiscovery'

function RateLimitPanel({ retryAt, retry }: { retryAt: number | null; retry: () => void }) {
  const [now, setNow] = useState(Date.now)
  const seconds = retryAt === null ? 0 : Math.max(0, Math.ceil((retryAt - now) / 1000))

  useEffect(() => {
    if (retryAt === null) return
    const interval = window.setInterval(() => {
      const current = Date.now()
      setNow(current)
      if (current >= retryAt) window.clearInterval(interval)
    }, 250)
    return () => window.clearInterval(interval)
  }, [retryAt])

  return <div className="discovery-state">
    <h2>Too many requests</h2>
    <p role="alert">You’ve reached the limit for this action.</p>
    {seconds > 0
      ? <p>Try again in {seconds} {seconds === 1 ? 'second' : 'seconds'}.</p>
      : <p role="status">You can try again now.</p>}
    <button type="button" className="secondary-button" disabled={seconds > 0} onClick={retry}>Try again</button>
  </div>
}

export function ErrorPanel({ error, retry }: { error: unknown; retry: () => void }) {
  const approvalRequired = error instanceof AuthError && error.body.code === 'PROFILE_APPROVAL_REQUIRED'
  const signedOut = error instanceof AuthError && error.status === 401
  const unavailable = error instanceof AuthError && error.body.code === 'PROFILE_NOT_FOUND'

  if (error instanceof AuthError && error.status === 429) {
    return <RateLimitPanel retryAt={error.retryAt} retry={retry} />
  }
  return (
    <div className="discovery-state" role="alert">
      <h2>{approvalRequired ? 'Profile approval required' : unavailable ? 'Profile unavailable' : 'Couldn’t load this page'}</h2>
      <p>{approvalRequired ? 'You can search and use interests once your profile is approved.' : errorText(error)}</p>
      {approvalRequired ? <a href="/account">View profile status</a>
        : signedOut ? <a href="/login">Sign in again</a>
          : unavailable ? <a href="/search">Back to search</a>
            : <button type="button" className="secondary-button" onClick={retry}>Try again</button>}
    </div>
  )
}
