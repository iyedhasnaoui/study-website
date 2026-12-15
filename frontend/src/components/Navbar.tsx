import { useEffect, useRef, useState } from 'react'
import { flushSync } from 'react-dom'

import { ROLE_DESCRIPTIONS, type AuthUser } from '../auth/types'
import { RoleBadge } from './RoleBadge'
import { TopLoadingLine } from './TopLoadingLine'
import type { ForumRoute } from '../features/forum/forumRoutes'
import type { AppSection } from '../App'

interface NavbarProps {
  activeSection: AppSection
  activeForumRoute: ForumRoute | null
  user: AuthUser | null
  onNavigateHome: () => void
  onNavigateZitouna: () => void
  onNavigateAbout: () => void
  onOpenLogin: () => void
  onOpenRegister: () => void
  onLogout: () => Promise<void>
  onNavigateAdmin: () => void
  isAdmin: boolean
  /** The low Zitouna variant: no section links, only a way back home. */
  compact?: boolean
}

export function Navbar({
  activeSection,
  activeForumRoute,
  user,
  onNavigateHome,
  onNavigateZitouna,
  onNavigateAbout,
  onOpenLogin,
  onOpenRegister,
  onLogout,
  onNavigateAdmin,
  isAdmin,
  compact = false,
}: NavbarProps) {
  const [isMenuOpen, setIsMenuOpen] = useState(false)
  const [isProfileOpen, setIsProfileOpen] = useState(false)
  const menuRef = useRef<HTMLDivElement>(null)
  const menuToggleRef = useRef<HTMLButtonElement>(null)
  const profileRef = useRef<HTMLDivElement>(null)
  const profileToggleRef = useRef<HTMLButtonElement>(null)
  const [isDark, setIsDark] = useState(() => window.localStorage.getItem('iac.theme') === 'dark')

  useEffect(() => {
    document.documentElement.classList.toggle('dark', isDark)
    window.localStorage.setItem('iac.theme', isDark ? 'dark' : 'light')
  }, [isDark])

  useEffect(() => {
    if (!isMenuOpen && !isProfileOpen) return

    const dismissOutside = (event: PointerEvent) => {
      const target = event.target
      if (!(target instanceof Node)) return
      if (!menuRef.current?.contains(target) && !menuToggleRef.current?.contains(target)) {
        setIsMenuOpen(false)
      }
      if (!profileRef.current?.contains(target)) setIsProfileOpen(false)
    }
    const dismissOnEscape = (event: KeyboardEvent) => {
      if (event.key !== 'Escape') return
      setIsMenuOpen(false)
      setIsProfileOpen(false)
      if (isMenuOpen) menuToggleRef.current?.focus()
      else profileToggleRef.current?.focus()
    }
    document.addEventListener('pointerdown', dismissOutside, true)
    document.addEventListener('keydown', dismissOnEscape)
    return () => {
      document.removeEventListener('pointerdown', dismissOutside, true)
      document.removeEventListener('keydown', dismissOnEscape)
    }
  }, [isMenuOpen, isProfileOpen])

  const toggleTheme = () => {
    const update = () => flushSync(() => setIsDark((current) => !current))
    if (document.startViewTransition && !window.matchMedia('(prefers-reduced-motion: reduce)').matches) {
      document.startViewTransition(update)
    } else {
      update()
    }
  }

  const navigate = (action: () => void) => {
    setIsMenuOpen(false)
    setIsProfileOpen(false)
    action()
  }

  return (
    <header className={`nav-wrap${compact ? ' nav-wrap--compact' : ''}`}>
      <nav className={`iac-nav${compact ? ' iac-nav--compact' : ''}`} aria-label="Main navigation">
        <button className="brand" type="button" onClick={() => navigate(onNavigateHome)} aria-label={compact ? 'Ifriqiya Academic Circle home' : undefined}>
          <span className="brand__mark"><img src="/assets/iac-logo.jpeg" alt="" /></span>
          <span className="brand__name">Ifriqiya <b>Academic Circle</b></span>
        </button>

        <button
          type="button"
          ref={menuToggleRef}
          className="nav-toggle"
          aria-label="Toggle navigation menu"
          aria-expanded={isMenuOpen}
          onClick={() => setIsMenuOpen((current) => !current)}
        >
          <span /><span />
        </button>

        <div ref={menuRef} className={`nav-panel ${isMenuOpen ? 'is-open' : ''}`}>
          <div className="nav-links">
            <button className={activeSection === 'home' ? 'is-active' : ''} type="button" onClick={() => navigate(onNavigateHome)}>Home</button>
            <button className={activeSection === 'zitouna' ? 'is-active' : ''} type="button" onClick={() => navigate(onNavigateZitouna)}>Zitouna</button>
            <button className={activeSection === 'about' ? 'is-active' : ''} type="button" onClick={() => navigate(onNavigateAbout)}>About us</button>
            {isAdmin ? (
              <button className={activeSection === 'admin' ? 'is-active' : ''} type="button" onClick={() => navigate(onNavigateAdmin)}>Members</button>
            ) : null}
            {activeSection === 'forum' && activeForumRoute === 'create' ? <span className="nav-context">Writing a post</span> : null}
          </div>

          {compact ? (
            <button className="roadmap-link roadmap-link--muted nav-back" type="button" onClick={() => navigate(onNavigateHome)}>← Back to Home</button>
          ) : null}

          <div className="nav-actions">
            <button className="theme-toggle" type="button" onClick={toggleTheme} aria-label={`Use ${isDark ? 'light' : 'dark'} theme`}>
              <span>{isDark ? '☀' : '☾'}</span>
            </button>

            {user ? (
              <div ref={profileRef} className="profile-menu">
                <button ref={profileToggleRef} className="profile-trigger" type="button" onClick={() => setIsProfileOpen((current) => !current)} aria-expanded={isProfileOpen} aria-label={compact ? `Account menu for ${user.username}` : undefined}>
                  <span>{user.username.slice(0, 1).toUpperCase()}</span>
                  <div><small>Signed in as</small><strong>{user.username}</strong></div>
                  <RoleBadge role={user.role} title={ROLE_DESCRIPTIONS[user.role]} />
                  <i>⌄</i>
                </button>
                {isProfileOpen ? (
                  <div className="profile-popover">
                    <p>{user.email}</p>
                    <p className="role-note">{ROLE_DESCRIPTIONS[user.role]}</p>
                    {isAdmin ? (
                      <button type="button" onClick={() => { setIsProfileOpen(false); navigate(onNavigateAdmin) }}>Manage members</button>
                    ) : null}
                    <button type="button" onClick={() => navigate(() => { void onLogout() })}>Sign out</button>
                  </div>
                ) : null}
              </div>
            ) : (
              <>
                <button className="nav-login" type="button" onClick={() => navigate(onOpenLogin)}>Sign in</button>
                <button className="nav-join" type="button" onClick={() => navigate(onOpenRegister)}>Join us <span>↗</span></button>
              </>
            )}
          </div>
        </div>
      </nav>
      <TopLoadingLine />
    </header>
  )
}
