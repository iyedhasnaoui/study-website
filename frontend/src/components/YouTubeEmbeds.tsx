import {useEffect, useRef, useState} from 'react'

import {extractYouTubeIds} from '../lib/youtube'
import '../features/roadmap/roadmap.css'

// Nothing is requested from YouTube until the button is clicked.
function YouTubeVideo({id}: {id: string}) {
    const [playing, setPlaying] = useState(false)
    const frameRef = useRef<HTMLIFrameElement>(null)

    // The button is gone once clicked, so keyboard focus moves to the player.
    useEffect(() => {
        if (playing) frameRef.current?.focus()
    }, [playing])

    if (!playing) {
        return (
            <button type="button" className="roadmap-link" onClick={() => setPlaying(true)}>
                <span aria-hidden="true">▶ </span>Play YouTube video
            </button>
        )
    }

    return (
        <iframe
            ref={frameRef}
            className="aspect-video w-full max-w-160 shrink-0 rounded-2xl border-0"
            src={`https://www.youtube-nocookie.com/embed/${id}`}
            title="YouTube video"
            sandbox="allow-scripts allow-same-origin allow-presentation"
            allow="encrypted-media; picture-in-picture; fullscreen"
            // YouTube refuses to play with `no-referrer`.
            referrerPolicy="strict-origin-when-cross-origin"
            loading="lazy"
        />
    )
}

/** A player for each YouTube video linked in the text. */
export function YouTubeEmbeds({text, className = ''}: {text: string, className?: string}) {
    const ids = extractYouTubeIds(text)
    if (ids.length === 0) return null

    return (
        <div className={`flex flex-col items-start gap-2 ${className}`}>
            {ids.map((id) => <YouTubeVideo key={id} id={id} />)}
        </div>
    )
}
