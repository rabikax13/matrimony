import { useEffect, useState } from 'react'
import AuthForm from './AuthForm'
import MemberForm from './MemberForm'
import { AdminReview } from './PhotoPages'
import { InterestsPage, ProfileSearch, ProfileView } from './DiscoveryPages'
import { ChatList, ChatRoom } from './ChatPages'
import AdminReportsPage from './AdminReportsPage'
import DeleteAccount from './DeleteAccount'
import { LegalFooter, LegalPage } from './LegalPages'
import { AuthError, landingPage, postAuth, readProfileProgress, readSession } from './auth'
import type { ProfileProgress, Session } from './auth'
import './App.css'

const path = window.location.pathname.replace(/\/+$/, '') || '/'
const memberPage = ['/profile', '/preferences'].includes(path)
const profileId = /^\/profiles\/([^/]+)$/.exec(path)?.[1]
const chatId = /^\/chats\/([^/]+)$/.exec(path)?.[1]
const chatPage = path === '/chats' || Boolean(chatId)
const discoveryPage = path === '/search' || path === '/interests' || Boolean(profileId) || chatPage
const legacyPhotoPage = path === '/photos'
const reportsPage = path === '/admin/reports'
const adminPage = path === '/admin/review' || reportsPage
const legalPath = path === '/privacy' || path === '/terms' || path === '/grievance' ? path : null
const protectedPage = memberPage || discoveryPage || adminPage || path === '/account'
const knownRoute = protectedPage || legacyPhotoPage || ['/', '/signup', '/login'].includes(path)

function MemberAccountActions({ profile, failed }: { profile: ProfileProgress | null; failed: boolean }) {
  if (failed) {
    return <p role="alert">Couldn’t load your profile status. <a href="/account">Reload your account</a>.</p>
  }
  if (profile?.approvalStatus === 'APPROVED') {
    return <>
      <h2>Profile approved</h2>
      <a className="primary-link" href="/search">Search profiles</a>
      <a className="primary-link secondary-button" href="/interests">View interests</a>
      <a href="/profile">Edit your profile</a>
    </>
  }
  if (profile?.approvalStatus === 'PENDING') {
    return <>
      <h2>Awaiting admin review</h2>
      <p>Search and interests open after an admin approves your profile.</p>
      {profile.reviewConfirmed
        ? <a className="primary-link" href="/preferences">Set or edit partner preferences</a>
        : <a className="primary-link" href="/profile">Finish saving your profile</a>}
    </>
  }
  if (profile?.approvalStatus === 'REJECTED') {
    return <>
      <h2>Profile needs changes</h2>
      <p>Edit your profile and submit it again for review.</p>
      <a className="primary-link" href="/profile">Edit your profile</a>
    </>
  }
  return <>
    <h2>{profile ? 'Profile draft' : 'Set up your profile'}</h2>
    <p>Fill in your details and add a photo before submitting for review.</p>
    <a className="primary-link" href="/profile">{profile ? 'Finish your profile' : 'Create your profile'}</a>
  </>
}

function App() {
  const [session, setSession] = useState<Session | null>(null)
  const [profile, setProfile] = useState<ProfileProgress | null>(null)
  const [profileFailed, setProfileFailed] = useState(false)
  const [loading, setLoading] = useState(knownRoute)
  const [error, setError] = useState('')
  const [signingOut, setSigningOut] = useState(false)

  useEffect(() => {
    if (!knownRoute && !legalPath) return
    if (legacyPhotoPage) {
      window.location.replace('/profile#profile-photo')
      return
    }
    const controller = new AbortController()
    async function restoreSession() {
      try {
        const currentSession = await readSession(controller.signal)
        if (controller.signal.aborted) return
        if (currentSession && !protectedPage && !legalPath) {
          const destination = await landingPage(currentSession, controller.signal)
          if (!controller.signal.aborted) window.location.replace(destination)
          return
        }
        if (currentSession && (((memberPage || discoveryPage) && currentSession.role !== 'MEMBER') ||
          (adminPage && currentSession.role !== 'ADMIN'))) {
          window.location.replace('/account')
          return
        }
        if (!currentSession && (path === '/' || protectedPage)) {
          window.location.replace(path === '/interests' ? '/login?next=interests' : '/login')
          return
        }
        if (currentSession?.role === 'MEMBER' && path === '/account') {
          try {
            const progress = await readProfileProgress(controller.signal)
            if (!controller.signal.aborted) setProfile(progress)
          } catch {
            if (!controller.signal.aborted) setProfileFailed(true)
          }
        }
        if (!controller.signal.aborted) setSession(currentSession)
      } catch (failure) {
        if (controller.signal.aborted || legalPath) return
        setError(failure instanceof AuthError ? failure.message : 'Could not check your session. Try reloading.')
      }
      if (!controller.signal.aborted) setLoading(false)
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
      <header className={(memberPage || discoveryPage) && session?.role === 'MEMBER' ? 'site-header onboarding-header' : 'site-header'}>
        <a className="brand" href="/">
          {(memberPage || discoveryPage) && session?.role === 'MEMBER'
            ? <>together <span className="onboarding-wordmark">Matrimony</span></>
            : 'Matrimony'}
        </a>
        {session?.role === 'MEMBER' && (
          <nav aria-label="Member pages">
            <a href="/account" aria-current={path === '/account' ? 'page' : undefined}>Account</a>
            <a href="/profile" aria-current={path === '/profile' ? 'page' : undefined}>Profile</a>
            <a href="/preferences" aria-current={path === '/preferences' ? 'page' : undefined}>Preferences</a>
            <a href="/search" aria-current={path === '/search' || profileId ? 'page' : undefined}>Search</a>
            <a href="/interests" aria-current={path === '/interests' ? 'page' : undefined}>Interests</a>
            <a href="/chats" aria-current={chatPage ? 'page' : undefined}>Chats</a>
            {path !== '/account' && <button className="nav-signout" type="button" onClick={logout} disabled={signingOut}>Sign out</button>}
          </nav>
        )}
        {session?.role === 'ADMIN' && (
          <nav aria-label="Admin pages">
            <a href="/account">Account</a>
            <a href="/admin/review" aria-current={path === '/admin/review' ? 'page' : undefined}>Review queue</a>
            <a href="/admin/reports" aria-current={reportsPage ? 'page' : undefined}>Reports</a>
            {path !== '/account' && <button className="nav-signout" type="button" onClick={logout} disabled={signingOut}>Sign out</button>}
          </nav>
        )}
        {!session && (
          <nav aria-label="Account">
            <a href="/login" aria-current={path === '/login' ? 'page' : undefined}>Sign in</a>
            <a href="/signup" aria-current={path === '/signup' ? 'page' : undefined}>Create account</a>
          </nav>
        )}
      </header>
      <main className={legalPath ? 'auth-shell legal-layout' : memberPage ? 'auth-shell onboarding-layout' : discoveryPage || reportsPage ? 'auth-shell discovery-layout' : 'auth-shell'}>
        <section className={legalPath ? 'auth-card legal-page' : memberPage ? 'onboarding-shell' : reportsPage ? 'discovery-shell report-shell' : discoveryPage ? 'discovery-shell' : adminPage ? 'auth-card member-card' : 'auth-card'}
          aria-labelledby="page-title" aria-busy={loading}>
          {legalPath ? <LegalPage path={legalPath} /> : loading ? (
            <h1 id="page-title">Checking your session</h1>
          ) : !session && error ? (
            <div className="account-panel">
              <h1 id="page-title">Unable to connect</h1>
              <p className="error" role="alert">{error}</p>
              <button type="button" onClick={() => window.location.reload()}>Try again</button>
            </div>
          ) : session && adminPage ? (
            reportsPage ? <AdminReportsPage /> : <AdminReview />
          ) : session && memberPage ? (
            <MemberForm kind={path === '/profile' ? 'profile' : 'preferences'} />
          ) : session && chatPage ? (
            chatId ? <ChatRoom chatId={chatId} /> : <ChatList />
          ) : session && discoveryPage ? (
            profileId ? <ProfileView profileId={profileId} /> : path === '/search' ? <ProfileSearch /> : <InterestsPage />
          ) : session ? (
            <div className="account-panel">
              <h1 id="page-title">Your account</h1>
              <p>{session.role === 'MEMBER' && profile?.fullName ? 'Signed in as ' + profile.fullName : 'You’re signed in.'}</p>
              <dl>
                <div><dt>Role</dt><dd>{session.role.toLowerCase()}</dd></div>
                <div><dt>Account ID</dt><dd>{session.accountId}</dd></div>
              </dl>
              {session.role === 'MEMBER' && <MemberAccountActions profile={profile} failed={profileFailed} />}
              {session.role === 'ADMIN' && <a className="primary-link" href="/admin/review">Open review queue</a>}
              <button type="button" onClick={logout} disabled={signingOut}>Sign out</button>
              <DeleteAccount />
            </div>
          ) : !knownRoute ? (
            <>
              <h1 id="page-title">Page unavailable</h1>
              <a href="/login">Back to sign in</a>
            </>
          ) : protectedPage || path === '/' ? (
            <h1 id="page-title">Session unavailable</h1>
          ) : (
            <AuthForm mode={path === '/signup' ? 'signup' : 'login'} />
          )}
          {session && error && <p className="error" role="alert">{error}</p>}
        </section>
      </main>
      <LegalFooter path={path} />
    </>
  )
}

export default App
