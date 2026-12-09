import '../features/roadmap/roadmap.css'

/** "← Destination", directly under the Zitouna tabs on detail and create pages. */
export function BackLink({ label, onClick }: { label: string; onClick: () => void }) {
  return (
    <div className="mb-4">
      <button type="button" className="roadmap-link" onClick={onClick}>← {label}</button>
    </div>
  )
}
