const WATCH_HOSTS = ['www.youtube.com', 'youtube.com', 'm.youtube.com']
const VIDEO_ID = /^[A-Za-z0-9_-]{11}$/

// Whitespace and the characters that wrap links in prose and markdown.
const SEPARATORS = /[\s<>"'`*()[\]{}]+/
const TRAILING_PUNCTUATION = /[.,;:!?]+$/

function getVideoId(token: string): string | null {
    let url: URL
    try {
        url = new URL(token)
    } catch {
        return null
    }
    if (url.protocol !== 'https:' && url.protocol !== 'http:') return null

    // `host` keeps a non-default port, so such links don't match.
    let id: string | null | undefined
    if (url.host === 'youtu.be') {
        id = /^\/([^/]+)$/.exec(url.pathname)?.[1]
    } else if (WATCH_HOSTS.includes(url.host)) {
        id = url.pathname === '/watch'
            ? url.searchParams.get('v')
            : /^\/(?:shorts|embed)\/([^/]+)$/.exec(url.pathname)?.[1]
    }
    return id && VIDEO_ID.test(id) ? id : null
}

/** The IDs of the YouTube videos linked in a text: unique, in order of appearance. */
export function extractYouTubeIds(text: string): string[] {
    const ids = text.split(SEPARATORS)
        .map((token) => getVideoId(token.replace(TRAILING_PUNCTUATION, '')))
        .filter((id) => id !== null)
    return [...new Set(ids)]
}
