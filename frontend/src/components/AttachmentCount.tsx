/** A paperclip followed by the number of attachments; the wording lives in the label and tooltip (like NodeCount). */
export function AttachmentCount({ count }: { count: number }) {
  const label = `${count} ${count === 1 ? 'attachment' : 'attachments'}`

  return (
    <span role="img" aria-label={label} title={label} className="inline-flex items-center gap-1">
      <svg
        aria-hidden="true"
        viewBox="0 0 16 16"
        className="h-3.5 w-3.5 text-(--gold-600) dark:text-(--gold-400)"
        fill="none"
        stroke="currentColor"
        strokeWidth="1.5"
        strokeLinecap="round"
        strokeLinejoin="round"
      >
        <path d="M13 7.5 7.8 12.7a3 3 0 0 1-4.2-4.2l5.4-5.4a2 2 0 0 1 2.8 2.8L6.4 11.3a1 1 0 0 1-1.4-1.4L10 4.9" />
      </svg>
      {count}
    </span>
  )
}
