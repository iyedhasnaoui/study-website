# Running locally

Before deploying anywhere other than your own machine, follow [Deployment security](DEPLOYMENT_SECURITY.md): secrets, network exposure, logging, upload limits and the release checklist.

You need Java 17, Docker with Compose, and Node.js 22.22.2+ or 24.15+. The account that runs the backend must be able to run `docker` without `sudo`. Run the commands from the repository root, and use `gradlew.bat` on Windows.

1. Build the [PDF worker](pdf-upload-and-review.md) image. Repeat this after backend upgrades. Without the image, PDF uploads fail.

   ```sh
   ./gradlew pdfWorkerJar
   docker build -f docker/pdf-worker/Dockerfile -t study-pdf-worker build/pdf-worker
   ```

2. If your database already has data from an earlier version, apply the [independent review migration](security/independent-review.sql) once. Skip this for a fresh database.

   ```sh
   docker compose up -d postgres
   docker compose exec -T postgres psql -U postgres -d studydb -v ON_ERROR_STOP=1 < docs/security/independent-review.sql
   ```

3. Start the backend with `./gradlew bootRun`. Add `SPRING_PROFILES_ACTIVE=dev` for the [Dev Role Switcher](configuration.md#dev-role-switcher-in-a-deployed-test-build). `docker-compose.yml` starts automatically and provides PostgreSQL, Keycloak and ClamAV. On the first start ClamAV downloads its signatures for a few minutes, and uploads are refused until it is ready.
4. In `frontend`, run `npm install` and then `npm run dev`.
5. Open `http://127.0.0.1:5173/#home`.

Backend tests are `./gradlew test`. They build the worker jar and run it without Docker. Frontend production verification is `npm run build`; linting is `npm run lint`.
