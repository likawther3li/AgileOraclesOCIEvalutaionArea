# Leave Portal App

Spring Boot application that accepts leave request files (.txt), categorizes them by keyword
rules, uploads the original file to OCI Object Storage, persists a record to a database, and
authenticates users via OAuth 2.0.

> This build covers the core requirements only. The bonus challenge (PDF support + LLM-based
> categorization) is not included.

## Prerequisites
- Java 17+
- Maven Wrapper (`./mvnw`) — see note below if it's missing from your checkout
- An OCI Object Storage bucket + local `~/.oci/config` file (or your own credentials)
- An OAuth2 provider (Google/Microsoft) client id/secret

> If `mvnw` / `mvnw.cmd` aren't present in your copy of the project, generate them once with
> `mvn -N io.takari:maven:wrapper` (requires a local Maven install), or simply run/build the
> app directly from IntelliJ's Maven tool window instead.

## OCI credential setup
1. Place your provided `oci_object_store_pvt.pem` (and public key, if given) somewhere private, e.g. `~/.oci/oci_object_store_pvt.pem`. Never commit these.
2. Create `~/.oci/config` (or copy the one you were given) with:
```ini
   [DEFAULT]
   user=<your-user-ocid>
   fingerprint=<key-fingerprint>
   tenancy=<tenancy-ocid>
   region=us-ashburn-1
   key_file=~/.oci/oci_object_store_pvt.pem
```
3. Point the app at it via `OCI_CONFIG_FILE=~/.oci/config` (this is already the default).
4. Default bucket is `sick-leaves-bucket`; override with `OCI_BUCKET_NAME` if yours differs.

## Database setup (embedded H2 - no install needed)
No Docker, no separate DB server, no extra disk space required. The app uses H2 in
**file-based** mode: data is written to `./data/leaveportal.mv.db` next to the project, so
records survive app restarts (unlike an in-memory DB).

> Spring Boot 4 moved the H2 web console out of core auto-configuration. This project already
> includes the required `spring-boot-h2console` dependency in `pom.xml` so the console works
> out of the box — no extra setup needed.

Nothing to configure — it works out of the box. To inspect the data while the app is running:
1. Open `http://localhost:8080/h2-console` in your browser.
2. JDBC URL: `jdbc:h2:file:./data/leaveportal;AUTO_SERVER=TRUE`
3. Username: `sa`, Password: *(leave blank)*
4. Click **Connect**, then run:
```sql
   SELECT * FROM leave_requests;
```

### Verifying data was saved end-to-end
1. Run the app, then upload a sample file via `POST /api/leave/upload`.
2. Open the H2 console as described above and connect.
3. Run `SELECT * FROM leave_requests;` — the record from the upload should appear with the
   same category, matched reason, and OCI object name/id returned in the API response.

If you'd rather use a real Postgres/MySQL/Oracle DB later, just override
`DB_URL` / `DB_USERNAME` / `DB_PASSWORD` / `DB_DRIVER` as env vars — no code changes needed.

## Configuration
Copy the values you need into environment variables (never commit real secrets to
`application.properties`):

```bash
export OCI_REGION=us-ashburn-1
export OCI_NAMESPACE=your-namespace
export OCI_BUCKET_NAME=your-bucket
export OCI_CONFIG_FILE=~/.oci/config
export OCI_PROFILE=DEFAULT

export OAUTH_CLIENT_ID=your-client-id
export OAUTH_CLIENT_SECRET=your-client-secret
export OAUTH_ISSUER_URI=https://accounts.google.com

# Only needed if you swap the default embedded H2 for a real DB
export DB_URL=jdbc:postgresql://localhost:5432/leaveportal
export DB_USERNAME=leaveportal
export DB_PASSWORD=leaveportal
export DB_DRIVER=org.postgresql.Driver
```

## Running locally
```bash
./mvnw spring-boot:run
```

The app starts on `http://localhost:8080` (configurable via `SERVER_PORT`). Since all
endpoints (except `/actuator/health` and `/h2-console/**`) require authentication, visiting
any `/api/leave/*` URL in a browser will redirect you to Google's login page first.

## API

### `POST /api/leave/upload`
Multipart upload, field name `file`. Requires an authenticated session.

Accepted file type: `.txt` (core part only — no PDF/bonus support in this build).

Sample response:
```json
{
  "authenticatedUser": "jane@example.com",
  "fileName": "sick-leave-sample.txt",
  "category": "SICK_LEAVE",
  "matchedReason": "Matched keyword(s): doctor, fever",
  "uploadedAt": "2026-08-05T10:15:30Z",
  "ociObjectName": "3f2a1c9e-sick-leave-sample.txt",
  "ociObjectId": "\"a1b2c3d4e5f6...\""
}
```

### `GET /api/leave/files`
Lists the names of all objects currently in the bucket.

### `GET /api/leave/files/{objectName}`
Streams a single object back for download.

## Sample files
See the `samples/` folder for one `.txt` example per leave category.