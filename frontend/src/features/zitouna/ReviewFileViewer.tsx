import DocumentViewer from '../../components/viewer/DocumentViewer'
import {useBlobUrl} from '../../lib/useBlobUrl'
import type {ReviewFile} from './reviewFiles'

/** Shows an admin review file in the shared viewer. Lazy-load it: it pulls in pdf.js. */
export default function ReviewFileViewer({file, onClose}: {file: ReviewFile, onClose?: () => void}) {
    const {url, error} = useBlobUrl(file.contentUrl, true)
    return (
        <DocumentViewer fileUrl={url} title={file.filename} downloadName={file.filename} onBack={onClose} backLabel="Close"
                        notice={error ?? 'Loading file…'} />
    )
}
