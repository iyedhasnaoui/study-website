# Main API endpoints

| Method | Endpoint | Purpose |
| --- | --- | --- |
| `GET` | `/api/zitouna/feed` | Search and filter the unified feed |
| `GET` | `/api/tags` | List approved tags and suggestions |
| `POST` | `/api/tags/proposals` | Propose a missing tag |
| `GET` / `POST` | `/api/learning-materials` | Browse or submit PDF/audio/video material |
| `GET` | `/api/learning-materials/{id}/file-access` | Get signed links to a material's file (sign-in required) |
| `GET` | `/api/forum/attachments/{id}/file-access` | Get signed links to a forum attachment (sign-in required) |
| `GET` | `/api/faq` | Read published FAQ entries |
| `GET` | `/api/admin/moderation` | Review pending and needs-fixing content |
| `POST` | `/api/admin/moderation/{area}/{id}/{decision}` | Approve, reject, request fixes, or withdraw your own submission |
| `POST` / `PUT` | `/api/admin/tag-types`, `/api/admin/tag-types/{id}` | Create or update validation rules |
| `GET` / `PUT` | `/api/admin/tags/{id}/edit-impact`, `/api/admin/tags/{id}` | Preview the effect of a tag edit, then rename or retype the tag |
| `POST` / `PUT` / `DELETE` | `/api/admin/faq`, `/api/admin/faq/{id}` | Maintain one-question/one-answer FAQ entries |
| `POST` / `DELETE` | `/api/admin/users/{id}/ban` | Ban or unban a contributor |

Administrator endpoints require an account that has the `ADMIN` realm role in Keycloak. The application deliberately does not auto-promote a registered user.
