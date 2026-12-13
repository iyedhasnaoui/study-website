import {useEffect, useState} from 'react'

import {useAuth} from '../../auth/AuthContext'
import {MembersContributeNote} from '../../components/MembersContributeNote'
import {TagFilterFields} from '../../components/TagFilterFields'
import {getTags, TAGS_UPDATED_EVENT} from '../../features/zitouna/api'
import type {ZitounaTag} from '../../features/zitouna/types'
import {RoadmapFeed} from './components/RoadmapFeed'

export interface RoadmapFeedPageProps {
    onOpenRoadmap: (roadmapId: number) => void
    sharedFilters?: {query?: string; tagIds: number[]}
    page?: number
    size?: number
    onTotalPages?: (totalPages: number) => void
}

export function RoadmapFeedPage({onOpenRoadmap, sharedFilters, page, size, onTotalPages}: RoadmapFeedPageProps) {
    const {session, canContribute} = useAuth()
    const [reloadKey, setReloadKey] = useState(0)
    const [searchDraft, setSearchDraft] = useState('')
    const [activeSearch, setActiveSearch] = useState<string | undefined>(undefined)
    const [tags, setTags] = useState<ZitounaTag[]>([])
    const [selectedTagIds, setSelectedTagIds] = useState<number[]>([])

    useEffect(() => {
        const loadTags = () => getTags().then(setTags).catch(() => {})

        loadTags()
        window.addEventListener(TAGS_UPDATED_EVENT, loadTags)
        return () => window.removeEventListener(TAGS_UPDATED_EVENT, loadTags)
    }, [])

    const activeQuery = sharedFilters ? sharedFilters.query : activeSearch
    const activeTagIds = sharedFilters ? sharedFilters.tagIds : selectedTagIds

    // Inside a Zitouna tab (shared filters) the tab supplies the page width and spacing.
    const Wrapper = sharedFilters ? 'div' : 'main'

    return (
        <Wrapper className={sharedFilters ? undefined : 'mx-auto w-full max-w-6xl px-4 py-8 sm:px-6 lg:px-8'}>

            {!canContribute ? (
                <MembersContributeNote>
                    {session
                        ? 'Your account can browse every roadmap. Ask an administrator for contributor access to publish your own.'
                        : 'Use the sign-in button above, then turn what you learned into a path others can follow.'}
                </MembersContributeNote>
            ) : null}
            <section className={sharedFilters ? undefined : 'zitouna-workspace'}>
                {!sharedFilters ? (
                    <aside className="filter-panel">
                        <div className="filter-panel__heading">
                            <span>Filters</span>
                            {selectedTagIds.length > 0 ? (
                                <button type="button" onClick={() => setSelectedTagIds([])}>Clear</button>
                            ) : null}
                        </div>
                        <TagFilterFields tags={tags} selectedTagIds={selectedTagIds} onChange={setSelectedTagIds}/>
                    </aside>
                ) : null}

                <div className="discovery-panel">
                    {!sharedFilters ? (
                        <form
                            className="zitouna-search"
                            onSubmit={(event) => {
                                event.preventDefault()
                                setActiveSearch(searchDraft.trim() || undefined)
                                setReloadKey((value) => value + 1)
                            }}
                        >
                            <span aria-hidden="true">⌕</span>
                            <input
                                type="text"
                                value={searchDraft}
                                onChange={(event) => setSearchDraft(event.target.value)}
                                placeholder="Search roadmap title or description..."
                            />
                            <button type="submit">Search</button>
                        </form>
                    ) : null}

                    {!sharedFilters && activeSearch ? (
                        <div className="mt-3 flex items-center gap-2">
                            <span className="text-sm text-slate-500 dark:text-zinc-400">Search: {activeSearch}</span>
                            <button
                                type="button"
                                onClick={() => {
                                    setSearchDraft('')
                                    setActiveSearch(undefined)
                                    setReloadKey((value) => value + 1)
                                }}
                                className="text-xs font-semibold text-(--gold-600) hover:text-(--gold-500) dark:text-(--gold-400)"
                            >
                                Clear
                            </button>
                        </div>
                    ) : null}

                    <RoadmapFeed
                        reloadKey={reloadKey}
                        searchFilter={activeQuery}
                        tagIds={activeTagIds.length > 0 ? activeTagIds : undefined}
                        onSelectRoadmap={onOpenRoadmap}
                        page={page}
                        size={size}
                        onTotalPages={onTotalPages}
                    />
                </div>
            </section>
        </Wrapper>
    )
}
