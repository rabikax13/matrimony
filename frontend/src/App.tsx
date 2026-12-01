import { useEffect, useState } from 'react'
import AuthForm from './AuthForm'
import { postAuth, readSession } from './auth'
import type { Session } from './auth'
import './App.css'

const path = window.location.pathname.replace(/\/+$/, '') || '/'
const knownRoute = ['/', '/signup', '/login', '/account'].includes(path)

function App() {
  const [session, setSession] = useState<Session | null>(null)
  const [loading, setLoading] = useState(knownRoute)
  const [error, setError] = useState('')
  const [signingOut, setSigningOut] = useState(false)

  useEffect(() => {
    if (!knownRoute) return
    const controller = new AbortController()
    async function restoreSession() {
      try {
        const currentSession = await readSession(controller.signal)
        if (controller.signal.aborted) return
        if (currentSession && path !== '/account') {
          window.location.replace('/account')
          return
        }
        if (!currentSession && (path === '/' || path === '/account')) {
          window.location.replace('/login')
          return
        }
        setSession(currentSession)
      } catch {
        if (controller.signal.aborted) return
        setError('Could not check your session. Try reloading.')
      }
      setLoading(false)
    }
    void restoreSession()
    return () => controller.abort()
  }, [])

  async function logout() {
    setSigningOut(true)
    setError('')
    try {
      await postAuth('logout')
      window.location.replace('/login')
    } catch (failure) {
      setError(failure instanceof Error ? failure.message : 'Could not sign out. Try again.')
      setSigningOut(false)
    }
  }

  return (
    <>
      <header className="site-header">
        <a className="brand" href="/">Matrimony</a>
        {!session && (
          <nav aria-label="Account">
            <a href="/login" aria-current={path === '/login' ? 'page' : undefined}>Sign in</a>
            <a href="/signup" aria-current={path === '/signup' ? 'page' : undefined}>Create account</a>
          </nav>
        )}
      </header>
      <main className="auth-shell">
        <section className="auth-card" aria-labelledby="page-title" aria-busy={loading}>
          {loading ? (
            <h1 id="page-title">Checking your session</h1>
          ) : session ? (
            <div className="account-panel">
              <h1 id="page-title">Your account</h1>
              <p>You’re signed in.</p>
              <dl>
                <div><dt>Role</dt><dd>{session.role.toLowerCase()}</dd></div>
                <div><dt>Account ID</dt><dd>{session.accountId}</dd></div>
              </dl>
              <button type="button" onClick={logout} disabled={signingOut}>Sign out</button>
            </div>
          ) : !knownRoute ? (
            <>
              <h1 id="page-title">Page unavailable</h1>
              <a href="/login">Back to sign in</a>
            </>
          ) : path === '/account' || path === '/' ? (
            <h1 id="page-title">Session unavailable</h1>
          ) : (
            <AuthForm mode={path === '/signup' ? 'signup' : 'login'} />
          )}
          {error && <p className="error" role="alert">{error}</p>}
        </section>
      </main>
    </>
  )
}

export default App
