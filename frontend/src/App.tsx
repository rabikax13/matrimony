import { useEffect, useState } from 'react'
import { BillingPage } from './BillingPage'
import AuthForm from './AuthForm'
import { LandingPage } from './LandingPage'
import { SiteNavigation } from './SiteNavigation'
import MemberForm from './MemberForm'
import { AdminReview } from './PhotoPages'
import { MatchingHome } from './MatchingPages'
import { InterestsPage, ProfileSearch, ProfileView } from './DiscoveryPages'
import { ChatList, ChatRoom } from './ChatPages'
import AdminReportsPage from './AdminReportsPage'
import DeleteAccount from './DeleteAccount'
import TrustVerification from './TrustVerification'
import { LegalFooter, LegalPage } from './LegalPages'
import { AuthError, landingPage, postAuth, readProfileProgress, readSession } from './auth'
import type { ProfileProgress, Session } from './auth'
import './App.css'
import './Redesign.css'

const path = window.location.pathname.replace(/\/+$/, '') || '/'
const homePage = path === '/'
const verificationPage = path === '/verification'
const memberPage = ['/profile', '/preferences'].includes(path)
const profileId = /^\/profiles\/([^/]+)$/.exec(path)?.[1]
const chatId = /^\/chats\/([^/]+)$/.exec(path)?.[1]
const chatPage = path === '/chats' || Boolean(chatId)
const matchingPage = path === '/matching'
const billingPage = path === '/plans'
const discoveryPage = billingPage || matchingPage || path === '/search' || path === '/interests' || Boolean(profileId) || chatPage
const legacyPhotoPage = path === '/photos'
const reportsPage = path === '/admin/reports'
const adminPage = path === '/admin/review' || reportsPage
const legalPath = path === '/privacy' || path === '/terms' || path === '/grievance' ? path : null
const protectedPage = verificationPage || memberPage || discoveryPage || adminPage || path === '/account'
const knownRoute = protectedPage || legacyPhotoPage || ['/', '/signup', '/login'].includes(path)

function MemberAccountActions({ profile, failed }: { profile: ProfileProgress | null; failed: boolean }) {
  if (failed) {
    return <p role="alert">Couldn’t load your profile status. <a href="/account">Reload your account</a>.</p>
  }
  if (profile?.approvalStatus === 'APPROVED') {
    return <>
      <h2>Profile approved</h2>
      <a className="primary-link" href="/search">Search profiles</a>
      <a className="secondary-link" href="/interests">View interests</a>
      <a href="/profile">Edit your profile</a>
    </>
  }
  if (profile?.approvalStatus === 'PENDING') {
    return <>
      <h2>{profile.moderationReason === 'PHOTO_REQUIRED' ? 'Photo required' : 'Profile under review'}</h2>
      <p>{profile.moderationReason === 'PHOTO_REQUIRED' ? 'Add a new photo to publish your profile.'
        : profile.moderationReason ? 'A moderator needs to check your submission before it appears in search.'
          : 'Finish saving your profile and preferences to submit your profile.'}</p>
      {profile.moderationReason === 'PHOTO_REQUIRED'
        ? <a className="primary-link" href="/profile#profile-photo">Add a photo</a>
        : profile.reviewConfirmed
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
    const titles: Record<string, string> = {
      '/account': 'Your account', '/login': 'Sign in', '/signup': 'Create account', '/profile': 'Your profile',
      '/preferences': 'Partner preferences', '/search': 'Discover', '/matching': 'Matching', '/interests': 'Interests',
      '/plans': 'Plans and billing', '/verification': 'Verification', '/admin/review': 'Review queue', '/admin/reports': 'Reports',
      '/privacy': 'Privacy policy', '/terms': 'Terms of use', '/grievance': 'Grievance contact',
    }
    const title = titles[path] ?? (chatPage ? 'Chats' : profileId ? 'Profile' : '')
    document.title = title ? title + ' | Together Matrimony' : 'Together Matrimony'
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
        if (currentSession && (((verificationPage || memberPage || discoveryPage) && currentSession.role !== 'MEMBER') ||
          (adminPage && currentSession.role !== 'ADMIN'))) {
          window.location.replace('/account')
          return
        }
        if (!currentSession && protectedPage) {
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
      <a className="skip-link" href="#main-content">Skip to content</a>
      <SiteNavigation session={session} path={path} signingOut={signingOut} logout={() => void logout()} />
      <main id="main-content" tabIndex={-1}
        className={homePage ? 'landing-layout' : legalPath ? 'auth-shell legal-layout'
          : memberPage ? 'auth-shell onboarding-layout'
            : discoveryPage || adminPage || path === '/account' ? 'auth-shell discovery-layout' : 'auth-shell'}>
        <section className={homePage ? 'landing-shell' : legalPath ? 'auth-card legal-page'
          : memberPage ? 'onboarding-shell' : reportsPage ? 'discovery-shell report-shell'
            : adminPage ? 'discovery-shell admin-shell' : path === '/account' ? 'discovery-shell account-shell'
              : discoveryPage ? 'discovery-shell' : 'auth-card'}
          aria-labelledby="page-title" aria-busy={loading}>
          {legalPath ? <LegalPage path={legalPath} /> : loading ? (
            <h1 id="page-title">Checking your session</h1>
          ) : !session && error ? (
            <div className="account-panel">
              <h1 id="page-title">Unable to connect</h1>
              <p className="error" role="alert">{error}</p>
              <button type="button" onClick={() => window.location.reload()}>Try again</button>
            </div>
          ) : homePage ? <LandingPage /> : session && verificationPage ? (
            <TrustVerification />
          ) : session && adminPage ? (
            reportsPage ? <AdminReportsPage /> : <AdminReview />
          ) : session && memberPage ? (
            <MemberForm kind={path === '/profile' ? 'profile' : 'preferences'} />
          ) : session && chatPage ? (
            chatId ? <ChatRoom chatId={chatId} /> : <ChatList />
          ) : session && discoveryPage ? (
            profileId ? <ProfileView profileId={profileId} /> : matchingPage ? <MatchingHome /> : billingPage ? <BillingPage /> : path === '/search' ? <ProfileSearch /> : <InterestsPage />
          ) : session ? (
            <div className="account-dashboard">
              <div className="account-intro">
                <h1 id="page-title">Your account</h1>
                {session.role === 'MEMBER' && profile?.fullName && <p>{profile.fullName}</p>}
              </div>
              <div className="account-columns">
                <section className="discovery-panel account-main">
                  {session.role === 'MEMBER' && <MemberAccountActions profile={profile} failed={profileFailed} />}
                  {session.role === 'ADMIN' && <>
                    <h2>Moderation</h2>
                    <p>Review member profiles, photos, and reports.</p>
                    <a className="primary-link" href="/admin/review">Open review queue</a>
                    <a className="secondary-link" href="/admin/reports">View reports</a>
                  </>}
                </section>
                <section className="discovery-panel account-main">
                  <h2>Account settings</h2>
                  {session.role === 'MEMBER' && <>
                    <a href="/verification">Manage account verification</a>
                    <a href="/plans">Plans and billing</a>
                    <p>Plus includes member photos, mutually shared contact details, messages, calls, and shortlist downloads.</p>
                  </>}
                  <details className="account-details">
                    <summary>Account details</summary>
                    <dl>
                      <div><dt>Role</dt><dd>{session.role.toLowerCase()}</dd></div>
                      <div><dt>Account ID</dt><dd>{session.accountId}</dd></div>
                    </dl>
                  </details>
                </section>
              </div>
              <section className="discovery-panel account-data-actions" aria-labelledby="account-data-title">
                <h2 id="account-data-title">Your data</h2>
                <a className="secondary-link" href="/api/account/me/export" download="matrimony-data.zip">
                  Download my data
                </a>
                <DeleteAccount />
              </section>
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
