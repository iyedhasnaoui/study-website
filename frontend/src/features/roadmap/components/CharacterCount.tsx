import '../roadmap.css'

/** Live "used / max" under a field, with an explanation once the limit is passed. */
export function CharacterCount({ id, length, max }: { id: string; length: number; max: number }) {
  const over = length - max

  return (
    <span id={id} className="roadmap-count roadmap-muted">
      {over > 0 ? (
        <span role="alert" className="roadmap-count__error">
          Too long: remove {over.toLocaleString('en-US')} {over === 1 ? 'character' : 'characters'}.
        </span>
      ) : null}
      <span className="ml-auto">{length.toLocaleString('en-US')} / {max.toLocaleString('en-US')}</span>
    </span>
  )
}
