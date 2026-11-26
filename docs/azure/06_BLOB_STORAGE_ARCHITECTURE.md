# 06 — Azure Blob Storage & Media Architecture

## 1. Storage Account Design (`infra/terraform/storage.tf`)

- **Account Tier / Kind / Replication:** `Standard` / `StorageV2` / `Hot` / `LRS` (₹1.9046/GB/month in `centralindia`).
- **Transport & Durability:** HTTPS-only, minimum `TLS 1.2`, 14-day blob soft-delete, 7-day container soft-delete, `lifecycle { prevent_destroy = true }`.
- **Authentication:** **Zero storage account keys or SAS tokens on the VM.** The Linux VM uses its **SystemAssigned Managed Identity** granted least-privilege **`Storage Blob Data Contributor`** scoped strictly to the Luca Brasi Storage Account (`infra/terraform/identity.tf`).

## 2. Container Layout

| Container Name | Access Level | Purpose | Publicly Accessible? |
|---|---|---|---|
| `product-images` | `blob` (read-only) | Product photography (JPEG, PNG, WebP, AVIF, max 10 MB) | Yes (read-only media) |
| `product-videos` | `blob` (read-only) | Product showcase videos (MP4, WebM, max 25 MB) | Yes (read-only media) |
| `promotional-banners` | `blob` (read-only) | Homepage & seasonal campaign imagery | Yes (read-only media) |
| `database-backups` | **`private`** | Encrypted/checksummed `pg_dump -Fc` PostgreSQL archives + `.sha256` | **NEVER** (blocked at Azure, Caddy, and Spring Boot) |

## 3. Dual-Provider Spring Boot Media Abstraction

- Controlled by `MEDIA_STORAGE_PROVIDER`:
  - `local` (default for local dev & unit tests): `LocalMediaStorageService` writes to `/var/lib/lucabrasi/uploads`.
  - `azure` (default in production Compose): `AzureBlobMediaStorageService` builds `BlobServiceClient` via `DefaultAzureCredentialBuilder` (VM Managed Identity).
- **Upload Security (`MediaValidationUtil.java`):**
  1. Validates allowed extension + MIME type (`jpg`, `jpeg`, `png`, `webp`, `avif`, `mp4`, `webm`).
  2. Validates **file magic bytes** (rejects renamed HTML/scripts masquerading as `image/jpeg` — verified by integration test!).
  3. Enforces max file size (10 MB images, 25 MB videos).
  4. Generates UUID blob filenames (`products/<uuid>.<ext>`), preventing directory traversal and filename collisions.
  5. Persists `blob_name`, `content_type`, and `file_size_bytes` in PostgreSQL (`V3__production_hardening_and_blob_media.sql`).

## 4. Migration Utility (`deploy/scripts/migrate-media.sh`)

To migrate existing on-VM images/videos into Azure Blob Storage without downtime:
```bash
# 1. Dry-run preview first
/opt/lucabrasi/deploy/scripts/migrate-media.sh --dry-run

# 2. Execute idempotent upload via Managed Identity (preserves original local files)
/opt/lucabrasi/deploy/scripts/migrate-media.sh
```
The script skips identical already-uploaded blobs by size check, writes a JSON manifest to `/var/lib/lucabrasi/media-migration-manifest.json`, sets `Cache-Control: public, max-age=2592000, immutable`, and never deletes source files.
