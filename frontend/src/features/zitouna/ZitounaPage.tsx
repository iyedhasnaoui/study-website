import {lazy, Suspense, useEffect, useMemo, useRef, useState, type FormEvent, type ReactNode} from 'react'
import {MembersContributeNote} from '../../components/MembersContributeNote'
import {buildTagSelection, orderInstitutions, TagAutocomplete, type TagItem, type TagProposalItem, type TagSelection} from '../../components/TagAutocomplete'
import {RoadmapAutocomplete} from '../../components/RoadmapAutocomplete'
import {Pagination} from '../../components/Pagination'
import {MaterialCard} from './components/MaterialCard'
import {ContentSearchBar} from './components/ContentSearchBar'
import {formatShortDate} from '../../lib/formatDate'
import {useContentFilters, type ContentFilters} from './hooks/useContentFilters'
import {useFaqMutations} from './hooks/useFaqMutations'
import {useAuth} from '../../auth/AuthContext'
import {getApiErrorMessage} from '../../lib/apiClient'
import {PostFeed} from '../forum/components/PostFeed'
import {ReviewFileList} from './ReviewFileList'
import {readReviewFiles} from './reviewFiles'
import {RoadmapFeedPage} from '../roadmap/RoadmapFeedPage'
import {getRoadmapHash} from '../roadmap/roadmapRoutes'

import {
    // createFaq,
    createTagType,
    createTag,
    decideTag,
    deleteLearningMaterial,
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
    submitLearningMaterial,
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
import {BackLink} from '../../components/BackLink'
import {forgetDiscoverOrigins, getZitounaOrigin, rememberDiscoverOrigin} from '../../lib/zitounaOrigin'
import {getForumHash} from '../forum/forumRoutes'
import './zitouna.css'

const validTabs: ZitounaTab[] = ['discover', 'materials', 'faq', 'admin', 'roadmaps', 'forum']

const MaterialViewer = lazy(() => import('./components/MaterialViewer'))

const TAG_MANAGER_HASH = '#zitouna/admin/tags'

const getMaterialIdFromHash = (hash: string): number | null => {
    const match = /^#zitouna\/materials\/(\d+)$/.exec(hash)
    return match ? Number(match[1]) : null
}

function reviewFromHash(hash: string) {
    const match = /^#zitouna\/admin\/(FORUM|LEARNING_MATERIAL|ROADMAP)\/(\d+)$/.exec(hash)
    return match ? {area: match[1] as ModerationQueueItem['area'], id: Number(match[2])} : null
}

function getZitounaTabFromHash(hash: string): ZitounaTab | undefined {
    if (reviewFromHash(hash)) return 'admin'
    if (hash === '#zitouna') return 'discover'
    if (!hash.startsWith('#zitouna/')) return undefined
    if (hash === TAG_MANAGER_HASH) return 'admin'
    const sub = getMaterialIdFromHash(hash) !== null ? 'materials' : hash.slice('#zitouna/'.length)
    return validTabs.includes(sub as ZitounaTab) ? (sub as ZitounaTab) : undefined
}

interface ZitounaPageProps {
    onCreatePost: () => void
    onRequireLogin: () => void
    onOpenPost?: (postId: number) => void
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

const queueAreaLabels: Record<ModerationQueueItem['area'], string> = {
    FORUM: 'Forum post',
    ROADMAP: 'Roadmap',
    LEARNING_MATERIAL: 'Learning material',
}

const allQueueAreas = Object.keys(queueAreaLabels) as ModerationQueueItem['area'][]

const DETAILS_PREVIEW = 300

function QueueItemDetails({area, details, fullPage}: {area: string; fullPage: boolean; details: Record<string, unknown>}): ReactNode {
    const [expandedBlocks, setExpandedBlocks] = useState<Set<string>>(new Set())
    const str = (v: unknown): string => (v == null || v === '' ? '' : String(v))
    const tags = (v: unknown): string[] => {
        if (Array.isArray(v)) return v.filter((t) => typeof t === 'string').map(String)
        return []
    }

    const toggleBlock = (id: string) => {
        setExpandedBlocks((prev) => {
            const next = new Set(prev)
            if (next.has(id)) next.delete(id)
            else next.add(id)
            return next
        })
    }

    const renderTextBlock = (text: string, label: string, blockId?: string): ReactNode => {
        if (!text) return null
        const id = blockId ?? label
        const isLong = !fullPage && text.length > DETAILS_PREVIEW
        const isExpanded = expandedBlocks.has(id)
        return (
            <div className="min-w-0 overflow-hidden">
                <div className="text-xs font-bold uppercase tracking-widest text-(--gold-600) dark:text-(--gold-400) mb-1">{label}</div>
                <p className="break-words flex-none text-sm leading-6 overflow-hidden" style={{maxWidth: '100%', wordBreak: 'break-word', overflowWrap: 'break-word'}}>
                    {isLong && !isExpanded ? `${text.slice(0, DETAILS_PREVIEW).trimEnd()}…` : text}
                </p>
                {isLong ? (
                    <button
                        type="button"
                        onClick={() => toggleBlock(id)}
                        className="mt-1 text-sm font-semibold text-(--gold-600) underline dark:text-(--gold-400)"
                    >
                        {isExpanded ? 'Show less' : 'Show more'}
                    </button>
                ) : null}
            </div>
        )
    }

    const renderMetaField = (label: string, value: string): ReactNode => {
        if (!value) return null
        return (
            <div className="min-w-0">
                <div className="text-xs font-bold uppercase tracking-widest text-(--gold-600) dark:text-(--gold-400)">{label}</div>
                <div className="text-sm leading-6 break-words flex-none" style={{maxWidth: '100%', wordBreak: 'break-word', overflowWrap: 'break-word'}}>{value}</div>
            </div>
        )
    }

    const renderTagList = (tagList: string[], label: string): ReactNode => tagList.length > 0 ? (
        <div className="min-w-0">
            <div className="text-xs font-bold uppercase tracking-widest text-(--gold-600) dark:text-(--gold-400) mb-1">{label}</div>
            <div className="flex flex-wrap gap-1">
                {tagList.map((tag) => (
                    <span key={tag} className="tag-pill">#{tag}</span>
                ))}
            </div>
        </div>
    ) : null

    // An edit of approved content: what readers see now, next to the pending version below it.
    const renderPublished = (id: string, textLabel: string, textKey: string): ReactNode => {
        const publishedTitle = str(details.publishedTitle)
        const publishedText = str(details[textKey])
        const publishedTags = tags(details.publishedTags)
        if (!publishedTitle && !publishedText && publishedTags.length === 0) return null
        return (
            <div className="space-y-2 border-l-2 border-(--line) pl-3 dark:border-[rgba(221,181,91,.16)]">
                {publishedTitle ? renderMetaField('Published title', publishedTitle) : null}
                {renderTextBlock(publishedText, textLabel, id)}
                {renderTagList(publishedTags, 'Published tags')}
            </div>
        )
    }

    if (area === 'FORUM') {
        const reviewKind = str(details.reviewKind)
        const content = str(details.content)
        const version = details.version
        const tagList = tags(details.tags)

        return (
            <div className="space-y-3">
                {version != null ? <div className="text-xs text-slate-500 dark:text-zinc-400">Version {String(version)}</div> : null}
                {reviewKind ? <div className="text-sm font-semibold text-(--gold-600) dark:text-(--gold-400)">{reviewKind}</div> : null}
                {tagList.length > 0 ? (
                    <div className="min-w-0">
                        <div className="text-xs font-bold uppercase tracking-widest text-(--gold-600) dark:text-(--gold-400) mb-1">Tags</div>
                        <div className="flex flex-wrap gap-1">
                            {tagList.map((tag) => (
                                <span key={tag} className="tag-pill">#{tag}</span>
                            ))}
                        </div>
                    </div>
                ) : null}
                {reviewKind ? renderPublished('forum-published-content', 'Published content', 'publishedContent') : null}
                {renderTextBlock(content, reviewKind ? 'Pending content' : 'Content', 'forum-content')}
                <ReviewFileList fullPage={fullPage} files={readReviewFiles(details.reviewFiles)} />
            </div>
        )
    }

    if (area === 'LEARNING_MATERIAL') {
        const reviewKind = str(details.reviewKind)
        const type = str(details.type)
        const description = str(details.description)
        const tagList = tags(details.tags)
        const grade = str(details.grade)
        const solutionApproach = str(details.solutionApproach)
        const method = str(details.method)
        const roadmap = str(details.roadmap)
        const filename = str(details.filename)

        return (
            <div className="space-y-3">
                <div className="flex flex-wrap gap-2 items-center">
                    {type ? (
                        <span className="inline-block px-2 py-0.5 text-xs font-bold uppercase tracking-widest rounded-md bg-(--gold-500)/15 text-(--gold-600) dark:text-(--gold-400)">
                            {type}
                        </span>
                    ) : null}
                    {filename && !fullPage ? (
                        <span className="text-xs text-slate-500 dark:text-zinc-400 italic">📎 {filename}</span>
                    ) : null}
                </div>
                {reviewKind ? <div className="text-sm font-semibold text-(--gold-600) dark:text-(--gold-400)">{reviewKind}</div> : null}
                {reviewKind ? renderPublished('lm-published-description', 'Published description', 'publishedDescription') : null}
                {renderTextBlock(description, reviewKind ? 'Pending description' : 'Description', 'lm-description')}
                {tagList.length > 0 ? (
                    <div className="min-w-0">
                        <div className="text-xs font-bold uppercase tracking-widest text-(--gold-600) dark:text-(--gold-400) mb-1">Tags</div>
                        <div className="flex flex-wrap gap-1">
                            {tagList.map((tag) => (
                                <span key={tag} className="tag-pill">#{tag}</span>
                            ))}
                        </div>
                    </div>
                ) : null}
                <div className="grid grid-cols-1 sm:grid-cols-2 gap-2">
                    {renderMetaField('Grade', grade)}
                    {renderMetaField('Solution approach', solutionApproach)}
                    {renderMetaField('Method used', method)}
                    {renderMetaField('Roadmap followed', roadmap)}
                </div>
                <ReviewFileList fullPage={fullPage} files={readReviewFiles(details.reviewFiles)} />
            </div>
        )
    }

    if (area === 'ROADMAP') {
        const reviewKind = str(details.reviewKind)
        const description = str(details.description)
        const tagList = tags(details.tags)
        return (
            <div className="space-y-3">
                {reviewKind ? <div className="text-sm font-semibold text-(--gold-600) dark:text-(--gold-400)">{reviewKind}</div> : null}
                {reviewKind ? renderPublished('roadmap-published-description', 'Published description', 'publishedDescription') : null}
                {renderTextBlock(description, reviewKind ? 'Pending description' : 'Description', 'roadmap-description')}
                {tagList.length > 0 ? (
                    <div className="min-w-0">
                        <div className="text-xs font-bold uppercase tracking-widest text-(--gold-600) dark:text-(--gold-400) mb-1">Tags</div>
                        <div className="flex flex-wrap gap-1">
                            {tagList.map((tag) => (
                                <span key={tag} className="tag-pill">#{tag}</span>
                            ))}
                        </div>
                    </div>
                ) : null}
            </div>
        )
    }

    // Fallback: render unknown keys
    return (
        <div className="space-y-2">
            {Object.entries(details).map(([key, value]) => {
                if (Array.isArray(value)) {
                    return (
                        <div key={key} className="min-w-0">
                            <div className="text-xs font-bold uppercase tracking-widest text-(--gold-600) dark:text-(--gold-400)">{key}</div>
                            <div className="flex flex-wrap gap-1 mt-1">
                                {value.map((v, i) => (
                                    <span key={i} className="inline-block px-2 py-0.5 text-xs font-semibold rounded-md bg-slate-100 text-slate-700 dark:bg-slate-700 dark:text-slate-200">
                                        {String(v)}
                                    </span>
                                ))}
                            </div>
                        </div>
                    )
                }
                return renderMetaField(key, String(value))
            })}
        </div>
    )
}

export function ZitounaPage({onCreatePost, onRequireLogin, onOpenPost, onBack}: ZitounaPageProps) {
    const {session, canContribute} = useAuth()
    const isAdmin = Boolean(session?.user.roles?.includes('ADMIN'))
    const [tab, setTab] = useState<ZitounaTab>(() => getZitounaTabFromHash(window.location.hash) ?? 'discover')
    const [review, setReview] = useState(() => reviewFromHash(window.location.hash))
    const backToQueue = () => onBack ? onBack('admin') : navigateToTab('admin')
    const [viewerId, setViewerId] = useState<number | null>(() => getMaterialIdFromHash(window.location.hash))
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
            {viewerId === null ? (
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

            <ZitounaTabs active={tab} isAdmin={isAdmin} onSelect={navigateToTab} muted={isViewingMaterial || isManagingTags}
                         sticky={!isViewingMaterial && !isManagingTags && !review}/>

            {tab !== 'admin' && viewerId === null ? (
                <ContentSearchBar filters={sharedFilters} tags={tags} className="section-shell" compact={tab !== 'discover'}
                                  eyebrow="Explore Zitouna" heading="Find the right resource"
                                  label="Search and filter Zitouna content"/>
            ) : null}

            {notice ? (
                <div className="zitouna-notice section-shell flex items-center justify-between" role="status">
                    <span>{notice}</span>
                    <button type="button" className="ml-4 font-bold opacity-70 hover:opacity-100" onClick={() => setNotice(null)}>
                        ✕
                    </button>
                </div>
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
                    <MaterialViewer id={viewerId} backLabel={TAB_LABELS[materialOrigin]}
                                    onBack={() => onBack ? onBack(materialOrigin) : navigateToTab(materialOrigin)} />
                </Suspense>
            ) : null}
            {tab === 'materials' && viewerId === null ? (
                <MaterialsPanel
                    materials={materials}
                    selectedTags={tagSelection}
                    filterTags={selectedFilterTags}
                    signedIn={Boolean(session)}
                    canContribute={canContribute}
                    isAdmin={isAdmin}
                    loading={loading}
                    onSubmitted={(material) => {
                        setMaterials((current) => [material, ...current])
                        setNotice('Your learning material is in the admin approval queue.')
                    }}
                    onDelete={(id) => {
                        setMaterials((current) => current.filter((m) => m.id !== id))
                        setNotice('Learning material deleted.')
                    }}
                />
            ) : null}
            {tab === 'materials' && viewerId === null ? (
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
                        {loading ? <p className="empty-state">Loading answers…</p> : null}
                        <div className="faq-list">{faq.map((entry) => <details key={entry.id}>
                            <summary>{entry.question}</summary>
                            <p>{entry.answer}</p>
                            <div className="tag-row">{entry.tags?.map((tag) => <span key={tag.id}>#{tag.name}</span>)}</div></details>)}</div>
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
                    onModerate={async (item, decision) => {
                        setError(null)
                        try {
                            await moderate(item, decision)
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

// Grade: optional, 1.0–4.0 inclusive, at most one decimal place (mirrors the server-side pattern).
const GRADE_PATTERN = /^(?:[1-3](?:\.\d)?|4(?:\.0)?)$/

function getGradeError(value: string): string | null {
    const grade = value.trim()
    if (grade === '') return null
    return GRADE_PATTERN.test(grade) ? null : 'Grade must be a number between 1.0 and 4.0 with at most one decimal place.'
}

function MaterialsPanel({
                            materials,
                            selectedTags,
                            filterTags,
                            signedIn,
                            canContribute,
                            isAdmin,
                            loading,
                            onSubmitted,
                            onDelete,
                        }: {
    materials: LearningMaterial[]
    selectedTags: TagSelection
    filterTags: TagItem[]
    signedIn: boolean
    canContribute: boolean
    isAdmin: boolean
    loading: boolean
    onSubmitted: (material: LearningMaterial) => void
    onDelete: (id: number) => void
}) {
    const [open, setOpen] = useState(false)
    const [submitting, setSubmitting] = useState(false)
    const [error, setError] = useState<string | null>(null)
    const [file, setFile] = useState<File | null>(null)
    const [formTags, setFormTags] = useState<TagItem[]>([])
    const [tagProposals, setTagProposals] = useState<TagProposalItem[]>([])
    const [tagProblems, setTagProblems] = useState<string[]>([])
    // A field the member leaves empty keeps the active filter's tags (see the merge in submit)
    const fields: TagField[] = ['INSTITUTION', 'PROGRAM', 'TOPIC', 'SUBTOPIC']
    const ruleTags = fields.flatMap((field) => {
        const picked = formTags.filter((tag) => tag.field === field)
        return picked.length > 0 ? picked : filterTags.filter((tag) => tag.field === field)
    })
    const [form, setForm] = useState({
        title: '',
        description: '',
        gradeNote: '',
        solutionApproach: '',
        methodUsed: '',
        roadmapFollowed: '',
    })

    const submit = async (event: FormEvent) => {
        event.preventDefault()
        const gradeError = getGradeError(form.gradeNote)
        if (gradeError) {
            setError(gradeError)
            return
        }
        if (!file) {
            setError('Choose a PDF, audio, or video file.')
            return
        }
        setSubmitting(true)
        setError(null)
        const type = file.type === 'application/pdf' ? 'PDF' : file.type.startsWith('audio/') ? 'AUDIO' : 'VIDEO'

        // Only the fields the member filled in replace the filter's (the institutions keep their chosen order)
        const builtTagSelection = Object.fromEntries(
            Object.entries(buildTagSelection(formTags, tagProposals)).filter(([, value]) => value !== undefined))

        // Merge with pre-filtered tagSelection from the Zitouna filter panel (user autocomplete takes precedence)
        const tagPayload = {
            ...selectedTags,
            ...builtTagSelection,
        }

        try {
            const material = await submitLearningMaterial({ ...form, gradeNote: form.gradeNote.trim(), type, tags: tagPayload }, file)
            onSubmitted(material)
            setOpen(false)
            setFile(null)
            setFormTags([])
            setTagProposals([])
            setForm({
                title: '',
                description: '',
                gradeNote: '',
                solutionApproach: '',
                methodUsed: '',
                roadmapFollowed: '',
            })
        } catch (reason) {
            setError(getApiErrorMessage(reason, 'Unable to submit the material.'))
        } finally {
            setSubmitting(false)
        }
    }

    const handleDelete = async (materialId: number) => {
        if (!window.confirm('Are you sure you want to delete this learning material?')) return
        try {
            await deleteLearningMaterial(materialId)
            onDelete(materialId)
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
                        <button className="button button--gold" type="button" onClick={() => setOpen(!open)}>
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

                {open ? (
                    <form className="material-form" onSubmit={submit}>
                        <label>Title<input required maxLength={200} value={form.title} onChange={(event) => setForm({ ...form, title: event.target.value })} /></label>
                        <label className="material-form__wide">Description<textarea rows={4} value={form.description} onChange={(event) => setForm({ ...form, description: event.target.value })} /></label>
                        <label>Your grade in the subject<input inputMode="decimal" value={form.gradeNote} onChange={(event) => setForm({ ...form, gradeNote: event.target.value })} placeholder="Optional — 1.0 to 4.0, e.g. 1.7" /></label>
                        <label>How you got to the solution<input value={form.solutionApproach} onChange={(event) => setForm({ ...form, solutionApproach: event.target.value })} /></label>
                        <label>Method used<input value={form.methodUsed} onChange={(event) => setForm({ ...form, methodUsed: event.target.value })} /></label>
                        <RoadmapAutocomplete value={form.roadmapFollowed} onChange={(roadmapFollowed) => setForm({ ...form, roadmapFollowed })} />

                        <div className="material-form__wide">
                            <TagAutocomplete
                                selectedTags={formTags}
                                onChange={setFormTags}
                                proposals={tagProposals}
                                onProposalsChange={setTagProposals}
                                allowProposals
                                checkRules
                                ruleTags={ruleTags}
                                onRuleProblemsChange={setTagProblems}
                                placeholder="Add relevant tags..."
                            />
                        </div>

                        <label className="material-form__wide file-field">File<input required type="file" accept="application/pdf,audio/*,video/*" onChange={(event) => setFile(event.target.files?.[0] ?? null)} /></label>
                        {error ? <p className="form-error material-form__wide">{error}</p> : null}
                        <button className="button button--gold material-form__wide disabled:cursor-not-allowed disabled:opacity-50" disabled={submitting || tagProblems.length > 0 || (ruleTags.length === 0 && tagProposals.length === 0)} type="submit">{submitting ? 'Submitting…' : 'Send for approval'}</button>
                    </form>
                ) : null}

                {loading ? <p className="empty-state">Loading materials…</p> : null}
                <div className="material-grid">
                    {materials.map((material) => (
                        <MaterialCard key={material.id} material={material} isAdmin={isAdmin} onDelete={handleDelete} />
                    ))}
                </div>
                {!loading && materials.length === 0 ?
                    <p className="empty-state">No materials match these filters. Try removing a filter or be the first to contribute.</p> : null}
            </div>
        </section>
    )
}

function QueueEditForm({item, onSave, onCancel}: {
    item: ModerationQueueItem
    onSave: (payload: Record<string, unknown>) => Promise<void>
    onCancel: () => void
}) {
    const d = item.details
    const str = (v: unknown): string => (v == null ? '' : String(v))
    const [form, setForm] = useState({
        title: item.title,
        text: str(item.area === 'FORUM' ? d.content : d.description),
        gradeNote: str(d.grade),
        solutionApproach: str(d.solutionApproach),
        methodUsed: str(d.method),
        roadmapFollowed: str(d.roadmap),
    })
    const [tags, setTags] = useState<TagItem[]>(() => orderInstitutions(
        Array.isArray(d.tagItems) ? (d.tagItems as TagItem[]) : [],
        Array.isArray(d.institutionOrder) ? (d.institutionOrder as number[]) : undefined))
    const [proposals, setProposals] = useState<TagProposalItem[]>([])
    const [tagProblems, setTagProblems] = useState<string[]>([])
    const [error, setError] = useState<string | null>(null)
    const [saving, setSaving] = useState(false)

    const submit = async (event: FormEvent) => {
        event.preventDefault()
        setSaving(true)
        setError(null)
        const tagSelection = buildTagSelection(tags, proposals)
        const payload = item.area === 'FORUM'
            ? {title: form.title, content: form.text, tagSelection}
            : item.area === 'ROADMAP'
                ? {title: form.title, description: form.text, tagSelection}
                : {
                    title: form.title, description: form.text, type: d.type, gradeNote: form.gradeNote.trim(),
                    solutionApproach: form.solutionApproach, methodUsed: form.methodUsed,
                    roadmapFollowed: form.roadmapFollowed, tags: tagSelection,
                }
        try {
            await onSave(payload)
        } catch (reason) {
            setError(getApiErrorMessage(reason, 'Unable to save the changes.'))
            setSaving(false)
        }
    }

    return (
        <form className="material-form w-full" onSubmit={submit}>
            <label>Title<input required value={form.title} onChange={(event) => setForm({...form, title: event.target.value})} /></label>
            <label className="material-form__wide">{item.area === 'FORUM' ? 'Content' : 'Description'}<textarea rows={4} value={form.text} onChange={(event) => setForm({...form, text: event.target.value})} /></label>
            {item.area === 'LEARNING_MATERIAL' ? (
                <>
                    <label>Grade<input inputMode="decimal" value={form.gradeNote} onChange={(event) => setForm({...form, gradeNote: event.target.value})} /></label>
                    <label>How the solution was reached<input value={form.solutionApproach} onChange={(event) => setForm({...form, solutionApproach: event.target.value})} /></label>
                    <label>Method used<input value={form.methodUsed} onChange={(event) => setForm({...form, methodUsed: event.target.value})} /></label>
                    <RoadmapAutocomplete value={form.roadmapFollowed} onChange={(roadmapFollowed) => setForm({...form, roadmapFollowed})} />
                </>
            ) : null}
            <div className="material-form__wide">
                <TagAutocomplete selectedTags={tags} onChange={setTags} proposals={proposals}
                                 onProposalsChange={setProposals} allowProposals checkRules
                                 onRuleProblemsChange={setTagProblems} placeholder="Add relevant tags..." />
            </div>
            {error ? <p className="form-error material-form__wide">{error}</p> : null}
            <div className="material-form__wide flex flex-wrap gap-1.5">
                <button className="disabled:cursor-not-allowed disabled:opacity-50" disabled={saving || tagProblems.length > 0 || (tags.length === 0 && proposals.length === 0)} type="submit">{saving ? 'Saving…' : 'Save changes'}</button>
                <button type="button" onClick={onCancel}>Cancel</button>
            </div>
        </form>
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
    onModerate: typeof moderate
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
    const [editingQueueKey, setEditingQueueKey] = useState<string | null>(null)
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

    const {session} = useAuth()
    const withdraw = (item: ModerationQueueItem) => {
        const prompt = item.details.reviewKind
            ? 'Withdraw these changes? The proposed edits will be discarded. The published version will stay available.'
            : 'Withdraw this submission from review? It will stay unpublished. You can edit and submit it again.'
        if (window.confirm(prompt)) void onModerate(item, 'withdraw')
    }

    const renderItem = (item: ModerationQueueItem) => {
        const viewerId = session?.user.id
        const submitterId = item.details.revisionSubmittedById ?? item.authorId
        const submittedByMe = viewerId != null && viewerId === submitterId
        const ownedByMe = viewerId != null && viewerId === item.authorId
        const key = `${item.area}-${item.id}`
        return (
            <article className="review-card" key={review ? `detail-${key}` : key}>
                <small>{areaLabels[item.area]} · {item.authorUsername || 'Unknown author'}</small>
                {review ? <h1>{item.title}</h1> : (
                    <h4><a className="review-title" href={`#zitouna/admin/${item.area}/${item.id}`}>
                        {item.title}
                    </a></h4>
                )}
                {editingQueueKey === key ? (
                    <div className="mt-3 review-details">
                        <QueueEditForm item={item} onCancel={() => setEditingQueueKey(null)}
                                       onSave={async (payload) => {
                                           await onEdit(item, payload)
                                           setEditingQueueKey(null)
                                       }} />
                    </div>
                ) : (
                    <div className="mt-3 review-details">
                        <QueueItemDetails fullPage={Boolean(review)} area={item.area} details={item.details} />
                    </div>
                )}
                {item.details.tagProblem ? (
                    <div className="my-3">
                        <p className="form-error">Needs a new tag selection: {String(item.details.tagProblem)}. Use Edit to choose valid tags before accepting.</p>
                    </div>
                ) : null}
                {submittedByMe || ownedByMe ? (
                    <p className="review-ownership">
                        {submittedByMe ? 'You submitted this content.' : 'You are the author of this content.'}
                        {' '}Another administrator must review it.
                    </p>
                ) : null}
                <div className="review-actions">
                    <button onClick={() => setEditingQueueKey(editingQueueKey === key ? null : key)}>Edit</button>
                    {submittedByMe ? (
                        <button onClick={() => withdraw(item)}>{item.details.reviewKind ? 'Withdraw changes' : 'Withdraw submission'}</button>
                    ) : !ownedByMe ? (
                        <>
                            <button className="review-accept" disabled={Boolean(item.details.tagProblem)} onClick={() => void onModerate(item, 'approve')}>Accept</button>
                            <button onClick={() => void onModerate(item, 'needs-fixing')}>Needs fixing</button>
                            <button className="danger" onClick={() => void onModerate(item, 'reject')}>Reject</button>
                        </>
                    ) : null}
                </div>
            </article>
        )
    }

    if (review) {
        const item = queue.find(entry => entry.area === review.area && entry.id === review.id)
        return (
            <section className="section-shell review-page">
                <button className="roadmap-link" onClick={onBack}>← Back to approval queue</button>
                {item ? renderItem(item) : (
                    <p className="empty-state">{loading ? 'Loading submission…' : 'This submission is no longer awaiting review.'}</p>
                )}
            </section>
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
            {loading ? <p className="empty-state">Loading queue…</p> : null}
            <div className="admin-grid">
                <div><h3>Content awaiting review <span>{queueTotal}</span></h3>{queue.map(renderItem)}{!loading && queue.length === 0 ? <p className="empty-state">{filters.query || filters.tagIds.length > 0 || areas.length < allQueueAreas.length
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
