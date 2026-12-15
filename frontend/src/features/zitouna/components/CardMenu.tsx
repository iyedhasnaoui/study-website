import {useEffect, useRef, useState} from 'react'

/** "..." menu for a card with the actions the caller allows. Closes on outside click and Escape (focus returns to the toggle). */
export function CardMenu({label, onEdit, onDelete}: {label: string, onEdit?: () => void, onDelete?: () => void}) {
    const [open, setOpen] = useState(false)
    const rootRef = useRef<HTMLDivElement>(null)
    const toggleRef = useRef<HTMLButtonElement>(null)

    useEffect(() => {
        if (!open) return
        const dismissOutside = (event: PointerEvent) => {
            if (event.target instanceof Node && !rootRef.current?.contains(event.target)) setOpen(false)
        }
        const dismissOnEscape = (event: KeyboardEvent) => {
            if (event.key !== 'Escape') return
            setOpen(false)
            toggleRef.current?.focus()
        }
        document.addEventListener('pointerdown', dismissOutside, true)
        document.addEventListener('keydown', dismissOnEscape)
        return () => {
            document.removeEventListener('pointerdown', dismissOutside, true)
            document.removeEventListener('keydown', dismissOnEscape)
        }
    }, [open])

    return (
        <div ref={rootRef} className="card-menu">
            <button ref={toggleRef} type="button" className="card-menu__toggle" aria-label={label}
                    aria-haspopup="menu" aria-expanded={open} onClick={() => setOpen((current) => !current)}>
                <span aria-hidden="true">•••</span>
            </button>
            {open ? (
                <div role="menu" className="card-menu__panel">
                    {onEdit ? (
                        <button type="button" role="menuitem" className="card-menu__item"
                                onClick={() => { setOpen(false); onEdit() }}>
                            Edit
                        </button>
                    ) : null}
                    {onDelete ? (
                        <button type="button" role="menuitem" className="card-menu__item card-menu__item--danger"
                                onClick={() => { setOpen(false); onDelete() }}>
                            Delete
                        </button>
                    ) : null}
                </div>
            ) : null}
        </div>
    )
}
