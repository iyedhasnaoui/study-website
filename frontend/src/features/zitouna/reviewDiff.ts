import {diffLines, diffWordsWithSpace, type Change} from 'diff'

/** One piece of a compared text: kept, added by the edit, or removed by it. */
export type DiffPart = {kind: 'same' | 'added' | 'removed'; text: string}

/** Longest time one comparison may block the page (posts allow 100,000 characters). */
const DIFF_TIMEOUT_MS = 250

/**
 * Word-level comparison of the published text and the edited one. Falls back to whole lines when the
 * word diff takes too long, and returns null when even that gives up (the caller then shows both texts).
 */
export function diffText(before: string, after: string): DiffPart[] | null {
    if (before === after) return before ? [{kind: 'same', text: before}] : []
    if (!before) return [{kind: 'added', text: after}]
    if (!after) return [{kind: 'removed', text: before}]
    const changes = diffWordsWithSpace(before, after, {timeout: DIFF_TIMEOUT_MS})
        ?? diffLines(before, after, {timeout: DIFF_TIMEOUT_MS})
    return changes ? groupChanges(changes) : null
}

/**
 * Turns jsdiff's change list into readable runs: within one changed stretch all removed text comes first,
 * then all added text, and single spaces between two changed words join the stretch instead of splitting
 * it into "old new old new" fragments.
 */
function groupChanges(changes: Change[]): DiffPart[] {
    const parts: DiffPart[] = []
    let removed = ''
    let added = ''
    const flush = () => {
        if (removed) parts.push({kind: 'removed', text: removed})
        if (added) parts.push({kind: 'added', text: added})
        removed = ''
        added = ''
    }
    changes.forEach((change, index) => {
        if (change.removed) removed += change.value
        else if (change.added) added += change.value
        else {
            const next = changes[index + 1]
            const inStretch = (removed || added) && next && (next.added || next.removed)
            if (inStretch && /^[ \t]+$/.test(change.value)) {
                removed += change.value
                added += change.value
                return
            }
            flush()
            const last = parts[parts.length - 1]
            if (last?.kind === 'same') last.text += change.value
            else parts.push({kind: 'same', text: change.value})
        }
    })
    flush()
    return parts
}

/** Tags in the edit that were not published, published tags the edit drops, and the ones it keeps. */
export function diffTags(before: string[], after: string[]): {added: string[]; removed: string[]; kept: string[]} {
    const old = new Set(before)
    const next = new Set(after)
    return {
        added: after.filter((tag) => !old.has(tag)),
        removed: before.filter((tag) => !next.has(tag)),
        kept: after.filter((tag) => old.has(tag)),
    }
}

export function sameTags(before: string[], after: string[]): boolean {
    const {added, removed} = diffTags(before, after)
    return added.length === 0 && removed.length === 0
}
