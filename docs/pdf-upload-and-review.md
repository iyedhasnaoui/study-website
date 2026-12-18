# PDF upload and review

Before accepting PDF uploads, build the isolated renderer from the repository root. Use `gradlew.bat` on Windows.

```sh
./gradlew pdfWorkerJar
docker build -f docker/pdf-worker/Dockerfile -t study-pdf-worker build/pdf-worker
```

The backend starts the local image through the Docker CLI. Use a dedicated rootless Docker daemon with cgroup v2 CPU, memory and PID controls delegated to the worker. Keep the host root Docker socket away from the web application. Each conversion runs offline with a read-only filesystem, bounded scratch space and a timeout. Uploads fail if rendering or scanning fails.

New material and forum PDFs must be unencrypted and fit within 150 pages, 100 million rendered pixels and 64 MiB of generated files. The isolated worker renders at up to 4× scale with a maximum side of 3,200 pixels. Longer documents share the pixel budget across pages. Rebuild the worker image when upgrading the backend because the output format now includes text positions.

The backend builds JPEG previews and a new PDF from the rendered pages. A selection layer uses extracted text and a local font. The original PDF, its fonts, links and interactive elements are discarded. Scans without embedded text and previously converted image-only files have no selectable text. Re-upload the original to benefit from the new renderer. Text extraction is limited to 250,000 glyphs per document and characters supported by the bundled font.

In **Admin queue**, click a submission title to open the full review, including editing and moderation controls. The first PDF opens automatically. **View** opens the shared viewer inline and **Page images** shows the JPEG previews. Older files keep their existing permissions. The viewer itself requires no schema changes. See the [file security pipeline](file-security/README.md).

## Document viewer

PDFs open in a viewer built on `react-pdf` (pdf.js), used for learning materials, forum attachments and the administrator's review files. It scrolls continuously and has page navigation, zoom and, where allowed, download. It is loaded only when a document is opened, and the pdf.js worker is bundled with the app rather than fetched from a CDN. Unapproved materials can be viewed by their author and administrators but not downloaded from the viewer.

More detail: [document viewer](document-viewer/README.md).
