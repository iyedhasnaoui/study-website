# Pages and links

The frontend uses hash routes. All Zitouna pages live under `#zitouna/`.

| Route | Page |
| --- | --- |
| `#zitouna/discover`, `/materials`, `/roadmaps`, `/forum`, `/faq`, `/admin` | Zitouna tabs (`admin` is for administrators) |
| `#zitouna/admin/{area}/{id}` | Full submission and file review for administrators |
| `#zitouna/admin/tags` | Tag manager: rename tags or change their type (administrators) |
| `#zitouna/materials/{id}` | Learning material in the document viewer |
| `#zitouna/roadmaps/new` | Create a roadmap |
| `#zitouna/roadmaps/{id}` | Roadmap preview |
| `#zitouna/roadmaps/{id}/nodes/{nodeId}` | Preview with that step selected and centred |
| `#zitouna/roadmaps/{id}/edit` | Roadmap editor |
| `#zitouna/forum/new` | Create a post |
| `#zitouna/forum/{id}` | Forum post and replies |
| `#zitouna/forum/{id}/attachments/{attachmentId}` | Forum attachment viewer |

Old `#roadmaps...` and `#forum...` links redirect to the matching `#zitouna/...` URL.
