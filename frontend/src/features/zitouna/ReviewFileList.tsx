import {useState} from 'react'

import {apiClient, getApiErrorMessage} from '../../lib/apiClient'
import type {ReviewFile} from './reviewFiles'

const formatSize = (bytes?: number | null): string => {
    if (bytes == null) return ''
    if (bytes < 1024 * 1024) return ` (${Math.max(1, Math.round(bytes / 1024))} KB)`
    return ` (${(bytes / (1024 * 1024)).toFixed(1)} MB)`
}

/**
 * Downloads pending files through the authenticated admin routes. The file is fetched with the
 * bearer token in a header (never in a URL) and saved as an opaque download, never opened inline.
 */
export function ReviewFileList({files}: {files: ReviewFile[]}) {
    const [busyUrl, setBusyUrl] = useState<string | null>(null)
    const [error, setError] = useState<string | null>(null)

    if (files.length === 0) return null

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
            <div className="text-xs font-bold uppercase tracking-widest text-amber-700 dark:text-amber-200 mb-1">Files for review</div>
            <ul className="space-y-1">
                {files.map((file) => (
                    <li key={file.contentUrl}>
                        <button
                            type="button"
                            disabled={busyUrl !== null}
                            onClick={() => void download(file)}
                            className="text-sm font-semibold text-amber-700 underline break-all dark:text-amber-200"
                        >
                            {busyUrl === file.contentUrl ? 'Downloading…' : `Download ${file.filename}${formatSize(file.sizeBytes)}`}
                        </button>
                    </li>
                ))}
            </ul>
            <p className="mt-1 text-xs text-slate-500 dark:text-zinc-400">Uploaded files are untrusted; open them with care.</p>
            {error ? <p className="form-error" role="alert">{error}</p> : null}
        </div>
    )
}
