import { BackLink } from '../../components/BackLink'
import { createForumPost } from './api/forumApi'
import { CreatePostForm } from './components/CreatePostForm'
import type { ForumPostCreateDto } from './types'

interface CreatePostPageProps {
    onBackToFeed: () => void
    onCreated: () => void
}

export function CreatePostPage({ onBackToFeed, onCreated }: CreatePostPageProps) {
    const handleCreate = async (payload: ForumPostCreateDto, files: File[]) => {
        await createForumPost(payload, undefined, files)
        onCreated()
    }

    return (
        <main className="section-shell py-4">
            <BackLink label="Forum" onClick={onBackToFeed} />

            <section className="mb-8 rounded-2xl border border-gray-200 bg-white/95 p-6 shadow-sm dark:border-zinc-800 dark:bg-zinc-950/80">
                <div className="space-y-2">
                    <p className="text-sm font-semibold uppercase tracking-[0.24em] text-(--gold-600) dark:text-(--gold-400)">
                        Forum
                    </p>
                    <h1 className="text-3xl font-semibold tracking-tight text-slate-900 dark:text-zinc-100">
                        New post
                    </h1>
                    <p className="max-w-2xl text-sm text-slate-500 dark:text-zinc-400">
                        Compose a new discussion topic for the community.
                    </p>
                </div>
            </section>

            <CreatePostForm onCreate={handleCreate} />
        </main>
    )
}