import type { ReactNode } from 'react'

export function MembersContributeNote({ children }: { children: ReactNode }) {
  return (
    <div className="mb-4 rounded-xl border border-(--gold-500)/30 bg-(--gold-500)/10 p-4">
      <p className="text-xs font-semibold uppercase tracking-[0.2em] text-(--gold-600) dark:text-(--gold-400)">Members contribute</p>
      <p className="mt-2 text-sm leading-6 text-(--muted) dark:text-[#aebbd0]">{children}</p>
    </div>
  )
}
