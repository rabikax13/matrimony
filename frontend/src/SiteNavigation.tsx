import { useEffect, useRef } from 'react'
import type { Session } from './auth'

interface Props {
  session: Session | null
  path: string
  signingOut: boolean
  logout: () => void
}

const memberLinks = [
  { href: '/search', name: 'Search' },
  { href: '/matching', name: 'Matching' },
  { href: '/interests', name: 'Interests' },
  { href: '/chats', name: 'Chats' },
]
const accountLinks = [
  { href: '/account', name: 'Overview' },
  { href: '/profile', name: 'My profile' },
  { href: '/preferences', name: 'Preferences' },
  { href: '/verification', name: 'Verification' },
  { href: '/plans', name: 'Plans and billing' },
]
const adminLinks = [
  { href: '/admin/review', name: 'Review queue' },
  { href: '/admin/reports', name: 'Reports' },
  { href: '/account', name: 'Account' },
]

export function SiteNavigation({ session, path, signingOut, logout }: Props) {
  const menu = useRef<HTMLDetailsElement>(null)
  useEffect(() => {
    function dismiss(event: PointerEvent) {
      if (event.target instanceof Node && !menu.current?.contains(event.target) && menu.current) {
        menu.current.open = false
      }
    }
    function escape(event: KeyboardEvent) {
      if (event.key !== 'Escape' || !menu.current?.open) return
      menu.current.open = false
      menu.current.querySelector('summary')?.focus()
    }
    document.addEventListener('pointerdown', dismiss)
    document.addEventListener('keydown', escape)
    return () => {
      document.removeEventListener('pointerdown', dismiss)
      document.removeEventListener('keydown', escape)
    }
  }, [])

  function active(href: string) {
    return path === href || (href === '/search' && path.startsWith('/profiles/')) ||
      (href === '/chats' && path.startsWith('/chats/'))
  }

  const activeAccount = accountLinks.some(link => active(link.href))
  const member = session?.role === 'MEMBER' && !session.phoneVerificationRequired
  const links = member ? memberLinks : session?.phoneVerificationRequired ? [
    { href: '/verification', name: 'Verify phone' },
    { href: '/account', name: 'Account' },
  ] : session?.role === 'ADMIN' ? adminLinks : [
    { href: '/login', name: 'Sign in' },
    { href: '/signup', name: 'Create account' },
  ]
  const headerClass = member ? 'site-header signed-in-navigation member-navigation'
    : session ? 'site-header signed-in-navigation' : 'site-header'
  return <header className={headerClass}>
    <div className="navigation-inner">
      <a href="/" className="brand" aria-label="Together Matrimony home">
        <span className="brand-mark" aria-hidden="true" />
        <span className="brand-name">Together<span>Matrimony</span></span>
      </a>
      <nav className="site-links" aria-label={member ? 'Member pages' : session?.role === 'ADMIN' ? 'Admin pages' : 'Account'}>
        {links.map(link => <a key={link.href} href={link.href}
          className={link.href === '/signup' ? 'nav-cta' : undefined}
          aria-current={active(link.href) ? 'page' : undefined}>{link.name}</a>)}
      </nav>
      {member ? <details className="account-menu" ref={menu}>
        <summary aria-label="Account menu" className={activeAccount ? 'account-menu-active' : undefined}>Account <span aria-hidden="true">⌄</span></summary>
        <nav className="account-menu-panel" aria-label="Account settings">
          {accountLinks.map(link => <a key={link.href} href={link.href}
            aria-current={active(link.href) ? 'page' : undefined}>{link.name}</a>)}
        </nav>
      </details> : null}
      {session && <button className="nav-signout" type="button"
        onClick={logout} disabled={signingOut}>Sign out</button>}
    </div>
  </header>
}
