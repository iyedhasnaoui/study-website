import { lazy, Suspense, useCallback, useEffect, useLayoutEffect, useRef, useState } from 'react'

import './App.css'
import { useAuth } from './auth/AuthContext'
import { Navbar } from './components/Navbar'
import { CreatePostPage } from './features/forum/CreatePostPage'
import { EditPostPage } from './features/forum/EditPostPage'
import { ForumPostPage } from './features/forum/ForumPostPage'
import { getAttachmentIdFromHash, getForumHash, getForumRouteFromHash, getPostIdFromHash, type ForumRoute } from './features/forum/forumRoutes'
import { RoadmapPage } from './features/roadmap/RoadmapPage'
import { getRoadmapRouteFromHash, UNSAVED_MESSAGE } from './features/roadmap/roadmapRoutes'
import { ZitounaPage } from './features/zitouna/ZitounaPage'
import { TAB_LABELS, ZitounaTabs, type ZitounaTab } from './features/zitouna/ZitounaTabs'
import { HomePage } from './pages/HomePage'
import { AboutPage } from './pages/AboutPage'
import { AdminUsersPage } from './features/admin/AdminUsersPage'
import { getZitounaOrigin } from './lib/zitounaOrigin'

const AttachmentViewerPage = lazy(() => import('./features/forum/AttachmentViewerPage'))

export type AppSection = 'home' | 'zitouna' | 'forum' | 'roadmaps' | 'about' | 'admin'

const getSectionFromHash = (hash: string): AppSection => {
  // Roadmap and forum pages live under #zitouna/, so they must be matched before the Zitouna feeds.
  if (getRoadmapRouteFromHash(hash)) return 'roadmaps'
  if (getForumRouteFromHash(hash)) return 'forum'
  if (hash.startsWith('#zitouna')) return 'zitouna'
  if (hash.startsWith('#about')) return 'about'
  if (hash.startsWith('#admin')) return 'admin'
  return 'home'
}

const isZitounaHash = (hash: string) => getSectionFromHash(hash) === 'zitouna'
// Admin review pages and the tag manager are detail views of the Admin queue: they open at the top and their back links return through history.
const isDetailHash = (hash: string) => /^#zitouna\/(?:(?:forum|roadmaps)\/\d+|materials\/(?:\d+(?:\/edit)?|new)|admin\/(?:tags$|(?:FORUM|ROADMAP|LEARNING_MATERIAL|VOUCH)\/\d+))/.test(hash)

// Links shared before roadmaps and the forum moved under #zitouna/ keep working.
const redirectLegacyHash = () => {
  const { hash } = window.location
  const nextHash = hash.replace(/^#(roadmaps|forum)(?=\/|$)/, '#zitouna/$1')
  if (nextHash !== hash) window.history.replaceState(window.history.state, '', nextHash)
}
const HISTORY_ENTRY_ID = '__studyWebsiteHistoryEntryId'

function App() {
  const { session, logout, login, register, isAdmin } = useAuth()
  // First, so that everything below reads the redirected hash.
  const [hash, setHash] = useState(() => {
    redirectLegacyHash()
    return window.location.hash
  })
  const [section, setSection] = useState<AppSection>(() => getSectionFromHash(window.location.hash))
  const [hasVisitedZitouna, setHasVisitedZitouna] = useState(() => isZitounaHash(window.location.hash))
  const [forumRoute, setForumRoute] = useState<ForumRoute | null>(() => getForumRouteFromHash(window.location.hash))
  const [forumPostId, setForumPostId] = useState<number | null>(() => getPostIdFromHash(window.location.hash))
  const [toast, setToast] = useState<string | null>(null)
  const hasUnsavedRoadmap = useRef(false)
  const editOpenedFromPost = useRef(false)
  const handleUnsavedChange = useCallback((value: boolean) => { hasUnsavedRoadmap.current = value }, [])
  const pendingScrollY = useRef<number | null>(null)
  const isTraversingHistory = useRef(false)
  const isProgrammaticHashChange = useRef(false)
  const lastHandledHash = useRef(window.location.hash)
  const currentHash = useRef(window.location.hash)
  const currentEntryId = useRef<string | null>(null)
  const historyEntryIds = useRef<string[]>([])
  const historyEntryIndex = useRef<number | null>(null)
  const zitounaEntryId = useRef<string | null>(null)
  const zitounaEntryHash = useRef('')
  const scrollPositions = useRef(new Map<string, number>())
  const nextEntryId = useRef(0)
  const syncCurrentHashEntryRef = useRef<() => void>(() => {})
  const entryIdBeforeTransition = useRef<string | null>(null)

  useEffect(() => {
    const previousScrollRestoration = window.history.scrollRestoration
    window.history.scrollRestoration = 'manual'

    const createEntryId = () => `study-${Date.now()}-${nextEntryId.current++}`
    const saveEntryId = (entryId: string) => {
      const state = window.history.state
      window.history.replaceState(
        {...(state && typeof state === 'object' ? state : {}), [HISTORY_ENTRY_ID]: entryId},
        '',
        window.location.href,
      )
    }
    const pushCurrentHashEntry = (nextHash: string) => {
      const previousEntryId = entryIdBeforeTransition.current
      const entryId = createEntryId()
      saveEntryId(entryId)
      currentEntryId.current = entryId
      const previousHash = currentHash.current
      const sameZitounaTabSwitch = isZitounaHash(previousHash) && isZitounaHash(nextHash)
        && !isDetailHash(previousHash) && !isDetailHash(nextHash)
      scrollPositions.current.set(entryId, sameZitounaTabSwitch ? window.scrollY : 0)

      const currentIndex = historyEntryIndex.current
      if (currentIndex === null) {
        historyEntryIds.current = [entryId]
        historyEntryIndex.current = 0
      } else {
        historyEntryIds.current = historyEntryIds.current.slice(0, currentIndex + 1)
        historyEntryIds.current.push(entryId)
        historyEntryIndex.current = historyEntryIds.current.length - 1
      }

      if (isDetailHash(nextHash) && isZitounaHash(previousHash) && !isDetailHash(previousHash)) {
        zitounaEntryId.current = previousEntryId
        zitounaEntryHash.current = previousHash
      } else if (!(isDetailHash(nextHash) && isDetailHash(previousHash))) {
        zitounaEntryId.current = null
      }
      currentHash.current = nextHash
    }
    const synchronizeCurrentHashEntry = () => {
      const nextHash = window.location.hash
      if (currentHash.current === nextHash) return
      entryIdBeforeTransition.current = currentEntryId.current
      pushCurrentHashEntry(nextHash)
    }
    syncCurrentHashEntryRef.current = synchronizeCurrentHashEntry
    const initializeCurrentEntry = () => {
      const state = window.history.state
      const existingId = state && typeof state === 'object' ? state[HISTORY_ENTRY_ID] : null
      const entryId = typeof existingId === 'string' ? existingId : createEntryId()
      if (typeof existingId !== 'string') saveEntryId(entryId)
      currentEntryId.current = entryId
      historyEntryIds.current = [entryId]
      historyEntryIndex.current = 0
      scrollPositions.current.set(entryId, window.scrollY)
    }

    const saveScrollPosition = () => {
      if (isTraversingHistory.current || !currentEntryId.current) return
      if (window.location.hash !== currentHash.current) {
        entryIdBeforeTransition.current = currentEntryId.current
        pushCurrentHashEntry(window.location.hash)
      }
      scrollPositions.current.set(currentEntryId.current!, window.scrollY)
    }
    const handlePopState = () => {
      if (isProgrammaticHashChange.current) {
        isProgrammaticHashChange.current = false
        return
      }
      const state = window.history.state
      const entryId = state && typeof state === 'object' ? state[HISTORY_ENTRY_ID] : null
      // Only handle browser back/forward: entry must be in our tracked list
      if (typeof entryId !== 'string' || !historyEntryIds.current.includes(entryId)) {
        return
      }
      entryIdBeforeTransition.current = currentEntryId.current
      currentEntryId.current = entryId
      historyEntryIndex.current = historyEntryIds.current.indexOf(entryId)
      pendingScrollY.current = scrollPositions.current.get(entryId) ?? 0
      isTraversingHistory.current = true

      if (window.location.hash === currentHash.current) {
        window.scrollTo({top: pendingScrollY.current})
        pendingScrollY.current = null
        isTraversingHistory.current = false
      }
    }
    const handleHashChange = () => {
      const nextHash = window.location.hash
      if (nextHash === currentHash.current) return
      if (isTraversingHistory.current) {
        const state = window.history.state
        const entryId = state && typeof state === 'object' ? state[HISTORY_ENTRY_ID] : null
        if (typeof entryId === 'string') {
          currentEntryId.current = entryId
          const entryIndex = historyEntryIds.current.indexOf(entryId)
          historyEntryIndex.current = entryIndex < 0 ? null : entryIndex
        } else {
          currentEntryId.current = null
        }
        const previousHash = currentHash.current
        if (isDetailHash(nextHash) && isZitounaHash(previousHash) && !isDetailHash(previousHash)) {
          zitounaEntryId.current = entryIdBeforeTransition.current
          zitounaEntryHash.current = previousHash
        } else if (!(isDetailHash(nextHash) && isDetailHash(previousHash))) {
          zitounaEntryId.current = null
        }
        currentHash.current = nextHash
        setHash(nextHash)
        setSection(getSectionFromHash(nextHash))
        setForumRoute(getForumRouteFromHash(nextHash))
        setForumPostId(getPostIdFromHash(nextHash))
        if (isZitounaHash(nextHash)) setHasVisitedZitouna(true)
        return
      }
      entryIdBeforeTransition.current = currentEntryId.current
      const previousHash = currentHash.current
      pushCurrentHashEntry(nextHash)
      if (isZitounaHash(previousHash) && isZitounaHash(nextHash) && !isDetailHash(nextHash)) {
        pendingScrollY.current = scrollPositions.current.get(currentEntryId.current!) ?? window.scrollY
      }
      setHash(nextHash)
      setSection(getSectionFromHash(nextHash))
      setForumRoute(getForumRouteFromHash(nextHash))
      setForumPostId(getPostIdFromHash(nextHash))
      if (isZitounaHash(nextHash)) setHasVisitedZitouna(true)
    }

    if (!window.location.hash) window.location.hash = '#home'
    initializeCurrentEntry()
    window.addEventListener('scroll', saveScrollPosition, {passive: true})
    window.addEventListener('popstate', handlePopState)
    // Capture, so the redirect runs before any other hashchange listener reads the hash.
    window.addEventListener('hashchange', redirectLegacyHash, true)
    window.addEventListener('hashchange', handleHashChange)
    return () => {
      window.removeEventListener('scroll', saveScrollPosition)
      window.removeEventListener('popstate', handlePopState)
      window.removeEventListener('hashchange', redirectLegacyHash, true)
      window.removeEventListener('hashchange', handleHashChange)
      window.history.scrollRestoration = previousScrollRestoration
    }
  }, [])

  useLayoutEffect(() => {
    if (hash === lastHandledHash.current) return
    lastHandledHash.current = hash
    window.scrollTo({top: pendingScrollY.current ?? 0})
    pendingScrollY.current = null
    isTraversingHistory.current = false
  }, [hash])

  useEffect(() => {
    if (!toast) return
    const timer = window.setTimeout(() => setToast(null), 3600)
    return () => window.clearTimeout(timer)
  }, [toast])

  const navigateHome = () => {
    syncCurrentHashEntryRef.current()
    isProgrammaticHashChange.current = true
    window.location.hash = '#home'
    setSection('home')
  }

  const navigateForum = (nextRoute: 'create' | 'post' | 'edit', postId?: number) => {
    if (nextRoute === 'create' && !session) {
      openAuth('login')
      return
    }
    syncCurrentHashEntryRef.current()
    // The edit page's back button names where it was opened from (lost on reload, then it names the feed).
    if (nextRoute === 'edit') editOpenedFromPost.current = forumRoute === 'post'
    const nextHash = getForumHash(nextRoute, postId)
    if (window.location.hash !== nextHash) {
      isProgrammaticHashChange.current = true
      window.location.hash = nextHash
    }
    setSection('forum')
    setForumRoute(nextRoute)
    setForumPostId(postId ?? null)
  }

  const navigateZitouna = () => {
    syncCurrentHashEntryRef.current()
    if (window.location.hash !== '#zitouna') {
      isProgrammaticHashChange.current = true
      window.location.hash = '#zitouna'
    }
    setHasVisitedZitouna(true)
    setSection('zitouna')
  }

  const navigateZitounaToTab = (tab: ZitounaTab) => {
    syncCurrentHashEntryRef.current()
    isProgrammaticHashChange.current = true
    window.location.hash = `#zitouna/${tab}`
    setHasVisitedZitouna(true)
    setSection('zitouna')
  }

  const navigateAdmin = () => {
    syncCurrentHashEntryRef.current()
    isProgrammaticHashChange.current = true
    window.location.hash = '#admin'
    setSection('admin')
  }

  const navigateAbout = () => {
    syncCurrentHashEntryRef.current()
    isProgrammaticHashChange.current = true
    window.location.hash = '#about'
    setSection('about')
  }

  // Credentials live in Keycloak, so signing in and joining hand off to its hosted pages.
  const openAuth = (mode: 'login' | 'register') => (mode === 'login' ? login() : register())

  const returnToZitouna = (tab: ZitounaTab) => {
    syncCurrentHashEntryRef.current()
    const originIndex = zitounaEntryId.current ? historyEntryIds.current.indexOf(zitounaEntryId.current) : -1
    const currentIndex = historyEntryIndex.current
    // History is only used when it leads to the tab the back button names.
    const leadsToTab = zitounaEntryHash.current === `#zitouna/${tab}`
      || (tab === 'discover' && zitounaEntryHash.current === '#zitouna')
    if (leadsToTab && originIndex >= 0 && currentIndex !== null && originIndex < currentIndex) {
      window.history.go(originIndex - currentIndex)
      return
    }
    navigateZitounaToTab(tab)
  }

  const handleLogout = async () => {
    await logout()
    setToast('You have signed out safely.')
    navigateHome()
  }

  const confirmLeave = () => !hasUnsavedRoadmap.current || window.confirm(UNSAVED_MESSAGE)

  // Every #zitouna/ page: the feeds plus the roadmap and forum pages.
  const isInZitouna = section === 'zitouna' || section === 'roadmaps' || section === 'forum'

  return (
    <div className="iac-app">
      <Navbar
        activeSection={section}
        activeForumRoute={forumRoute}
        user={session?.user ?? null}
        onNavigateHome={() => { if (confirmLeave()) navigateHome() }}
        onNavigateZitouna={navigateZitouna}
        onNavigateAbout={navigateAbout}
        onOpenLogin={() => openAuth('login')}
        onOpenRegister={() => openAuth('register')}
        onLogout={handleLogout}
        onNavigateAdmin={navigateAdmin}
        isAdmin={isAdmin}
        compact={isInZitouna}
      />

      {hasVisitedZitouna ? (
        <div hidden={section !== 'zitouna'}>
          <ZitounaPage
            onCreatePost={() => navigateForum('create')}
            onRequireLogin={() => openAuth('login')}
            onOpenPost={(postId) => navigateForum('post', postId)}
            onEditPost={(postId) => navigateForum('edit', postId)}
            onBack={returnToZitouna}
          />
        </div>
      ) : null}

      {section === 'roadmaps' || section === 'forum' ? (
        <ZitounaTabs active={section} isAdmin={isAdmin} onSelect={(tab) => { if (confirmLeave()) navigateZitounaToTab(tab) }} muted />
      ) : null}

      {section === 'zitouna' ? null : section === 'home' ? (
        <HomePage
          onOpenZitouna={navigateZitouna}
          onOpenAbout={navigateAbout}
          onOpenProfile={() => session ? navigateZitouna() : openAuth('register')}
        />
      ) : section === 'about' ? (
        <AboutPage />
      ) : section === 'admin' ? (
        <AdminUsersPage />
      ) : section === 'roadmaps' ? (
        <RoadmapPage onBackToFeed={() => returnToZitouna(getZitounaOrigin(window.location.hash, 'roadmaps'))} onUnsavedChange={handleUnsavedChange} />
      ) : forumRoute === 'create' ? (
        <CreatePostPage
          onBackToFeed={() => navigateZitounaToTab('forum')}
          onCreated={() => {
            setToast('Your post is waiting for admin approval.')
            navigateZitounaToTab('forum')
          }}
        />
      ) : forumRoute === 'attachment' && forumPostId && getAttachmentIdFromHash(hash) !== null ? (
        <Suspense fallback={<main className="section-shell mt-4"><p className="empty-state">Loading viewer…</p></main>}>
          <AttachmentViewerPage
            postId={forumPostId}
            attachmentId={getAttachmentIdFromHash(hash)!}
            onBack={() => navigateForum('post', forumPostId)}
          />
        </Suspense>
      ) : forumRoute === 'edit' && forumPostId ? (
        <EditPostPage
          postId={forumPostId}
          backLabel={editOpenedFromPost.current ? 'Post' : TAB_LABELS[getZitounaOrigin(getForumHash('post', forumPostId), 'forum')]}
          onBack={() => editOpenedFromPost.current
            ? navigateForum('post', forumPostId)
            : returnToZitouna(getZitounaOrigin(window.location.hash, 'forum'))}
          onSaved={() => {
            setToast('Changes submitted for admin approval. The approved version remains public.')
            if (editOpenedFromPost.current) navigateForum('post', forumPostId)
            else returnToZitouna(getZitounaOrigin(window.location.hash, 'forum'))
          }}
        />
      ) : forumRoute === 'post' && forumPostId ? (
        <ForumPostPage
          postId={forumPostId}
          onEdit={(postId) => navigateForum('edit', postId)}
          onBack={() => returnToZitouna(getZitounaOrigin(window.location.hash, 'forum'))}
        />
      ) : null}

      <footer className="site-footer">
        <div className="section-shell site-footer__inner">
          <button className="brand brand--footer" type="button" onClick={navigateHome}>
            <span className="brand__mark"><img src="/assets/iac-logo.jpeg" alt="" /></span>
            <span className="brand__name">Ifriqiya <b>Academic Circle</b></span>
          </button>
          <p>Built for curious minds and generous contributors.</p>
          <div><button type="button" onClick={navigateZitouna}>Zitouna</button><button type="button" onClick={navigateAbout}>About us</button></div>
          <small>© {new Date().getFullYear()} Ifriqiya Academic Circle</small>
        </div>
      </footer>


      {toast ? <div className="toast" role="status">{toast}</div> : null}
    </div>
  )
}

export default App
