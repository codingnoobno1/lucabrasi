# Luca Brasi International — Spring Boot Backend & Native Admin Console

Spring Boot 3.4 (Java 21) commerce backend, **PostgreSQL 16** database (Flyway-migrated), **On-VM local image & video store**, **Razorpay** advance payments (UPI QR / Google Pay / Debit & Credit Cards) with idempotent webhook verification, and a **Spring Native Thymeleaf Admin UI** at `/admin` — engineered to run reliably on the **cheapest Azure Linux VM** (`Standard_B1ms` 2 GiB RAM ~\$15/mo, or `Standard_B1s` Free-Tier eligible 1 GiB RAM + 2 GiB swap).

## What Is Included

| Layer | Details |
|---|---|
| **Storefront REST API (`/api/v1/**`)** | Categories (5 active + 5 provisioned = 10 total), catalog search/sort, product detail + reviews + related products, 20 dealer coupon validator, multi-item orders, Razorpay signature & idempotent webhook verification, 6-stage Yamuna Nagar order tracking, partner/dealership enquiries (`₹35,000` / `₹60,000` / `₹1.5 Lakh`). |
| **Spring Native Admin UI (`/admin`)** | Secured by Spring Security (BCrypt form login + CSRF). Full management of Products, 10 Categories, **On-VM photo/video uploads**, MRP/selling price/daily bulk discounts + audit trail, **20 pre-seeded Dealer Coupons (`LBI-DEALER-01..20`)**, Orders & courier AWB tracking, Partner Enquiries, Reviews moderation, and Store Settings. |
| **On-VM Media Store (`/media/**`)** | Stored at `APP_MEDIA_STORAGE_DIR` (`/var/lib/lucabrasi/uploads` on Azure VM) behind `MediaStorageService` so migrating to Azure Blob Storage later requires swapping only one implementation. |
| **Cheapest Azure VM Infrastructure** | [`infra/terraform/`](infra/terraform/) provisions an Ubuntu 24.04 VM in `centralindia` (`Standard_B1ms` default / `Standard_B1s` free-tier option) with a 2 GiB swapfile, safe UFW firewall, Docker Compose v2, Caddy auto-TLS, and daily `pg_dump` backups. |

## Local Quick Start

For the redesigned operations workspace, supported integrations and desktop/mobile preview checks, see [Admin UI v2](docs/ADMIN_UI_V2.md).

For Razorpay/Paytm SDK configuration, signed callbacks and the browser checkout module, see [Payment SDKs](docs/PAYMENT_SDKS.md).

```bash
# 1. Start local PostgreSQL 16
docker compose -f deploy/docker-compose.local.yml up -d

# 2. Run Spring Boot (Java 21)
cp .env.example .env
mvn spring-boot:run
```

- Native Spring Admin UI: `http://localhost:8080/admin` (default bootstrap email/password from `.env.example`)
- Storefront REST API Swagger: `http://localhost:8080/swagger-ui.html`
- Health check: `http://localhost:8080/actuator/health`

## Deploy to Cheapest Azure VM (`centralindia`)

```bash
cd infra/terraform
cp terraform.tfvars.example terraform.tfvars
# Fill in your SSH public key and your public IP CIDR
terraform init
terraform plan
terraform apply
```

Then copy `deploy/` and `.env` to `/opt/lucabrasi/` on the VM and launch:

```bash
cd /opt/lucabrasi/deploy
docker compose -f docker-compose.vm.yml up -d
```

Point your Next.js storefront (`shoes_startup`) to the VM by setting:
- `NEXT_PUBLIC_API_BASE_URL=https://api.lucabrasiinternational.com`
- `NEXT_PUBLIC_ADMIN_URL=https://api.lucabrasiinternational.com/admin`
