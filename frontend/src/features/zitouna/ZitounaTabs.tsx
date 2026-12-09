import './zitouna.css'

export type ZitounaTab = 'discover' | 'materials' | 'faq' | 'admin' | 'roadmaps' | 'forum'

export const TAB_LABELS: Record<ZitounaTab, string> = {
    discover: 'Discover',
    materials: 'Learning materials',
    roadmaps: 'Roadmaps',
    forum: 'Forum',
    faq: 'FAQ',
    admin: 'Admin queue',
}

const PUBLIC_TABS: ZitounaTab[] = ['discover', 'materials', 'roadmaps', 'forum', 'faq']

interface ZitounaTabsProps {
    active: ZitounaTab
    isAdmin: boolean
    onSelect: (tab: ZitounaTab) => void
    /** The quieter variant shown above detail pages. */
    muted?: boolean
    /** Stays below the navbar while the feed scrolls. */
    sticky?: boolean
}

export function ZitounaTabs({active, isAdmin, onSelect, muted = false, sticky = false}: ZitounaTabsProps) {
    const tabs: ZitounaTab[] = isAdmin ? [...PUBLIC_TABS, 'admin'] : PUBLIC_TABS

    return (
        <nav className={`zitouna-tabs section-shell${muted ? ' zitouna-tabs--muted' : ''}${sticky ? ' zitouna-tabs--sticky' : ''}`} aria-label="Zitouna sections">
            {tabs.map((tab) => (
                <button key={tab} className={active === tab ? 'is-active' : ''} type="button" onClick={() => onSelect(tab)}>
                    {TAB_LABELS[tab]}
                </button>
            ))}
        </nav>
    )
}
