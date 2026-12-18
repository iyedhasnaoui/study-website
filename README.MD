# Ifriqiya Academic Circle

A study platform where university students share roadmaps, learning materials and questions, with submissions reviewed by administrators.

![Java 17](https://img.shields.io/badge/Java-17-orange) ![Spring Boot 4.1](https://img.shields.io/badge/Spring%20Boot-4.1-6db33f) ![React 19](https://img.shields.io/badge/React-19-61dafb) ![TypeScript 6](https://img.shields.io/badge/TypeScript-6-3178c6) ![PostgreSQL 16](https://img.shields.io/badge/PostgreSQL-16-4169e1) ![Keycloak 26](https://img.shields.io/badge/Keycloak-26-4d4d4d)

![Home of the platform with its feed of roadmaps, materials and forum posts](docs/images/hero.png)

## Feature tour

### Roadmaps
A study plan drawn as a graph of steps, forks and merges. The same roadmap can be read as a classic diagram or as an olive tree.

<p>
  <img src="docs/images/roadmap-classic.png" width="49%" alt="Roadmap in the classic view: connected study steps">
  <img src="docs/images/roadmap-olive.png" width="49%" alt="The same roadmap drawn as an olive tree">
</p>

### Learning materials and PDF viewer
Students upload PDFs, audio and video. PDFs open in the browser with scrolling, page navigation and zoom.

![PDF viewer showing a document with its details in a side panel](docs/images/pdf-viewer.png)

### Forum with tags and filters
Posts, roadmaps and materials are organised by tags (institution, program, topic) instead of folders. The feed filters by them.

![Forum feed with tag filters and tagged posts](docs/images/forum.png)

### Admin review
Submissions wait in a queue. An administrator opens the full submission, sees what an edit changes, and approves, rejects or asks for fixes.

![Admin queue listing submissions that wait for review](docs/images/admin-queue.png)

![Review page showing the differences between the published version and a proposed edit](docs/images/admin-diff.png)

![Animated walkthrough from the feed to a roadmap and the PDF viewer](docs/images/demo.gif)

## Engineering highlights

- **Careful file uploads.** Files are type-checked and virus-scanned (no scanner, no upload). PDFs are rebuilt from rendered pages in a container with no network. Downloads use a separate host name and links that expire after 10 minutes.
- **Approval and revisions.** New submissions stay private until approved. Edits to a published roadmap wait as a revision while readers keep the old version. Nobody can approve their own submission.
- **Validated roadmap graphs.** The server rejects loops, unconnected steps, unmarked forks and graphs outside 3 to 25 steps.
- **Authentication with Keycloak.** The API validates Keycloak tokens. There are three roles: viewer, contributor and admin.
- **Tests.** 257 backend tests (JUnit) and 315 frontend tests (Vitest).

## Architecture

```mermaid
flowchart LR
    browser([Browser]) --> proxy["Reverse proxy<br/>(deployment only)"]
    proxy --> frontend["Frontend<br/>React, static build"]
    proxy -->|API host and files host| backend["Backend<br/>Spring Boot"]
    proxy -->|sign-in| keycloak[Keycloak]
    backend -->|token keys, user admin| keycloak
    backend --> appdb[("PostgreSQL<br/>application")]
    keycloak --> kcdb[("PostgreSQL<br/>Keycloak")]
    backend -->|virus scan| clamav[ClamAV]
    backend -->|docker run| worker["PDF worker<br/>isolated container"]
    backend --> storage[("Upload folders<br/>local disk")]
```

Locally there is no reverse proxy: the Vite dev server serves the frontend, and `localhost` and `127.0.0.1` act as the API and files hosts.

## Tech stack

| Layer | Technology |
| --- | --- |
| Frontend | React 19, TypeScript, Vite, Tailwind CSS, TanStack Query, React Flow, react-pdf |
| Backend | Java 17, Spring Boot 4.1 (Web MVC, Security, Data JPA) |
| Data and auth | PostgreSQL 16, Keycloak 26 |
| Files | ClamAV, Apache PDFBox, Docker |
| Tests | JUnit, H2, Vitest, Testing Library |

## Run locally

<details>
<summary>Steps (Java 17, Docker with Compose, Node.js 22.22.2+ or 24.15+)</summary>

Run from the repository root (`gradlew.bat` on Windows). Your user must be able to run `docker` without `sudo`.

```sh
# 1. Build the PDF worker image
./gradlew pdfWorkerJar
docker build -f docker/pdf-worker/Dockerfile -t study-pdf-worker build/pdf-worker

# 2. Start the backend (also starts PostgreSQL, Keycloak and ClamAV)
./gradlew bootRun

# 3. In a second terminal, start the frontend
cd frontend
npm install
npm run dev
```

Open `http://127.0.0.1:5173/#home`. The local admin login is `iac-admin` / `change-me` (development only). On the first start ClamAV downloads its signatures for a few minutes, and uploads are refused until then.

Tests, upgrades and more detail: [Running locally](docs/running-locally.md).

</details>

## About this project

A community project of the Ifriqiya Academic Circle, built as a team.

## Documentation

- [Tags and the unified feed](docs/zitouna-model.md)
- [Pages and links](docs/pages-and-links.md)
- [Roadmap rules](docs/roadmaps/rules.md)
- [PDF upload, review and viewer](docs/pdf-upload-and-review.md)
- [File security](docs/file-security/README.md)
- [Independent review](docs/independent-review.md)
- [API endpoints](docs/api.md)
- [Configuration](docs/configuration.md)
- [YouTube links](docs/youtube-links.md)
- [Running locally](docs/running-locally.md)
- [Deployment security](docs/DEPLOYMENT_SECURITY.md)
