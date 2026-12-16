import {canEditMaterial} from './materialPermissions'
import {lazy, Suspense, useEffect, useMemo, useRef, useState} from 'react'
import {MembersContributeNote} from '../../components/MembersContributeNote'
import {buildTagSelection, TagAutocomplete, type TagItem, type TagProposalItem} from '../../components/TagAutocomplete'
import {Pagination} from '../../components/Pagination'
import {NoticeBar} from '../../components/NoticeBar'
import {DELETION_REQUESTED_NOTICE} from './deletionNotice'
import {MaterialCard} from './components/MaterialCard'
import {ContentSearchBar} from './components/ContentSearchBar'
import {formatShortDate} from '../../lib/formatDate'
import {useContentFilters, type ContentFilters} from './hooks/useContentFilters'
import {useFaqMutations} from './hooks/useFaqMutations'
import {useAuth} from '../../auth/AuthContext'
import {getApiErrorMessage} from '../../lib/apiClient'
import {PostFeed} from '../forum/components/PostFeed'
import {RoadmapFeedPage} from '../roadmap/RoadmapFeedPage'
import {getRoadmapHash} from '../roadmap/roadmapRoutes'

import {
    // createFaq,
    createTagType,
    createTag,
    decideTag,
    deleteLearningMaterial,
    deleteOwnLearningMaterial,
    getFaq,
    getLearningMaterials,
    getModerationQueue,
    getTagProposals,
    getTags,
    getTagTypes,
    getZitounaFeed,
    moderate,
    editQueuedItem,
    mergeTags,
    getTagEditImpact,
    updateTag,
    notifyTagsUpdated,
        TAGS_UPDATED_EVENT,
} from './api'
import type {
    FaqEntry,
    FeedArea,
    FeedItem,
    LearningMaterial,
    ModerationQueueItem,
    TagField,
    TagCreatePayload,
    TagTypeDefinition,
    TagTypePayload,
    ZitounaTag,
} from './types'
import {ZitounaTabs, TAB_LABELS, type ZitounaTab} from './ZitounaTabs'
import {TagManager} from './components/TagManager'
import {QueueRow, queueAreaLabels} from './components/QueueRow'
import {ReviewDetailPage, type ModerationDecision} from './components/ReviewDetailPage'
import {BackLink} from '../../components/BackLink'
import {forgetDiscoverOrigins, getZitounaOrigin, rememberDiscoverOrigin} from '../../lib/zitounaOrigin'
import {getForumHash} from '../forum/forumRoutes'
import './zitouna.css'

const validTabs: ZitounaTab[] = ['discover', 'materials', 'faq', 'admin', 'roadmaps', 'forum']

const MaterialViewer = lazy(() => import('./components/MaterialViewer'))
const MaterialCreatePage = lazy(() => import('./components/MaterialCreatePage'))

const TAG_MANAGER_HASH = '#zitouna/admin/tags'

const MATERIAL_CREATE_HASH = '#zitouna/materials/new'

// #zitouna/materials/<id>, or …/<id>/edit to open the page with the author's edit form.
const getMaterialIdFromHash = (hash: string): number | null => {
    const match = /^#zitouna\/materials\/(\d+)(?:\/edit)?$/.exec(hash)
    return match ? Number(match[1]) : null
}

const isMaterialEditHash = (hash: string) => /^#zitouna\/materials\/\d+\/edit$/.test(hash)

function reviewFromHash(hash: string) {
    const match = /^#zitouna\/admin\/(FORUM|LEARNING_MATERIAL|ROADMAP|VOUCH)\/(\d+)$/.exec(hash)
    return match ? {area: match[1] as ModerationQueueItem['area'], id: Number(match[2])} : null
}

function getZitounaTabFromHash(hash: string): ZitounaTab | undefined {
    if (reviewFromHash(hash)) return 'admin'
    if (hash === '#zitouna') return 'discover'
    if (!hash.startsWith('#zitouna/')) return undefined
    if (hash === TAG_MANAGER_HASH) return 'admin'
    if (hash === MATERIAL_CREATE_HASH) return 'materials'
    const sub = getMaterialIdFromHash(hash) !== null ? 'materials' : hash.slice('#zitouna/'.length)
    return validTabs.includes(sub as ZitounaTab) ? (sub as ZitounaTab) : undefined
}

interface ZitounaPageProps {
    onCreatePost: () => void
    onRequireLogin: () => void
    onOpenPost?: (postId: number) => void
    onEditPost?: (postId: number) => void
    /** Leaves the material viewer for the tab it was opened from. */
    onBack?: (tab: ZitounaTab) => void
}

const areaLabels: Record<FeedArea, string> = {
    FORUM: 'Forum',
    ROADMAP: 'Roadmaps',
    LEARNING_MATERIAL: 'Learning materials',
    FAQ: 'FAQ',
}

/** The type a proposed tag is accepted with: its own, or another of its field if that one was deactivated. */
function approvalType(types: TagTypeDefinition[], tag: ZitounaTag): TagTypeDefinition | undefined {
    return types.find((type) => type.field === tag.field && type.name === tag.type)
        ?? types.find((type) => type.field === tag.field)
}

const fieldLabels: Record<string, string> = {
    INSTITUTION: 'Institution',
    PROGRAM: 'Program / position',
    TOPIC: 'Topic',
    SUBTOPIC: 'Subtopic',
}

const allAreas = Object.keys(areaLabels) as FeedArea[]

const allQueueAreas = Object.keys(queueAreaLabels) as ModerationQueueItem['area'][]


export function ZitounaPage({onCreatePost, onRequireLogin, onOpenPost, onEditPost, onBack}: ZitounaPageProps) {
    const {session, canContribute} = useAuth()
    const isAdmin = Boolean(session?.user.roles?.includes('ADMIN'))
    const [tab, setTab] = useState<ZitounaTab>(() => getZitounaTabFromHash(window.location.hash) ?? 'discover')
    const [review, setReview] = useState(() => reviewFromHash(window.location.hash))
    const backToQueue = () => onBack ? onBack('admin') : navigateToTab('admin')
    const [viewerId, setViewerId] = useState<number | null>(() => getMaterialIdFromHash(window.location.hash))
    const [viewerEditing, setViewerEditing] = useState(() => isMaterialEditHash(window.location.hash))
    const [creatingMaterial, setCreatingMaterial] = useState(() => window.location.hash === MATERIAL_CREATE_HASH)
    const [managingTags, setManagingTags] = useState(() => window.location.hash === TAG_MANAGER_HASH)
    const [tags, setTags] = useState<ZitounaTag[]>([])
    const sharedFilters = useContentFilters()
    const {query, tagIds: selectedTags} = sharedFilters
    // The admin queue is filtered separately, so a search made while browsing never hides items awaiting review.
    const adminFilters = useContentFilters()
    const [adminAreas, setAdminAreas] = useState(allQueueAreas)
    const adminFilterRef = useRef({query: '', tagIds: [] as number[], areas: allQueueAreas})
    // Declared before the effect that loads the queue, so the ref is current when that effect runs.
    useEffect(() => {
        adminFilterRef.current = {query: adminFilters.query, tagIds: adminFilters.tagIds, areas: adminAreas}
    }, [adminFilters.query, adminFilters.tagIds, adminAreas])
    const adminRequestRef = useRef(0)
    const [areas, setAreas] = useState<FeedArea[]>(allAreas)
    const [feed,setFeed] = useState<FeedItem[]>([])
    const [materials, setMaterials] = useState<LearningMaterial[]>([])
    const [faq, setFaq] = useState<FaqEntry[]>([])
    const [queue, setQueue] = useState<ModerationQueueItem[]>([])
    const [proposals, setProposals] = useState<ZitounaTag[]>([])
    const [tagTypes, setTagTypes] = useState<TagTypeDefinition[]>([])
    const [loading, setLoading] = useState(true)
    const [error, setError] = useState<string | null>(null)
    const [notice, setNotice] = useState<string | null>(null)

    // Pagination state per tab
    const PAGE_SIZE = 10
    const [feedPage, setFeedPage] = useState(0)
    const [feedTotalPages, setFeedTotalPages] = useState(0)
    const [materialsPage, setMaterialsPage] = useState(0)
    const [materialsTotalPages, setMaterialsTotalPages] = useState(0)
    const [faqPage, setFaqPage] = useState(0)
    const [faqTotalPages, setFaqTotalPages] = useState(0)
    const [forumPage, setForumPage] = useState(0)
    const [forumTotalPages, setForumTotalPages] = useState(0)
    const [roadmapsPage, setRoadmapsPage] = useState(0)
    const [roadmapsTotalPages, setRoadmapsTotalPages] = useState(0)
    const [adminPage, setAdminPage] = useState(0)
    const [adminTotalPages, setAdminTotalPages] = useState(0)
    const [adminTotalCount, setAdminTotalCount] = useState(0)
    // ZitounaPage stays mounted while a roadmap is created/viewed, so bump this on re-entry to refetch the feed.
    const [roadmapsRefreshKey, setRoadmapsRefreshKey] = useState(0)
    // Likewise for these feeds. Passed as fetch dependencies, so items stay on screen and scroll can be restored.
    const [forumReloadKey, setForumReloadKey] = useState(0)
    const [discoverReloadKey, setDiscoverReloadKey] = useState(0)


    useEffect(() => {
        const loadTags = () => {
            getTags().then(setTags).catch((reason) => setError(getApiErrorMessage(reason, 'Unable to load tags.')))
        }

        loadTags()
        window.addEventListener(TAGS_UPDATED_EVENT, loadTags)
        return () => window.removeEventListener(TAGS_UPDATED_EVENT, loadTags)
    }, [])

    useEffect(() => {
        const onHashChange = (event: HashChangeEvent) => {
            const tabFromHash = getZitounaTabFromHash(window.location.hash)
            if (tabFromHash) setTab(tabFromHash)
            setReview(reviewFromHash(window.location.hash))
            setViewerId(getMaterialIdFromHash(window.location.hash))
            setViewerEditing(isMaterialEditHash(window.location.hash))
            setCreatingMaterial(window.location.hash === MATERIAL_CREATE_HASH)
            setManagingTags(window.location.hash === TAG_MANAGER_HASH)
            // Switching between Zitouna tabs already fetches; only a return from elsewhere needs a reload.
            const previousHash = event.oldURL ? new URL(event.oldURL).hash : ''
            if (getZitounaTabFromHash(previousHash)) return
            if (tabFromHash === 'roadmaps') setRoadmapsRefreshKey((key) => key + 1)
            if (tabFromHash === 'forum') setForumReloadKey((key) => key + 1)
            if (tabFromHash === 'discover') setDiscoverReloadKey((key) => key + 1)
        }
        window.addEventListener('hashchange', onHashChange)
        return () => window.removeEventListener('hashchange', onHashChange)
    }, [])

    useEffect(() => {
        if (viewerId === null && tab !== 'discover') forgetDiscoverOrigins()
    }, [tab, viewerId])

    useEffect(() => {
        if (tab === 'discover') {
            setFeedPage(0)
            setFeedTotalPages(0)
        }
    }, [tab, query, selectedTags, areas])

    useEffect(() => {
        if (tab !== 'discover') return
        let active = true
        setLoading(true)
        setError(null)
        getZitounaFeed({query, areas, tagIds: selectedTags, page: feedPage, size: PAGE_SIZE})
            .then((result) => {
                if (!active) return
                if ('content' in result) {
                    setFeed(result.content)
                    setFeedTotalPages(result.totalPages)
                } else {
                    setFeed(result)
                    setFeedTotalPages(0)
                }
            })
            .catch((reason) => active && setError(getApiErrorMessage(reason, 'Unable to load Zitouna.')))
            .finally(() => active && setLoading(false))
        return () => {
            active = false
        }
    }, [areas, query, selectedTags, tab, feedPage, discoverReloadKey])

    useEffect(() => {
        if (tab === 'materials') {
            setMaterialsPage(0)
            setMaterialsTotalPages(0)
        }
    }, [tab, query, selectedTags])

    useEffect(() => {
        if (tab !== 'materials') return
        let active = true
        setLoading(true)
        setError(null)
        getLearningMaterials({
            includeMine: Boolean(session),
            query,
            tagIds: selectedTags,
            page: materialsPage,
            size: PAGE_SIZE,
        })
            .then((result) => {
                if (!active) return
                if ('content' in result) {
                    setMaterials(result.content)
                    setMaterialsTotalPages(result.totalPages)
                } else {
                    setMaterials(result)
                    setMaterialsTotalPages(0)
                }
            })
            .catch((reason) => active && setError(getApiErrorMessage(reason, 'Unable to load learning materials.')))
            .finally(() => active && setLoading(false))
        return () => {
            active = false
        }
    }, [session, tab, query, selectedTags, materialsPage])

    useEffect(() => {
        if (tab === 'faq') {
            setFaqPage(0)
            setFaqTotalPages(0)
        }
    }, [tab, query, selectedTags])

    useEffect(() => {
        if (tab !== 'faq') return
        let active = true
        setLoading(true)
        setError(null)
        getFaq({query, tagIds: selectedTags, page: faqPage, size: PAGE_SIZE})
            .then((result) => {
                if (!active) return
                if ('content' in result) {
                    setFaq(result.content)
                    setFaqTotalPages(result.totalPages)
                } else {
                    setFaq(result)
                    setFaqTotalPages(0)
                }
            })
            .catch((reason) => active && setError(getApiErrorMessage(reason, 'Unable to load the FAQ.')))
            .finally(() => active && setLoading(false))
        return () => {
            active = false
        }
    }, [tab, query, selectedTags, faqPage])

    useEffect(() => {
        if (tab === 'forum') {
            setForumPage(0)
            setForumTotalPages(0)
        }
    }, [tab, query, selectedTags])

    useEffect(() => {
        if (tab === 'roadmaps') {
            setRoadmapsPage(0)
            setRoadmapsTotalPages(0)
        }
    }, [tab, query, selectedTags])

    const loadAdmin = async (requestedPage = adminPage) => {
        if (!isAdmin) return
        setLoading(true)
        const request = ++adminRequestRef.current
        // Read through the ref: reloads after a moderation action must use the filters in effect now.
        const fetchQueue = (page: number) => {
            if (review) return getModerationQueue({areas: [review.area], itemId: review.id})
            const filters = adminFilterRef.current
            // The API treats a missing area list as "all", so an empty selection is answered here.
            if (filters.areas.length === 0) return Promise.resolve<ModerationQueueItem[]>([])
            return getModerationQueue({...filters, page, size: PAGE_SIZE})
        }
        try {
            let pageToLoad = requestedPage
            let [nextQueue, nextProposals, nextTypes, nextFaq] = await Promise.all([
                fetchQueue(pageToLoad), getTagProposals(), getTagTypes(), getFaq(),
            ])
            // The last item of the last page may have just been removed: step back to the last valid page.
            if ('content' in nextQueue && nextQueue.content.length === 0 && pageToLoad > 0) {
                pageToLoad = Math.max(0, nextQueue.totalPages - 1)
                nextQueue = await fetchQueue(pageToLoad)
            }
            if (request !== adminRequestRef.current) return
            if ('content' in nextQueue) {
                setQueue(nextQueue.content)
                setAdminTotalPages(nextQueue.totalPages)
                setAdminTotalCount(nextQueue.total)
            } else {
                setQueue(nextQueue)
                setAdminTotalPages(0)
                setAdminTotalCount(nextQueue.length)
            }
            setAdminPage(pageToLoad)
            setProposals(nextProposals)
            setTagTypes(nextTypes)
            setFaq('content' in nextFaq ? nextFaq.content : nextFaq)
        } catch (reason) {
            if (request === adminRequestRef.current) setError(getApiErrorMessage(reason, 'Unable to load the admin queue.'))
        } finally {
            if (request === adminRequestRef.current) setLoading(false)
        }
    }

    const previousReview = useRef(review)
    useEffect(() => {
        const returning = previousReview.current && !review
        previousReview.current = review
        if (tab === 'admin') void loadAdmin(returning || review ? adminPage : 0)
    }, [tab, isAdmin, adminFilters.query, adminFilters.tagIds, adminAreas, review])

    const selectedFilterTags = useMemo(() => tags.filter((tag) => selectedTags.includes(tag.id)), [selectedTags, tags])
    const tagSelection = useMemo(() => buildTagSelection(selectedFilterTags, []), [selectedFilterTags])

    const startPost = () => {
        if (!session) {
            onRequireLogin()
            return
        }
        window.sessionStorage.setItem('iac.zitouna.post-prefill', JSON.stringify({tags: selectedFilterTags, tagSelection}))
        onCreatePost()
    }

    const openFeedItem = (item: FeedItem) => {
        if (item.area === 'FORUM') rememberDiscoverOrigin(getForumHash('post', item.id))
        else if (item.area === 'ROADMAP') rememberDiscoverOrigin(getRoadmapHash({name: 'detail', roadmapId: item.id}))
        else if (item.area === 'LEARNING_MATERIAL') rememberDiscoverOrigin(`#zitouna/materials/${item.id}`)

        if (item.area === 'FORUM') {
            if (onOpenPost) onOpenPost(item.id)
            else navigateToTab('forum')
        }
        else if (item.area === 'ROADMAP') window.location.hash = getRoadmapHash({name: 'detail', roadmapId: item.id})
        else if (item.area === 'LEARNING_MATERIAL') window.location.hash = `#zitouna/materials/${item.id}`
        else navigateToTab('faq')
    }

    const navigateToTab = (nextTab: ZitounaTab) => {
        const nextHash = nextTab === 'discover' ? '#zitouna/discover' : `#zitouna/${nextTab}`
        if (window.location.hash !== nextHash) window.location.hash = nextHash
        setTab(nextTab)
    }

    const isViewingMaterial = tab === 'materials' && viewerId !== null
    const isManagingTags = tab === 'admin' && managingTags
    const materialOrigin = getZitounaOrigin(`#zitouna/materials/${viewerId}`, 'materials')

    return (
        <main className={`zitouna-page${isViewingMaterial ? ' zitouna-page--viewer' : ''}`}>
            {viewerId === null && !creatingMaterial ? (
                <div className={`zitouna-hero-collapse${tab === 'discover' ? '' : ' is-collapsed'}`} inert={tab !== 'discover'}>
                    <div>
                        <section className="zitouna-hero section-shell">
                            <div>
                                <p className="eyebrow">IAC set of tools</p>
                                <h1>Zitouna</h1>
                                <p>One searchable circle for roadmaps, discussions, learning materials, and answers — organised by
                                    tags, never buried in folders.</p>
                            </div>
                            <div className="zitouna-hero__mark"><img src="/assets/iac-logo.jpeg" alt="IAC palm tree"/></div>
                        </section>
                    </div>
                </div>
            ) : null}

            <ZitounaTabs active={tab} isAdmin={isAdmin} onSelect={navigateToTab} muted={isViewingMaterial || isManagingTags || creatingMaterial}
                         sticky={!isViewingMaterial && !isManagingTags && !creatingMaterial && !review}/>

            {tab !== 'admin' && viewerId === null && !creatingMaterial ? (
                <ContentSearchBar filters={sharedFilters} tags={tags} className="section-shell" compact={tab !== 'discover'}
                                  eyebrow="Explore Zitouna" heading="Find the right resource"
                                  label="Search and filter Zitouna content"/>
            ) : null}

            {notice ? (
                <NoticeBar shell tone={notice === DELETION_REQUESTED_NOTICE ? 'gold' : 'done'} onDismiss={() => setNotice(null)}>
                    {notice}
                </NoticeBar>
            ) : null}
            {error ? <div className="zitouna-error section-shell" role="alert">{error}</div> : null}

            {tab === 'discover' ? (
                <section className="zitouna-workspace zitouna-workspace--single section-shell">
                    <div className="discovery-panel mx-auto w-full max-w-240">
                        <div className="area-toolbar">
                            <div><b>Show:</b>{allAreas.map((area) => (
                                <button
                                    type="button"
                                    key={area}
                                    className={areas.includes(area) ? 'is-active' : ''}
                                    onClick={() => setAreas((current) => current.includes(area)
                                        ? current.filter((entry) => entry !== area)
                                        : [...current, area])}
                                >{areaLabels[area]}</button>
                            ))}</div>
                        </div>

                        <div className="feed-list" aria-live="polite">
                            {loading ? <p className="empty-state">Gathering the latest contributions…</p> : null}
                            {!loading && feed.length === 0 ?
                                <p className="empty-state">Nothing matches these sets yet. Try removing a filter or be
                                    the first to contribute.</p> : null}
                            {feed.map((item) => (
                                <article className={`feed-card feed-card--${item.area.toLowerCase()} cursor-pointer transition hover:-translate-y-1`}
                                         key={`${item.area}-${item.id}`} onClick={() => openFeedItem(item)}>
                                    <div className="feed-card__meta"><span>{areaLabels[item.area]}</span>
                                        <time>{item.updatedAt ? formatShortDate(item.updatedAt) : 'Recently'}</time>
                                    </div>
                                    {/* No handler: the click bubbles to the card; the button is the keyboard path. */}
                                    <h2><button type="button" className="text-left">{item.title}</button></h2>
                                    {item.excerpt ? <p>{item.excerpt}</p> : null}
                                    <div className="tag-row">{item.tags.map((tag) => <span
                                        key={tag.id} onClick={(event) => event.stopPropagation()}>#{tag.name}</span>)}</div>
                                    <footer>
                                        <small>{item.authorUsername ? `${item.authorUsername}` : 'Curated by IAC'}</small>
                                    </footer>
                                </article>
                            ))}
                        </div>
                        <Pagination currentPage={feedPage} totalPages={feedTotalPages} onPageChange={(p) => setFeedPage(p)} />
                    </div>
                </section>
            ) : null}

            {tab === 'materials' && viewerId !== null ? (
                <Suspense fallback={<section className="section-shell mt-4"><p className="empty-state">Loading viewer…</p></section>}>
                    <MaterialViewer id={viewerId} startEditing={viewerEditing} onNotice={setNotice} backLabel={TAB_LABELS[materialOrigin]}
                                    onBack={() => onBack ? onBack(materialOrigin) : navigateToTab(materialOrigin)} />
                </Suspense>
            ) : null}
            {tab === 'materials' && creatingMaterial ? (
                <Suspense fallback={null}>
                    <MaterialCreatePage
                        selectedTags={tagSelection}
                        filterTags={selectedFilterTags}
                        signedIn={Boolean(session)}
                        canContribute={canContribute}
                        backLabel={TAB_LABELS.materials}
                        onBack={() => onBack ? onBack('materials') : navigateToTab('materials')}
                        onSubmitted={(material) => {
                            setMaterials((current) => [material, ...current])
                            setNotice('Your learning material is in the admin approval queue.')
                            if (onBack) onBack('materials')
                            else navigateToTab('materials')
                        }}
                    />
                </Suspense>
            ) : null}
            {tab === 'materials' && viewerId === null && !creatingMaterial ? (
                <MaterialsPanel
                    materials={materials}
                    signedIn={Boolean(session)}
                    canContribute={canContribute}
                    isAdmin={isAdmin}
                    userId={session?.user.id ?? null}
                    loading={loading}
                    onUpload={() => { window.location.hash = MATERIAL_CREATE_HASH }}
                    onNotice={setNotice}
                    onDelete={(id) => {
                        setMaterials((current) => current.filter((m) => m.id !== id))
                        setNotice('Learning material deleted.')
                    }}
                />
            ) : null}
            {tab === 'materials' && viewerId === null && !creatingMaterial ? (
                <Pagination currentPage={materialsPage} totalPages={materialsTotalPages} onPageChange={(p) => setMaterialsPage(p)} />
            ) : null}

            {tab === 'faq' ? (
                <section className="zitouna-workspace zitouna-workspace--single section-shell">
                    <div className="discovery-panel">
                        <header className="materials-heading materials-heading--compact mb-4">
                            <div>
                                <p className="eyebrow">Curated from the forum</p>
                                <h2>Frequently asked questions</h2>
                                <p>One question, one clear answer, maintained by the IAC team.</p>
                            </div>
                        </header>
                        <div className="faq-list">{faq.map((entry) => <details key={entry.id}>
                            <summary>{entry.question}</summary>
                            <div className="faq-answer">
                                <p>{entry.answer}</p>
                                {entry.tags?.length ?
                                    <div className="tag-row">{entry.tags.map((tag) => <span key={tag.id}>#{tag.name}</span>)}</div> : null}
                            </div></details>)}</div>
                        {!loading && faq.length === 0 ?
                            <p className="empty-state">The FAQ is being curated. Useful forum questions will appear
                                here.</p> : null}
                        <Pagination currentPage={faqPage} totalPages={faqTotalPages} onPageChange={(p) => setFaqPage(p)} />
                    </div>
                </section>
            ) : null}

            {tab === 'roadmaps' ? (
                <section className="zitouna-workspace zitouna-workspace--single section-shell">
                    <div className="discovery-panel">
                        <header className="materials-heading materials-heading--compact mb-4">
                            <div>
                                <p className="eyebrow">Study Roadmaps</p>
                                <h2>Learning paths</h2>
                                <p>Explore curated study plans as interactive graphs, and build your own.</p>
                            </div>
                            {canContribute ? (
                                <button className="button button--gold" type="button"
                                        onClick={() => { window.location.hash = getRoadmapHash({name: 'create'}) }}>
                                    Create roadmap
                                </button>
                            ) : null}
                        </header>

                        <RoadmapFeedPage
                            key={roadmapsRefreshKey}
                            onOpenRoadmap={(roadmapId) => {
                                window.location.hash = getRoadmapHash({name: 'detail', roadmapId})
                            }}
                            sharedFilters={{query: query || undefined, tagIds: selectedTags}}
                            page={roadmapsPage}
                            size={PAGE_SIZE}
                            onTotalPages={setRoadmapsTotalPages}
                        />
                        <Pagination currentPage={roadmapsPage} totalPages={roadmapsTotalPages} onPageChange={(p) => setRoadmapsPage(p)} />
                    </div>
                </section>
            ) : null}

            {tab === 'forum' ? (
                <section className="zitouna-workspace zitouna-workspace--single section-shell">
                    <div className="discovery-panel">
                        <header className="materials-heading materials-heading--compact mb-4">
                            <div>
                                <p className="eyebrow">Community discussions</p>
                                <h2>Forum</h2>
                                <p>Browse the most recent discussions and join any thread.</p>
                            </div>
                            {canContribute ? (
                                <button className="button button--gold" type="button" onClick={startPost}>+ New post</button>
                            ) : null}
                        </header>

                        {!canContribute ? (
                            <MembersContributeNote>
                                {session
                                    ? 'Your account can browse every discussion. Ask an administrator for contributor access to start your own.'
                                    : 'Use the sign-in button above, then start a discussion or join one.'}
                            </MembersContributeNote>
                        ) : null}

                        {/* The heading spans the shell; the posts keep a narrower reading width. */}
                        <div className="mx-auto w-full max-w-240">
                            <PostFeed
                                reloadKey={forumReloadKey}
                                query={query || undefined}
                                tagIds={selectedTags.length > 0 ? selectedTags : undefined}
                                page={forumPage}
                                size={PAGE_SIZE}
                                onTotalPages={setForumTotalPages}
                                onOpenPost={onOpenPost}
                                onEditPost={onEditPost}
                            />
                            <Pagination currentPage={forumPage} totalPages={forumTotalPages} onPageChange={(p) => setForumPage(p)} />
                        </div>
                    </div>
                </section>
            ) : null}

            {isManagingTags && isAdmin ? (
                <section className="section-shell mt-4">
                    <BackLink label={TAB_LABELS.admin} onClick={() => onBack ? onBack('admin') : navigateToTab('admin')}/>
                    <TagManager tags={tags} tagTypes={tagTypes}
                                onCheck={(tag, name, typeId) => getTagEditImpact(tag.id, name, typeId)}
                                onSave={async (tag, name, typeId) => {
                                    const {needsFixing} = await updateTag(tag.id, name, typeId)
                                    notifyTagsUpdated()
                                    setTags(await getTags())
                                    // Contributions sent to "needs fixing" join the queue
                                    if (needsFixing > 0) await loadAdmin(adminPage)
                                    return needsFixing
                                }}/>
                </section>
            ) : null}

            {tab === 'admin' && isAdmin && !managingTags ? (
                <AdminPanel
                    review={review}
                    onBack={backToQueue}
                    loading={loading}
                    queue={queue}
                    queueTotal={adminTotalCount}
                    queuePage={adminPage}
                    queueTotalPages={adminTotalPages}
                    onQueuePageChange={(p) => void loadAdmin(p)}
                    proposals={proposals}
                    tagTypes={tagTypes}
                    faqs={faq}
                    onFaqChanged={() => loadAdmin(adminPage)}
                    availableTags={tags}
                    filters={adminFilters}
                    areas={adminAreas}
                    onAreasChange={setAdminAreas}
                    onModerate={async (item, decision, note) => {
                        setError(null)
                        try {
                            await moderate(item, decision, note)
                            if (decision === 'withdraw') setNotice('Submission withdrawn from review.')
                            if (review) backToQueue()
                            else await loadAdmin()
                        } catch (reason) {
                            setError(getApiErrorMessage(reason, 'Unable to update this submission.'))
                        }
                    }}
                    onEdit={async (item, payload) => {
                        await editQueuedItem(item, payload)
                        notifyTagsUpdated()
                        await loadAdmin(adminPage)
                    }}
                    onManageTags={() => { window.location.hash = TAG_MANAGER_HASH }}
                    onMergeTags={async (ids, name, typeId, field) => {
                        await mergeTags(ids, name, typeId, field)
                        notifyTagsUpdated()
                        await loadAdmin(adminPage)
                    }}
                    onTagDecision={async (tag, decision) => {
                        await decideTag(tag, decision, approvalType(tagTypes, tag)?.id)
                        if (decision === 'approve') notifyTagsUpdated()
                        await loadAdmin()
                    }}
                    // onCreateFaq={async (question, answer) => {
                    //   await createFaq({ question, answer, published: true })
                    //   setNotice('FAQ entry published.')
                    // }}
                    onCreateType={async (payload) => {
                        await createTagType(payload)
                        setNotice('Tag type created. Its validation rules are active.')
                        await loadAdmin()
                    }}
                    onCreateTag={async (payload) => {
                        await createTag(payload)
                        notifyTagsUpdated()
                        setTags(await getTags())
                        setNotice('Approved tag created.')
                        await loadAdmin()
                    }}
                />
            ) : null}
        </main>
    )
}

function MaterialsPanel({
                            materials,
                            signedIn,
                            canContribute,
                            isAdmin,
                            userId,
                            loading,
                            onUpload,
                            onDelete,
                            onNotice,
                        }: {
    materials: LearningMaterial[]
    signedIn: boolean
    canContribute: boolean
    isAdmin: boolean
    userId: number | null
    loading: boolean
    onUpload: () => void
    onDelete: (id: number) => void
    onNotice: (message: string) => void
}) {
    const [error, setError] = useState<string | null>(null)

    const handleDelete = async (materialId: number) => {
        const own = !isAdmin ? materials.find((material) => material.id === materialId) : undefined
        const askAdmin = own != null && (own.moderationStatus === 'APPROVED' || own.pendingRevision)
        if (!window.confirm(askAdmin
            ? 'Ask an administrator to delete this material? It stays published until they agree.'
            : 'Are you sure you want to delete this learning material?')) return
        try {
            if (isAdmin) {
                await deleteLearningMaterial(materialId)
                onDelete(materialId)
            } else if (await deleteOwnLearningMaterial(materialId) === 'deleted') {
                onDelete(materialId)
            } else {
                onNotice(DELETION_REQUESTED_NOTICE)
            }
        } catch (reason) {
            setError(getApiErrorMessage(reason, 'Unable to delete the material.'))
        }
    }

    return (
        <section className="zitouna-workspace zitouna-workspace--single section-shell">
            <div className="discovery-panel">
                <header className="materials-heading materials-heading--compact mb-4">
                    <div>
                        <p className="eyebrow">Learning materials</p>
                        <h2>Study resources with context.</h2>
                        <p>Browse by tags, or share a PDF, audio explanation, or video walkthrough.</p>
                    </div>
                    {canContribute ? (
                        <button className="button button--gold" type="button" onClick={onUpload}>
                            Upload material
                        </button>
                    ) : null}
                </header>

                {!canContribute ? (
                    <MembersContributeNote>
                        {signedIn
                            ? 'Your account can browse every learning material. Ask an administrator for contributor access to share your own.'
                            : 'Use the sign-in button above, then share the materials that helped you.'}
                    </MembersContributeNote>
                ) : null}

                {error ? <p className="form-error mb-4" role="alert">{error}</p> : null}
                <div className="material-grid">
                    {materials.map((material) => (
                        <MaterialCard key={material.id} material={material} isAdmin={isAdmin} onDelete={handleDelete}
                                      canEdit={canEditMaterial(material, canContribute, userId)}
                                      canDelete={canContribute && userId != null && userId === material.authorId && !material.deletionRequested} />
                    ))}
                </div>
                {!loading && materials.length === 0 ?
                    <p className="empty-state">No materials match these filters. Try removing a filter or be the first to contribute.</p> : null}
            </div>
        </section>
    )
}

function AdminPanel({
                        review,
                        onBack,
                        loading,
                        queue,
                        queueTotal,
                        queuePage,
                        queueTotalPages,
                        onQueuePageChange,
                        proposals,
                        tagTypes,
                        faqs,
                        onFaqChanged,
                        availableTags,
                        filters,
                        areas,
                        onAreasChange,
                        onModerate,
                        onEdit,
                        onMergeTags,
                        onManageTags,
                        onTagDecision,
                        onCreateType,
                        onCreateTag,
                    }: {
    review: ReturnType<typeof reviewFromHash>
    onBack: () => void
    loading: boolean
    queue: ModerationQueueItem[]
    queueTotal: number
    queuePage: number
    queueTotalPages: number
    onQueuePageChange: (page: number) => void
    proposals: ZitounaTag[]
    tagTypes: TagTypeDefinition[]
    faqs: FaqEntry[]
    onFaqChanged: () => Promise<void>
    availableTags: ZitounaTag[]
    filters: ContentFilters
    areas: ModerationQueueItem['area'][]
    onAreasChange: (areas: ModerationQueueItem['area'][]) => void
    onModerate: (item: ModerationQueueItem, decision: ModerationDecision, note: string) => Promise<void>
    onEdit: (item: ModerationQueueItem, payload: Record<string, unknown>) => Promise<void>
    onMergeTags: (ids: number[], name: string, typeId: number, field: string) => Promise<void>
    onManageTags: () => void
    onTagDecision: (tag: ZitounaTag, decision: 'approve' | 'reject') => Promise<void>
    onCreateType: (payload: TagTypePayload) => Promise<void>
    onCreateTag: (payload: TagCreatePayload) => Promise<void>
}) {
    // Labels for the ordered institutions; without them a form shows "Institution 1", "Institution 2"…
    const [typeLabelsText, setTypeLabelsText] = useState('')
    const [typeForm, setTypeForm] = useState<TagTypePayload>({
        name: '',
        field: 'TOPIC',
        minimumInstitutions: 0,
        minimumPrograms: 0,
        active: true
    })
    const [formError, setFormError] = useState<string | null>(null)
    const [saving, setSaving] = useState(false)
    const {createMutation, updateMutation, deleteMutation} = useFaqMutations();
    const [editingId, setEditingId] = useState<number | null>(null);
    const [mergeIds, setMergeIds] = useState<number[]>([])
    const [mergeName, setMergeName] = useState('')
    const [mergeTypeId, setMergeTypeId] = useState('')
    const [mergeTargetField, setMergeTargetField] = useState('')
    const [mergeError, setMergeError] = useState<string | null>(null)
    const mergeCandidates = [...proposals, ...availableTags].filter((tag, index, all) => all.findIndex((other) => other.id === tag.id) === index)
    const mergeField = mergeCandidates.find((tag) => tag.id === mergeIds[0])?.field
    const mergeConflict = mergeCandidates.find((tag) => tag.status !== 'REJECTED' && !mergeIds.includes(tag.id)
        && tag.name.trim().toLowerCase() === mergeName.trim().toLowerCase())
    const cancelMerge = () => {
        setMergeIds([])
        setMergeName('')
        setMergeTypeId('')
        setMergeTargetField('')
        setMergeError(null)
    }
    const [tagForm, setTagForm] = useState<TagCreatePayload>({name: '', typeId: tagTypes[0]?.id ?? 0})
    useEffect(() => {
        if (!tagForm.typeId && tagTypes.length > 0) setTagForm((current) => ({...current, typeId: tagTypes[0].id}))
    }, [tagForm.typeId, tagTypes])

    if (review) {
        return (
            <ReviewDetailPage key={`${review.area}-${review.id}`} onBack={onBack} loading={loading}
                              item={queue.find(entry => entry.area === review.area && entry.id === review.id)}
                              onModerate={onModerate} onEdit={onEdit}/>
        )
    }

    return (
        <section className="simple-panel section-shell admin-panel">
            <header><p className="eyebrow">Administration</p><h2>Approval queue</h2><p>Nothing is published until an
                admin has reviewed it. Comments remain immediate and can be removed separately.</p></header>
            <ContentSearchBar filters={filters} tags={availableTags} className="admin-filters"
                              eyebrow="Content awaiting review" heading="Find items to review"
                              label="Search and filter the approval queue"
                              hasExtraFilters={areas.length < allQueueAreas.length}
                              onClear={() => onAreasChange(allQueueAreas)}>
                <fieldset className="queue-area-filter">
                    <legend>Post type</legend>
                    {allQueueAreas.map((area) => (
                        <label key={area}>
                            <input type="checkbox" checked={areas.includes(area)}
                                   onChange={(event) => onAreasChange(event.target.checked
                                       ? [...areas, area]
                                       : areas.filter((other) => other !== area))}/>
                            {queueAreaLabels[area]}
                        </label>
                    ))}
                </fieldset>
            </ContentSearchBar>
            <div className="admin-grid">
                <div><h3>Content awaiting review <span>{queueTotal}</span></h3>{queue.length > 0 ? (
                    <ul className="queue-list">{queue.map((item) => <li key={`${item.area}-${item.id}`}><QueueRow item={item}/></li>)}</ul>
                ) : null}{!loading && queue.length === 0 ? <p className="empty-state">{filters.query || filters.tagIds.length > 0 || areas.length < allQueueAreas.length
                    ? 'No content matches these filters.'
                    : 'The content queue is clear.'}</p> : null}
                    <Pagination currentPage={queuePage} totalPages={queueTotalPages} onPageChange={onQueuePageChange} />
                </div>
                <div><h3>Proposed tags <span>{proposals.length}</span></h3>{proposals.map((tag) => (
                    <article className="review-card" key={tag.id}><small>{fieldLabels[tag.field]}</small>
                        <label className="flex items-center gap-1.5"><input type="checkbox" checked={mergeIds.includes(tag.id)} onChange={(event) => {
                            setMergeIds(event.target.checked ? [...mergeIds, tag.id] : mergeIds.filter((id) => id !== tag.id))
                            if (event.target.checked && mergeIds.length === 0) {
                                setMergeName(tag.name)
                                setMergeTargetField(tag.field)
                                setMergeTypeId(String(tagTypes.find((type) => type.name === tag.type && type.field === tag.field)?.id ?? ''))
                            }
                        }} /> Select to merge</label>
                        <h4>{tag.name}</h4><p>Proposed type: {tag.type}
                            {approvalType(tagTypes, tag) && approvalType(tagTypes, tag)?.name !== tag.type
                                ? ` (inactive). Accepting uses ${approvalType(tagTypes, tag)?.name}.`
                                : null}</p>
                        <div>
                            <button onClick={() => void onTagDecision(tag, 'approve')}>Accept</button>
                            <button className="danger" onClick={() => void onTagDecision(tag, 'reject')}>Reject</button>
                        </div>
                    </article>
                ))}{mergeIds.length >= 1 ? (
                    <form className="review-card grid gap-3" onSubmit={async (event) => {
                        event.preventDefault()
                        setMergeError(null)
                        try {
                            await onMergeTags(mergeIds, mergeName.trim(), Number(mergeTypeId), mergeTargetField)
                            cancelMerge()
                        } catch (reason) {
                            setMergeError(getApiErrorMessage(reason, 'Unable to merge the tags.'))
                        }
                    }}>
                        <h3>Merge tags</h3>
                        <div>
                            {mergeIds.map((id) => (
                                <button type="button" key={id} aria-label={`Remove ${mergeCandidates.find((tag) => tag.id === id)?.name ?? id} from the merge`}
                                        onClick={() => {
                                            const rest = mergeIds.filter((other) => other !== id)
                                            if (rest.length === 0) cancelMerge()
                                            else setMergeIds(rest)
                                        }}>{mergeCandidates.find((tag) => tag.id === id)?.name ?? id} ✕</button>
                            ))}
                        </div>
                        <label className="grid gap-1.5">Add a tag to the merge
                            <select value="" onChange={(event) => event.target.value && setMergeIds([...mergeIds, Number(event.target.value)])}>
                                <option value="">Choose a tag</option>
                                {mergeCandidates.filter((tag) => tag.field === mergeField && tag.status !== 'REJECTED' && !mergeIds.includes(tag.id))
                                    .map((tag) => <option key={tag.id} value={tag.id}>{tag.name}</option>)}
                            </select>
                        </label>
                        <label className="grid gap-1.5">Final tag name<input required maxLength={120} value={mergeName} onChange={(event) => setMergeName(event.target.value)} /></label>
                        <label className="grid gap-1.5">Tag field
                            <select required value={mergeTargetField} onChange={(event) => {
                                setMergeTargetField(event.target.value)
                                setMergeTypeId('')
                            }}>
                                {Object.entries(fieldLabels).map(([field, label]) => <option key={field} value={field}>{label}</option>)}
                            </select>
                        </label>
                        <label className="grid gap-1.5">Tag type
                            <select required value={mergeTypeId} onChange={(event) => setMergeTypeId(event.target.value)}>
                                <option value="" disabled>Choose a tag type</option>
                                {tagTypes.filter((type) => type.active && type.field === mergeTargetField)
                                    .map((type) => <option key={type.id} value={type.id}>{type.name} · {fieldLabels[type.field]}</option>)}
                            </select>
                        </label>
                        {mergeConflict ? (
                            <p className="form-error">A tag named “{mergeConflict.name}” already exists and is not part of this merge. Add it to the merge, or choose a different name.</p>
                        ) : null}
                        {mergeError ? <p className="form-error">{mergeError}</p> : null}
                        <div>
                            {mergeConflict ? <button type="button" onClick={() => setMergeIds([...mergeIds, mergeConflict.id])}>Add “{mergeConflict.name}” to the merge</button> : null}
                            <button type="submit" disabled={mergeIds.length < 2 || !mergeName.trim() || !mergeTypeId || !mergeTargetField || Boolean(mergeConflict)}>Confirm</button>
                            <button type="button" onClick={cancelMerge}>Cancel</button>
                        </div>
                    </form>
                ) : null}{!loading && proposals.length === 0 ?
                    <p className="empty-state">No tag proposals are waiting.</p> : null}
                    <button type="button" className="admin-manage-tags" onClick={onManageTags}>Manage tags</button>
                </div>
            </div>
            <div className="admin-tools">
                <form className="review-card" onSubmit={async (event) => {
                    event.preventDefault()
                    setSaving(true)
                    setFormError(null)
                    try {
                        await onCreateTag(tagForm)
                        setTagForm({name: '', typeId: tagForm.typeId, parentId: null})
                    } catch (reason) {
                        setFormError(getApiErrorMessage(reason, 'Unable to create the tag.'))
                    } finally {
                        setSaving(false)
                    }
                }}>
                    <h3>Create an approved tag</h3>
                    <label>Name<input required maxLength={120} value={tagForm.name} onChange={(event) => setTagForm({...tagForm, name: event.target.value})} /></label>
                    <label>Tag type<select required value={tagForm.typeId || ''} onChange={(event) => setTagForm({...tagForm, typeId: Number(event.target.value), parentId: null})}>
                        <option value="" disabled>Choose a tag type</option>
                        {tagTypes.map((type) => <option key={type.id} value={type.id}>{type.name} · {fieldLabels[type.field]}</option>)}
                    </select></label>
                    {tagTypes.find((type) => type.id === tagForm.typeId)?.field === 'SUBTOPIC' ? (
                        <label>Approved parent topic or subtopic<select required value={tagForm.parentId ?? ''} onChange={(event) => setTagForm({...tagForm, parentId: Number(event.target.value)})}>
                            <option value="">Choose a parent</option>
                            {availableTags.filter((tag) => tag.field === 'TOPIC'
                                || (tag.field === 'SUBTOPIC' && availableTags.some((parent) => parent.id === tag.parentId && parent.field === 'TOPIC')))
                                .map((tag) => <option key={tag.id} value={tag.id}>{tag.name}</option>)}
                        </select></label>
                    ) : null}
                    <button disabled={saving || !tagForm.typeId} type="submit">Create approved tag</button>
                </form>

                {/* NEW FAQ MANAGEMENT SECTION */}
                <div className="faq-manager"
                     style={{gridColumn: '1 / -1', marginTop: '2rem', borderTop: '1px solid var(--line)', paddingTop: '2rem'}}>
                    <h3>Manage FAQs</h3>

                    {/* Create Form */}
                    <div className="review-card" style={{marginBottom: '2rem', border: '2px solid var(--gold-500)'}}>
                        <div className="review-card-header"><h4>Draft New FAQ</h4></div>
                        <div className="review-card-body">
                            <FaqForm availableTags={availableTags} onSubmit={(data) => {
                                createMutation.mutate(data, {onSuccess: () => void onFaqChanged()});
                            }}/>
                        </div>
                    </div>

                    {/* List Existing FAQs */}
                    <div className="faq-list">
                        {faqs.map(faq => (
                            <div key={faq.id} className="review-card">
                                <div className="review-card-header">
                                    <h4>{faq.question}</h4>
                                    <div style={{display: 'flex', gap: '0.5rem'}}>
                                        <button onClick={() => setEditingId(editingId === faq.id ? null : faq.id)}>
                                            {editingId === faq.id ? 'Cancel' : 'Edit'}
                                        </button>
                                        <button className="danger" onClick={() => {
                                            if (window.confirm('Delete this FAQ?')) deleteMutation.mutate(faq.id, {onSuccess: () => void onFaqChanged()});
                                        }}>Delete
                                        </button>
                                    </div>
                                </div>
                                <div className="review-card-body">
                                    <p>{faq.answer}</p>
                                    <div className="tag-row">
                                        {!faq.published && <span style={{color: 'var(--gold-500)'}}>[Draft]</span>}
                                        {faq.tags?.map(tag => <span key={tag.id}>#{tag.name}</span>)}
                                    </div>
                                </div>
                                {/* Edit Form */}
                                {editingId === faq.id && (
                                    <FaqForm initialData={faq} availableTags={availableTags} onSubmit={(data) => {
                                        updateMutation.mutate({id: faq.id, data: data as any}, {
                                            onSuccess: () => {
                                                setEditingId(null);
                                                void onFaqChanged();
                                            }
                                        });
                                    }}/>
                                )}
                            </div>
                        ))}
                    </div>
                </div>

                <form onSubmit={async (event) => {
                    event.preventDefault();
                    setSaving(true);
                    setFormError(null)
                    try {
                        const institutionLabels = typeForm.minimumInstitutions >= 2
                            ? typeLabelsText.split(',').map((label) => label.trim()).filter(Boolean)
                            : []
                        await onCreateType({...typeForm, institutionLabels});
                        setTypeLabelsText('')
                        setTypeForm({
                            name: '',
                            field: 'TOPIC',
                            minimumInstitutions: 0,
                            minimumPrograms: 0,
                            active: true
                        })
                    } catch (reason) {
                        setFormError(getApiErrorMessage(reason, 'Unable to create the tag type.'))
                    } finally {
                        setSaving(false)
                    }
                }}>
                    <h3>Create a tag type</h3>
                    <label>Name<input required maxLength={80} value={typeForm.name} onChange={(event) => setTypeForm({
                        ...typeForm,
                        name: event.target.value
                    })}/></label>
                    <label>Field<select value={typeForm.field} onChange={(event) => setTypeForm({
                        ...typeForm,
                        field: event.target.value as TagField
                    })}>{(Object.keys(fieldLabels) as TagField[]).map((field) => <option key={field}
                                                                                         value={field}>{fieldLabels[field]}</option>)}</select></label>
                    <label>Required institutions<input min={0} max={10} type="number"
                                                       value={typeForm.minimumInstitutions}
                                                       onChange={(event) => setTypeForm({
                                                           ...typeForm,
                                                           minimumInstitutions: Number(event.target.value)
                                                       })}/></label>
                    {typeForm.minimumInstitutions >= 2 ? (
                        <label>Institution labels (optional, comma-separated)<input maxLength={200}
                                                       placeholder="e.g. Home, Host"
                                                       value={typeLabelsText}
                                                       onChange={(event) => setTypeLabelsText(event.target.value)}/></label>
                    ) : null}
                    <label>Required programs<input min={0} max={10} type="number" value={typeForm.minimumPrograms}
                                                   onChange={(event) => setTypeForm({
                                                       ...typeForm,
                                                       minimumPrograms: Number(event.target.value)
                                                   })}/></label>
                    <button disabled={saving} type="submit">Create tag type</button>
                </form>
            </div>
            {formError ? <p className="form-error">{formError}</p> : null}
        </section>
    )
}

// Subcomponent placed at the very bottom of the file
function FaqForm({initialData, availableTags: _availableTags, onSubmit}: {
    initialData?: FaqEntry;
    availableTags: ZitounaTag[];
    onSubmit: (data: { question: string; answer: string; published: boolean; tags: Record<string, unknown> }) => void;
}) {
    const [question, setQuestion] = useState(initialData?.question || '');
    const [answer, setAnswer] = useState(initialData?.answer || '');
    const [published, setPublished] = useState(initialData?.published ?? true);

    // Convert initial tag IDs into TagItem objects
    const [selectedTags, setSelectedTags] = useState<TagItem[]>(
        initialData?.tags?.map((t) => ({id: t.id, name: t.name, field: t.field, parentId: t.parentId, status: t.status, type: t.type})) || []
    );
    const [proposals, setProposals] = useState<TagProposalItem[]>([]);
    const [tagProblems, setTagProblems] = useState<string[]>([]);
    const hasNoTags = selectedTags.length === 0 && proposals.length === 0;

    return (
        <form onSubmit={(e) => {
            e.preventDefault();
            if (tagProblems.length > 0 || hasNoTags) return;
            onSubmit({
                question,
                answer,
                published,
                tags: {...buildTagSelection(selectedTags, proposals)},
            });
        }}>
            <label>Question
                <input required value={question} onChange={e => setQuestion(e.target.value)}/>
            </label>

            <label>Answer
                <textarea required rows={4} value={answer} onChange={e => setAnswer(e.target.value)}/>
            </label>

            {/* Replaced checkbox list with TagAutocomplete */}
            <TagAutocomplete
                selectedTags={selectedTags}
                onChange={setSelectedTags}
                proposals={proposals}
                onProposalsChange={setProposals}
                allowProposals
                checkRules
                onRuleProblemsChange={setTagProblems}
                placeholder="Add relevant tags..."
            />

            <label style={{display: 'flex', alignItems: 'center', gap: '0.5rem', marginTop: '1rem'}}>
                <input type="checkbox" checked={published} onChange={e => setPublished(e.target.checked)}/> Publish
                immediately
            </label>

            <button type="submit" className="disabled:cursor-not-allowed disabled:opacity-50" disabled={tagProblems.length > 0 || hasNoTags} style={{marginTop: '1rem'}}>{initialData ? 'Save Changes' : 'Create FAQ'}</button>
        </form>
    );
}
