import {useEffect, useState} from 'react'
import {apiClient, getApiErrorMessage} from '../../lib/apiClient'
import type {ReviewFile} from './reviewFiles'

/** Fetch one server-rendered JPEG at a time using the administrator's bearer token. */
export function RenderedReview({file, onClose}: {file: ReviewFile, onClose: () => void}) {
    const [page, setPage] = useState(1)
    const [count, setCount] = useState(0)
    const [url, setUrl] = useState<string | null>(null)
    const [error, setError] = useState<string | null>(null)

    useEffect(() => {
        const controller = new AbortController()
        let image: string | undefined
        apiClient.get<Blob>(`${file.contentUrl}/pages/${page}`, {responseType: 'blob', signal: controller.signal})
            .then(response => {
                if (controller.signal.aborted) return
                image = URL.createObjectURL(response.data)
                setUrl(image)
                setCount(Number(response.headers['x-page-count']))
            })
            .catch(reason => {
                if (!controller.signal.aborted) setError(getApiErrorMessage(reason, 'Unable to load this page.'))
            })
        return () => {
            controller.abort()
            if (image) URL.revokeObjectURL(image)
        }
    }, [file.contentUrl, page])

    function goTo(next: number) {
        setUrl(null)
        setError(null)
        setPage(next)
    }

    return <section aria-label={file.filename}>
        <div className="flex flex-wrap items-center gap-3 mb-3">
            <button type="button" disabled={page <= 1} onClick={() => goTo(page - 1)}>Previous</button>
            <span aria-live="polite">Page {page}{count > 0 && ` of ${count}`}</span>
            <button type="button" disabled={page >= count} onClick={() => goTo(page + 1)}>Next</button>
            <button type="button" className="ml-auto" onClick={onClose}>Close</button>
        </div>
        {error ? <p role="alert">{error}</p> : url
            ? <img className="mx-auto max-w-full" src={url} alt={`${file.filename}, page ${page}`} />
            : <p role="status">Loading page…</p>}
    </section>
}
