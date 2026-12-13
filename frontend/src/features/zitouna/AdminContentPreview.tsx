import { useEffect, useState } from 'react'
import { apiClient, getApiErrorMessage } from '../../lib/apiClient'
import type { ModerationQueueItem } from './types'

interface Preview {
  title: string
  content: string | null
  steps: { id: number; parentId: number | null; title: string; content: string | null; orderIndex: number | null }[]
  files: { filename: string; contentUrl: string; pdf: boolean; pageCount: number }[]
}

function PdfPageViewer({ file }: { file: Preview['files'][number] }) {
  const [page, setPage] = useState(1)
  const [image, setImage] = useState<{ page: number; url: string } | null>(null)
  const [error, setError] = useState<string | null>(null)
  const [zoom, setZoom] = useState(false)

  useEffect(() => {
    if (!file.pageCount) return
    const request = new AbortController()
    let objectUrl: string | undefined
    apiClient.get<Blob>(`${file.contentUrl}/pages/${page}`, {
      responseType: 'blob',
      signal: request.signal,
    }).then(({ data }) => {
      if (request.signal.aborted) return
      objectUrl = URL.createObjectURL(new Blob([data], { type: 'image/jpeg' }))
      setImage({ page, url: objectUrl })
    }).catch(() => {
      if (!request.signal.aborted) setError('Unable to load this page.')
    })
    return () => {
      request.abort()
      if (objectUrl) URL.revokeObjectURL(objectUrl)
    }
  }, [file.contentUrl, file.pageCount, page])

  function goToPage(next: number) {
    setError(null)
    setImage(null)
    setPage(next)
  }

  return <section aria-label={file.filename}>
    <h5>{file.filename}</h5>
    {file.pageCount === 0 ? <p>Preview unavailable. Ask the author to upload the PDF again.</p> : <>
      <div>
        <button type="button" disabled={page <= 1} onClick={() => goToPage(page - 1)}>Previous page</button>
        <span aria-live="polite"> Page {page} of {file.pageCount} </span>
        <button type="button" disabled={page >= file.pageCount} onClick={() => goToPage(page + 1)}>Next page</button>
        <button type="button" aria-pressed={zoom} onClick={() => setZoom(!zoom)}>{zoom ? 'Fit to width' : 'Full size'}</button>
      </div>
      {error ? <p role="alert">{error}</p> : image?.page === page
        ? <div style={{ overflow: 'auto' }}><img src={image.url} alt={`Page ${page} of ${file.filename}`}
            style={{ display: 'block', maxWidth: zoom ? 'none' : '100%' }} /></div>
        : <p role="status">Loading page…</p>}
    </>}
  </section>
}

export type ModerationDecision = 'approve' | 'reject' | 'needs-fixing'

export function AdminContentPreview({ item, onDecision }: {
  item: ModerationQueueItem
  onDecision: (item: ModerationQueueItem, decision: ModerationDecision) => Promise<void>
}) {
  const [preview, setPreview] = useState<Preview | null>(null)
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState<string | null>(null)
  async function load() {
    setBusy(true); setError(null)
    try { setPreview((await apiClient.get<Preview>(`/api/admin/previews/${item.area}/${item.id}`)).data) }
    catch (failure) { setError(getApiErrorMessage(failure, 'Unable to load preview.')) }
    finally { setBusy(false) }
  }
  async function download(file: Preview['files'][number]) {
    setBusy(true); setError(null)
    try {
      const response = await apiClient.get<Blob>(file.contentUrl, { responseType: 'blob' })
      const url = URL.createObjectURL(new Blob([response.data], { type: 'application/octet-stream' }))
      const link = document.createElement('a'); link.href = url; link.download = file.filename || 'review-file'
      document.body.appendChild(link); link.click(); link.remove()
      window.setTimeout(() => URL.revokeObjectURL(url), 60000)
    } catch (failure) { setError(getApiErrorMessage(failure, 'Unable to download review file.')) }
    finally { setBusy(false) }
  }
  async function decide(decision: ModerationDecision) {
    setBusy(true)
    setError(null)
    try { await onDecision(item, decision) }
    catch (failure) { setError(getApiErrorMessage(failure, 'Unable to save the moderation decision.')) }
    finally { setBusy(false) }
  }

  const canApprove = preview && preview.files.every(file => !file.pdf || file.pageCount > 0)
  return <div>
    <button type="button" disabled={busy} onClick={() => void load()}>{busy ? 'Loading...' : preview ? 'Refresh preview' : 'Review full content'}</button>
    {error ? <p role="alert">{error}</p> : null}
    {preview ? <div>
      <p style={{ whiteSpace: 'pre-wrap' }}>{preview.content}</p>
      {preview.steps.map(step => <section key={step.id}>
        <h5>{step.title}</h5>
        <small>Step {step.id}{step.parentId !== null ? ` - parent step ${step.parentId}` : ''}</small>
        <p style={{ whiteSpace: 'pre-wrap' }}>{step.content}</p>
      </section>)}
      {preview.files.map(file => file.pdf
        ? <PdfPageViewer key={file.contentUrl} file={file} />
        : <button key={file.contentUrl} type="button" disabled={busy} onClick={() => void download(file)}>
            Download for review: {file.filename}
          </button>)}
    </div> : null}
    <div>
      <button type="button" disabled={busy || !canApprove} onClick={() => void decide('approve')}>Accept</button>
      <button type="button" disabled={busy} onClick={() => void decide('needs-fixing')}>Needs fixing</button>
      <button className="danger" type="button" disabled={busy} onClick={() => void decide('reject')}>Reject</button>
    </div>
  </div>
}
