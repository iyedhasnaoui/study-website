export interface ReviewFile {
    filename: string
    contentUrl: string
    mimeType?: string
    rendered?: boolean
    sizeBytes?: number | null
    /** What an edit under review does to this published file. */
    change?: 'added' | 'removed' | 'replaced'
}

/** Reads the `reviewFiles` entry of a moderation queue item, ignoring anything malformed. */
export function readReviewFiles(value: unknown): ReviewFile[] {
    if (!Array.isArray(value)) return []
    return value.filter((file): file is ReviewFile =>
        typeof file === 'object' && file !== null
        && typeof (file as ReviewFile).filename === 'string'
        && typeof (file as ReviewFile).contentUrl === 'string'
        && (file as ReviewFile).contentUrl.startsWith('/api/admin/previews/'))
}
