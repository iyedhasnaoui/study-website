import {lazy, Suspense, useState} from 'react'

import {apiClient, getApiErrorMessage} from '../../lib/apiClient'
import {RenderedReview} from './RenderedReview'
import type {ReviewFile} from './reviewFiles'

const ReviewFileViewer = lazy(() => import('./ReviewFileViewer'))

const isPdf = (file: ReviewFile) => file.mimeType === 'application/pdf'

const formatSize = (bytes?: number | null): string => {
    if (bytes == null) return ''
    if (bytes < 1024 * 1024) return ` (${Math.max(1, Math.round(bytes / 1024))} KB)`
    return ` (${(bytes / (1024 * 1024)).toFixed(1)} MB)`
}

/**
 * Downloads pending files through the authenticated admin routes. The file is fetched with the
 * bearer token in a header (never in a URL) and saved as an opaque download, never opened inline.
 */
export function ReviewFileList({files, fullPage = false}: {files: ReviewFile[], fullPage?: boolean}) {
    const [busyUrl, setBusyUrl] = useState<string | null>(null)
    const [error, setError] = useState<string | null>(null)
    const [selected, setSelected] = useState<string | null>(
        // Opens a file the edit keeps or adds before one it removes.
        () => fullPage ? (files.find((file) => isPdf(file) && file.change !== 'removed' && file.change !== 'replaced') ?? files.find(isPdf))?.contentUrl ?? null : null)
    const [images, setImages] = useState(false)
    const viewing = files.find(file => file.contentUrl === selected)
    const close = () => setSelected(null)

    if (files.length === 0) return null

    if (fullPage && files.length === 1 && viewing) {
        return (
            <Suspense fallback={<p className="empty-state">Loading viewer…</p>}>
                <ReviewFileViewer file={viewing} />
            </Suspense>
        )
    }

    async function download(file: ReviewFile) {
        setBusyUrl(file.contentUrl)
        setError(null)
        try {
            const response = await apiClient.get<Blob>(file.contentUrl, {responseType: 'blob'})
            const url = URL.createObjectURL(new Blob([response.data], {type: 'application/octet-stream'}))
            const link = document.createElement('a')
            link.href = url
            link.download = file.filename || 'review-file'
            document.body.appendChild(link)
            link.click()
            link.remove()
            window.setTimeout(() => URL.revokeObjectURL(url), 60_000)
        } catch (failure) {
            setError(getApiErrorMessage(failure, 'Unable to download the file for review.'))
        } finally {
            setBusyUrl(null)
        }
    }

    return (
        <div className="min-w-0">
            <div className="text-xs font-bold uppercase tracking-widest text-(--gold-600) dark:text-(--gold-400) mb-1">Files for review</div>
            <ul className="space-y-1">
                {files.map((file) => (
                    <li key={file.contentUrl} className="flex flex-wrap items-center gap-x-3">
                        {isPdf(file) ? (
                            <button type="button" onClick={() => { setImages(false); setSelected(file.contentUrl) }}
                                    className="text-sm font-semibold text-(--gold-600) underline dark:text-(--gold-400)">
                                View
                            </button>
                        ) : null}
                        {file.rendered && !fullPage ? (
                            <button type="button" onClick={() => { setImages(true); setSelected(file.contentUrl) }}>
                                Page images
                            </button>
                        ) : null}
                        <button
                            type="button"
                            disabled={busyUrl !== null}
                            onClick={() => void download(file)}
                            className="text-sm font-semibold text-(--gold-600) underline break-all dark:text-(--gold-400)"
                        >
                            {busyUrl === file.contentUrl ? 'Downloading…' : `Download ${file.filename}${formatSize(file.sizeBytes)}`}
                        </button>
                        {file.change ? (
                            <span className={`review-file-change review-file-change--${file.change}`}>
                                {file.change === 'added' ? 'New in this edit'
                                    : file.change === 'replaced' ? 'Replaced by this edit' : 'Removed by this edit'}
                            </span>
                        ) : null}
                    </li>
                ))}
            </ul>
            <p className="mt-1 text-xs text-slate-500 dark:text-zinc-400">Uploaded files are untrusted; open them with care.</p>
            {error ? <p className="form-error" role="alert">{error}</p> : null}
            {viewing ? (
                <div className="mt-4">
                    {images ? (
                        <RenderedReview key={viewing.contentUrl} file={viewing} onClose={close} />
                    ) : (
                        <Suspense fallback={<p className="empty-state">Loading viewer…</p>}>
                            <ReviewFileViewer key={viewing.contentUrl} file={viewing} onClose={close} />
                        </Suspense>
                    )}
                </div>
            ) : null}
        </div>
    )
}
