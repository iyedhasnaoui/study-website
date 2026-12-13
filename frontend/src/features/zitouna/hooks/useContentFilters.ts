import {useState} from 'react'

/** State behind one ContentSearchBar: the typed text, the submitted query and the selected tags. */
export function useContentFilters() {
    const [queryDraft, setQueryDraft] = useState('')
    const [query, setQuery] = useState('')
    const [tagIds, setTagIds] = useState<number[]>([])
    const [filtersOpen, setFiltersOpen] = useState(false)

    const clear = () => {
        setQueryDraft('')
        setQuery('')
        setTagIds([])
    }

    return {queryDraft, setQueryDraft, query, setQuery, tagIds, setTagIds, filtersOpen, setFiltersOpen, clear}
}

export type ContentFilters = ReturnType<typeof useContentFilters>
