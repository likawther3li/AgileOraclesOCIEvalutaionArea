# Leave Portal App

Spring Boot application that accepts leave request files (.txt and .pdf), uploads the original file to OCI Object Storage, persists a record to an Oracle database, authenticates users via OAuth 2.0, and lets a user list/download their own files. Leave category classification runs as a **separate background job** using an LLM (Phase 5) rather than at upload time.

Deployed for Part 2 as **Pair Kappa** (Kawther / Razan) — DB port `1530`, app ports `8099` / `8100`, shared bucket `leave-bucket-pair-05`.

---

## Table of Contents
- [Local Development (Part 1)](#local-development-part-1)
- [Part 2 — Production Deployment, Phase by Phase](#part-2--production-deployment-phase-by-phase)
  - [Phase 0 — Recon](#phase-0--recon)
  - [Phase 1 — Oracle Free DB](#phase-1--oracle-free-db)
  - [Phase 2 — Running the App on the OCI Compute VM](#phase-2--running-the-app-on-the-oci-compute-vm)
  - [Phase 3 — Object Storage, Shared](#phase-3--object-storage-shared)
  - [Phase 4 — List & Download](#phase-4--list--download)
  - [Phase 5 — Background LLM Categorization](#phase-5--background-llm-categorization)
  - [Phase 6 — OAuth](#phase-6--oauth)
- [API](#api)
- [Configuration Reference](#configuration-reference)
- [Bonus Features Implemented](#bonus-features-implemented)

---

## Local Development (Part 1)

### Prerequisites
- Java 17+
- Maven Wrapper (`./mvnw`)
- An OCI Object Storage bucket + local `~/.oci/config` file
- An OAuth2 provider (Google) client id/secret

### OCI credential setup
1. Place your private key (e.g. `oci_object_store_pvt.pem`) somewhere private, e.g. `~/.oci/oci_object_store_pvt.pem`. **Never commit these.**
2. Create `~/.oci/config`:
   ```
   [DEFAULT]
   user=<your-user-ocid>
   fingerprint=<key-fingerprint>
   tenancy=<tenancy-ocid>
   region=us-ashburn-1
   key_file=~/.oci/oci_object_store_pvt.pem
   ```
3. `OCI_CONFIG_FILE=~/.oci/config` is already the default.

### Database (local dev — embedded H2)
Defaults to H2 in file-based mode (`./data/leaveportal.mv.db`) — no install needed. Console at `http://localhost:8080/h2-console`, JDBC URL `jdbc:h2:file:./data/leaveportal;AUTO_SERVER=TRUE`, user `sa`, blank password.

Swapping to a real DB (Oracle, for production) needs **zero code changes** — just override `DB_URL` / `DB_USERNAME` / `DB_PASSWORD` / `DB_DRIVER` as environment variables. This is exactly how Phase 2 below works.

### Running locally
```bash
./mvnw spring-boot:run
```
Runs on `http://localhost:8080` (configurable via `SERVER_PORT`).

---

## Part 2 — Production Deployment, Phase by Phase

### Phase 0 — Recon

- Extracted `oracle-free-db-23-slim-container-setup.zip`, read the full README inside it.
- SSH access confirmed via PuTTY using the provided `.ppk` private key:
  ```
  Host: opc@<PUBLIC_IP>   Port: 22   Auth: oci_key.ppk
  ```
- Confirmed on the VM (Oracle Linux 9.8):
  ```bash
  cat /etc/os-release   # Oracle Linux Server 9.8
  java -version         # OpenJDK 17.0.19 LTS — already present, no install needed
  docker --version      # Docker 29.6.2 — already present
  df -h                 # confirmed enough free disk space
  ```
- Recorded our pair's assigned values from the port/bucket allocation table:

  | Item | Value |
  |---|---|
  | App port (main) | `8099` |
  | App port (spare) | `8100` |
  | Oracle DB port | `1530` |
  | Shared OCI bucket | `leave-bucket-pair-05` |
  | DB schema (this pair) | `LEAVE_KAPPA` |

### Phase 1 — Oracle Free DB

- Uploaded the container setup files to `/home/opc/oracle-db-kappa/` via WinSCP (SFTP over the same SSH key).
- Customized `docker-compose.yml`: changed the port mapping from the default `1521:1521` to our assigned `1530:1521` (host:container — the container always listens on `1521` internally; the *host* side is what has to match our assignment).
- Copied `sample.env` → `.env` and set `ORACLE_PASSWORD` for the SYS/SYSTEM admin account.
- Customized `init/01_app_schemas.sql` (runs automatically on first container start) to replace the generic `app1`/`app2` placeholders with our real schema names and per-member isolation:
  - `LEAVE_KAPPA` (tablespace `leave_kappa_data`) — this pair member
  - `LEAVE_KAPPA2` (tablespace `leave_kappa2_data`) — peer's schema, same DB instance
- Started the container:
  ```bash
  docker compose up -d
  docker compose logs -f oracle   # watched until "DATABASE IS READY TO USE!"
  ```
- Verified both schemas were created correctly:
  ```bash
  docker exec -it oracle-free sqlplus LEAVE_KAPPA/<password>@//localhost:1521/FREEPDB1
  SELECT username, default_tablespace FROM dba_users WHERE username IN ('LEAVE_KAPPA','LEAVE_KAPPA2');
  ```
- Opened the DB port on the host firewall:
  ```bash
  sudo firewall-cmd --permanent --add-port=1530/tcp
  sudo firewall-cmd --reload
  ```
- Designed the metadata table via a JPA `@Entity` (`LeaveRequestRecord`) — Hibernate creates it automatically on first app boot with exactly the columns required by the task: `user_email`, `attached_filename`, `reason_for_leave`, `leave_category` (nullable), `created_at`, `oci_object_name`, `oci_object_id`, `oci_bucket_name`.

**Connecting to this DB from outside the container — port cheat sheet:**

| Caller | Port to use |
|---|---|
| Inside the container (`docker exec ...`) | `1521` |
| Spring Boot app / standalone Java programs on the *same* VM | `1530` (the mapped host port) |
| Anything outside the VM (your laptop, your peer's app) | `<PUBLIC_IP>:1530` |

### Phase 2 — Running the App on the OCI Compute VM

- Added the Oracle JDBC driver (`ojdbc11`) to `pom.xml`, alongside the existing H2 dependency — both coexist; Spring Boot picks the driver based on whichever `DB_URL` is active at runtime, so local dev and production use the same jar unmodified.
- Built the deployable jar:
  ```bash
  ./mvnw clean package
  ```
- Uploaded `target/leave-portal-app-*.jar` to `/home/opc/leave-portal-app-kawther/` via WinSCP.
- Uploaded our `.oci/config` + private key into the same app directory (`.oci/` subfolder) and corrected `key_file=` inside `config` to the Linux path (it originally pointed at a Windows path from local dev).
- Ran a manual smoke test first (`java -jar ...`) before wiring up systemd, to confirm DB + OCI + Tomcat all started cleanly with the production values.
- Created a **systemd service** so the app survives terminal disconnects and VM reboots. Secrets live in an *untracked* `app.env` file (never committed), referenced via `EnvironmentFile`:
  ```ini
  # /etc/systemd/system/leave-portal-kawther.service
  [Unit]
  Description=Leave Portal App - Kawther (Pair Kappa)
  After=network.target docker.service

  [Service]
  Type=simple
  User=opc
  WorkingDirectory=/home/opc/leave-portal-app-kawther
  EnvironmentFile=/home/opc/leave-portal-app-kawther/app.env
  ExecStart=/usr/bin/java -jar /home/opc/leave-portal-app-kawther/leave-portal-app-0.0.1-SNAPSHOT.jar
  Restart=on-failure
  RestartSec=10

  [Install]
  WantedBy=multi-user.target
  ```
  ```bash
  sudo systemctl daemon-reload
  sudo systemctl enable leave-portal-kawther
  sudo systemctl start leave-portal-kawther
  sudo systemctl status leave-portal-kawther
  ```
- **Issue hit & fixed — SELinux blocking the env file:** `journalctl` showed `Failed to load environment files: Permission denied` even though file ownership/`chmod 600` were correct. Confirmed via `sudo ausearch -m avc -ts recent` (an `avc: denied { read }` entry for `systemd` against the file). Fixed by relabeling the file's SELinux context:
  ```bash
  sudo semanage fcontext -a -t systemd_unit_file_t "/home/opc/leave-portal-app-kawther/app.env"
  sudo restorecon -v /home/opc/leave-portal-app-kawther/app.env
  ```
- **Issue hit & fixed — stale process holding the port:** After code updates + `systemctl restart`, saw `Web server failed to start. Port 8099 was already in use` in the logs. Diagnosed with `sudo lsof -i :8099`, killed the stale PID, confirmed the port was free, then restarted the service cleanly.
- Opened the app ports on the host firewall:
  ```bash
  sudo firewall-cmd --permanent --add-port=8099/tcp
  sudo firewall-cmd --permanent --add-port=8100/tcp
  sudo firewall-cmd --reload
  ```
- Opening firewalld alone was **not** enough for outside access — the OCI **Security List / NSG** also needed an ingress rule for `1530`, `8099`, `8100`. We didn't have Console access ourselves, so we asked the instructor to add these rules; verified externally afterward with:
  ```powershell
  Test-NetConnection -ComputerName <PUBLIC_IP> -Port 8099
  ```

### Phase 3 — Object Storage, Shared

- `OCI_BUCKET_NAME=leave-bucket-pair-05` — same bucket as our peer, configured via environment variable, no code changes.
- Upload naming already prefixes every object with the uploader's identity (`OciStorageService.upload(...)` sanitizes the username and prepends it, plus a short random id) — this keeps our objects visibly separate from our peer's inside the shared bucket without any manual tagging step.
- Verified end-to-end: uploaded a file, confirmed the API response returned a real `ociObjectName` / `ociObjectId`, and confirmed the object appeared under the correct namespace/bucket via the OCI SDK logs (`Setting endpoint to https://objectstorage.us-ashburn-1.oraclecloud.com`).

### Phase 4 — List & Download

Reworked the `LeaveRequestRecord` entity, repository, DTOs, and controller so listing and downloading are backed by the database (not a raw OCI listing) and categorization no longer happens at upload time:

- **Entity:** category removed from the constructor (starts `NULL`); added `ociBucketName`; explicit `@Column(name = "...")` on every field so the generated table matches the required column names exactly.
- **Repository:** added `findByUserEmailOrderByCreatedAtDesc` (for the list endpoint, scoped per user) and `findByOciObjectName` (for the download endpoint, to verify ownership before streaming).
- **Controller:**
  - `GET /api/leave/files` — returns only the authenticated user's own files, joined with DB metadata (category, uploader, timestamp), not a bare object-name dump.
  - `GET /api/leave/files/{objectName}` — looks the record up first, checks it belongs to the caller (the bucket is shared with our peer, so this prevents downloading each other's files by guessing an object name), then streams it back with `Content-Disposition: attachment` and the original filename.
- **Minimal UI** (`static/index.html`) — plain HTML/CSS/JS (no framework), two sections:
  - **Upload a Leave Request** — file picker + upload button, calls `/api/leave/upload` via `fetch`.
  - **My Files** — calls `/api/leave/files` on load, renders a table (filename / category / uploaded-at / download link), with a manual Refresh button.

### Phase 5 — Background LLM Categorization

Built as a genuinely **standalone Java program** (separate Maven project, `leave-category-updater/`, not part of the Spring Boot build) per the task wording — connects to Oracle directly via plain JDBC, no Spring/Hibernate involved:

1. `SELECT id, reason_for_leave FROM leave_requests WHERE leave_category IS NULL`
2. For each row, sends `reason_for_leave` to an LLM with a fixed prompt listing the six valid categories and asking for exactly one back.
3. `UPDATE leave_requests SET leave_category = ? WHERE id = ?`

Run manually (or schedule via cron) on the same VM as the app, using the DB's internal port:
```bash
cd leave-category-updater
export DB_URL="jdbc:oracle:thin:@//localhost:1530/FREEPDB1"
export DB_USERNAME=LEAVE_KAPPA
export DB_PASSWORD=<password>
export GROQ_API_KEY=<your-key>
java -jar leave-category-updater-1.0.0.jar
```

Handles multiple pending records in a single run — tested successfully classifying batches of 1 and 3 records at once, across all six leave categories (sick, annual, emergency, maternity, unpaid, and re-runs of maternity), each classified correctly.

**LLM provider notes:** started with Gemini (task's suggested default), but the free-tier quota came back as `limit: 0` for our account/region regardless of model — not something billing-free troubleshooting could resolve without linking a card, which we chose not to do. Tried DeepSeek next (insufficient balance on a fresh account). Settled on **Groq** (Llama 3.3 70B) — free tier, no card required, OpenAI-compatible request format, worked immediately. Swapping providers only meant changing the endpoint URL, the request/response JSON shape, and the env var name — the DB read/update logic didn't change.

### Phase 6 — OAuth

Done last, after everything else was green, per the task's explicit warning.

- Google rejects bare IP addresses as OAuth redirect URIs (must be `localhost` or a real domain). Used the free **[nip.io](https://nip.io)** wildcard DNS service, which resolves `<ip>.nip.io` straight back to the IP with zero DNS setup required:
  ```
  http://<PUBLIC_IP>.nip.io:8099/
  ```
- Added the corresponding redirect URI in Google Cloud Console → Credentials → OAuth Client → Authorized redirect URIs:
  ```
  http://<PUBLIC_IP>.nip.io:8099/login/oauth2/code/google
  ```
  (kept the original `http://localhost:8080/...` entry too, for local dev).
- **Issue hit — persistent `redirect_uri_mismatch`** despite the URI matching character-for-character (confirmed via Google's own "error details" page, which echoes back the exact `redirect_uri` it received). Waited well beyond Google's stated propagation window (5 min–few hours), tried re-saving, tried deleting and re-adding the URI, tried adding `localhost:8099` as a same-VM SSH-tunnel fallback (`ssh -L 8099:localhost:8099 opc@<PUBLIC_IP>`) — all hit the identical error, including `localhost`, which normally works instantly. This pointed at a stuck/corrupted state on that specific OAuth Client rather than a config mistake.
- **Fix:** created a brand-new OAuth Client from scratch (rather than continuing to edit the old one), added all three redirect URIs to it at creation time, updated `app.env` with the new `OAUTH_CLIENT_ID` / `OAUTH_CLIENT_SECRET`, restarted the service. Worked immediately — both via `localhost` (tunnel) and directly via the public `nip.io` URL.
- Confirmed end-to-end: logged in via Google, confirmed the authenticated email appears correctly in both the API response and the `leave_requests.user_email` column (verified visually via DbVisualizer).

---

## API

### `POST /api/leave/upload`
Multipart upload, field name `file`. Requires an authenticated session. Accepted file types: `.txt`, `.pdf`.

```json
{
  "userEmail": "jane@example.com",
  "attachedFilename": "sample.txt",
  "leaveCategory": null,
  "reasonForLeave": "...",
  "createdAt": "2026-08-10T07:45:10Z",
  "ociObjectName": "jane-example-com-...-sample.txt",
  "ociObjectId": "...",
  "ociBucketName": "leave-bucket-pair-05"
}
```

### `GET /api/leave/files`
Returns the authenticated user's own files, backed by the database (filename, category, uploader, timestamp) — not a raw OCI listing.

### `GET /api/leave/files/{objectName}`
Streams the file back with a proper `Content-Disposition: attachment` header. Verifies the requester owns the record before streaming.

### `GET /actuator/health`
Public health check (no auth required). Returns `{"groups":["liveness","readiness"],"status":"UP"}`.

---

## Configuration Reference

Never commit real secrets. All production values live in an untracked `app.env` on the server; locally, use environment variables or your IDE's run configuration.

```bash
# Server
export SERVER_PORT=8099

# Database
export DB_URL=jdbc:oracle:thin:@//localhost:1530/FREEPDB1
export DB_USERNAME=LEAVE_KAPPA
export DB_PASSWORD=<password>
export DB_DRIVER=oracle.jdbc.OracleDriver

# OCI Object Storage
export OCI_REGION=us-ashburn-1
export OCI_NAMESPACE=<your-namespace>
export OCI_BUCKET_NAME=leave-bucket-pair-05
export OCI_CONFIG_FILE=/home/opc/leave-portal-app-kawther/.oci/config
export OCI_PROFILE=DEFAULT

# OAuth2 Client (Google)
export OAUTH_CLIENT_ID=<your-client-id>
export OAUTH_CLIENT_SECRET=<your-client-secret>
export OAUTH_ISSUER_URI=https://accounts.google.com

# Category classifier only (separate program)
export GROQ_API_KEY=<your-key>
```

---

## Bonus Features Implemented

Beyond the core requirements, the following optional bonus points were added:

### Health Check Endpoint
Added Spring Boot Actuator (`spring-boot-starter-actuator`). Publicly accessible (no auth required, matching standard health-check conventions) at:
```
GET /actuator/health
```
Returns `{"groups":["liveness","readiness"],"status":"UP"}`. Already excluded from authentication in `SecurityConfig` (`.requestMatchers("/actuator/health").permitAll()`).

### PDF Support
Upload now accepts both `.txt` and `.pdf` files (`accept=".txt,.pdf"` on the file input, and `.pdf` added to the server-side allow-list). PDF text is extracted using **Apache PDFBox** (`Loader.loadPDF(...)` + `PDFTextStripper`) instead of reading raw bytes as UTF-8, so `reason_for_leave` contains the actual readable text from the PDF rather than binary garbage. No changes were needed to storage, listing, download, or the LLM categorizer — they all treat the extracted text identically regardless of source format. Tested end-to-end: a `.pdf` upload was correctly classified by Phase 5's categorizer, same as `.txt` uploads.

### Background LLM Worker
Covered in [Phase 5](#phase-5--background-llm-categorization) above — implemented as part of the core Phase 5 requirement.

**Not implemented (optional):**
- PAR-based direct-to-OCI downloads (downloads currently proxy through the Spring Boot app rather than redirecting to a pre-authenticated OCI URL).
- Batching multiple records into a single LLM prompt for bulk categorization (the categorizer currently classifies one record per LLM call — simpler, and prioritized given time constraints).
