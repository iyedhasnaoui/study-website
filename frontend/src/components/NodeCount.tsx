/** Three connected nodes followed by the count; the wording lives in the label and tooltip. */
export function NodeCount({ count }: { count: number }) {
  const label = `${count} ${count === 1 ? 'node' : 'nodes'}`

  return (
    <span role="img" aria-label={label} title={label} className="inline-flex items-center gap-1">
      <svg
        aria-hidden="true"
        viewBox="0 0 16 16"
        className="h-3.5 w-3.5 text-(--gold-600) dark:text-(--gold-400)"
        fill="currentColor"
        stroke="currentColor"
        strokeWidth="1.5"
      >
        <path d="M8 3.5 3.5 12h9Z" fill="none" />
        <circle cx="8" cy="3.5" r="2" />
        <circle cx="3.5" cy="12" r="2" />
        <circle cx="12.5" cy="12" r="2" />
      </svg>
      {count}
    </span>
  )
}
