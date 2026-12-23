# Mobile app layer and roadmap

Date: 23 December 2026. Status refers to branch `fix/dashboard-robustness` (not yet merged or deployed).

## 1. Where things stand

| Part | Status |
|---|---|
| Mobile API for riders and brand partners (`/api/mobile/v1`) | **Built** |
| Delivery code: emailed to customer, entered by rider, checked by server | **Built** (email since PR #4; app endpoint now) |
| Delivery code in the customer's own account (`GET /api/v1/customer/orders`) | **Built**: shown only while the parcel is on its way |
| Automatic order emails (paid, out for delivery with code, delivered) | **Built**, off until `ORDER_EMAILS_ENABLED=true` |
| Message studio (staff send one email at a time) | Built earlier |
| Customer mobile API (bearer tokens for customers) | Planned, section 5 |
| Push notifications, SMS, WhatsApp | Planned, section 5 |
| The mobile apps themselves | Planned, section 6 |

## 2. Mobile API, version 1

Base path `/api/mobile/v1`. JSON in and out. Errors always look like `{"error": "...", "message": "..."}`.

### Sign-in

| Call | What it does |
|---|---|
| `POST /auth/login` `{email, password, deviceName}` | Returns `{token, expiresAt, role, name, email}`. Only rider and brand partner logins (same email and password as the web portal). Staff logins are refused. |
| `POST /auth/logout` | Ends this device's token. |
| `GET /me` | Profile: partner code, city, PIN coverage, and for riders cash held, cash limit and deliveries completed. |

Every other call needs the header `Authorization: Bearer <token>`.

**Token rules:**
- Tokens are random, last 30 days, and are stored on the server only as a SHA-256 hash.
- They stop working at once when the partner is suspended or the rider paused, and every device is signed out when the password is reset.
- 5 wrong passwords lock that email for 15 minutes.

### Rider

| Call | What it does |
|---|---|
| `GET /rider/deliveries?view=open\|all` | Assigned stops: customer name and phone, address, PIN, items (name, size, colour, quantity), payment status and cash to collect. Never includes the delivery code or the customer's email. |
| `GET /rider/deliveries/{id}` | One stop. Other riders' stops return 404. |
| `POST /rider/deliveries/{id}/status` `{action, note}` | `ACCEPT_DELIVERY`, `PICKED_UP`, `OUT_FOR_DELIVERY`, `FAILED_ATTEMPT` (note required). |
| `POST /rider/deliveries/{id}/complete` `{code, cashCollectedRupees, note}` | Completes the delivery after the customer reads out their code. A wrong code returns 422 `wrong_delivery_code` with attempts left. After 5 wrong codes the stop is locked until operations send a new code. |

### Brand partner hub

| Call | What it does |
|---|---|
| `GET /partner/orders` | Orders routed to this hub, with items. |
| `POST /partner/orders/{id}/action` `{action}` | `ACCEPT_HUB` (accept and quality check) or `MARK_PACKED` (ready for pickup). |

All rules from the web portals apply unchanged: cash limits, the delivery code, closed-order protection and the activity record. The API calls the same server code as the portals.

## 3. Delivery verification code

1. Operations assign a rider. The server creates a 6-digit code and emails it to the customer.
2. If the email fails, staff see the code and can pass it on. Logged-in customers also see it under My orders while the parcel is on its way.
3. If `ORDER_EMAILS_ENABLED=true`, the "out for delivery" email repeats the code.
4. At the door the rider enters the code (portal or app). The server checks it; the rider never sees it.
5. 5 wrong codes lock the stop. Operations press "Send a new delivery code" on the order page.

## 4. Email services and their limits

All mail goes through Azure Communication Services SMTP and shares one budget. That budget is `CUSTOMER_MAX_EMAILS_PER_HOUR`, currently 10 on the server, with at most 5 a minute. Sign-in codes are always kept 2 of those.

| Email | Trigger | Default |
|---|---|---|
| Sign-in / registration code | Customer requests it | On |
| Delivery code | Rider assigned, or new code issued | On |
| Message studio | Staff press Send | On |
| Order confirmed | Payment confirmed | Off (`ORDER_EMAILS_ENABLED`) |
| Out for delivery, with code | Rider marks out for delivery | Off (`ORDER_EMAILS_ENABLED`) |
| Delivered | Delivery completed | Off (`ORDER_EMAILS_ENABLED`) |

**To send order emails at real volume:**
1. Connect your own domain to Azure Communication Services Email. The Azure-managed domain has low sending limits.
2. Ask Azure for a higher sending quota.
3. Raise `CUSTOMER_MAX_EMAILS_PER_HOUR` to match.
4. Then set `ORDER_EMAILS_ENABLED=true`.

Each automatic email is sent at most once per order and event, after the order change is saved, in the background, so a slow mail server never delays an order. The `order_emails` table records whether each was sent.

## 5. Server work still needed for apps

| Item | Why | Size |
|---|---|---|
| Customer bearer tokens (`/api/mobile/v1/customer/...`) reusing the email-code sign-in | Customer app; today customer sign-in is cookie-based for the website | Medium |
| Push notifications (Firebase Cloud Messaging): device token table, send on assignment, out for delivery and delivered | Cheaper and instant compared with email; saves the mail budget | Medium |
| Rider availability and live location (opt-in, while on shift) | Dispatch mockup's availability, load and route map | Large |
| SMS and WhatsApp sending (for example through an Indian SMS provider or the WhatsApp Business API) | Message studio tabs; delivery code by SMS | Medium, plus provider costs and DLT registration |
| Photo proof of delivery upload | Optional proof in the rider mockup | Small |
| API versioning and OpenAPI docs published for app developers (Swagger is off in production) | Stable contract for apps | Small |
| Per-device token list in the admin ("signed-in devices", sign out a device) | Lost-phone handling | Small |

## 6. The apps

Recommended: one Flutter codebase for Android and iOS. Flutter is already installed on the development machine.

| Phase | App | Uses | Depends on |
|---|---|---|---|
| 1 | Rider app | Sections 2 and 3 (ready now) | Nothing more |
| 2 | Partner hub app | Section 2 (ready now) | Nothing more |
| 3 | Customer app | Catalog, checkout, orders and delivery code | Customer bearer tokens; push notifications |

Store tokens in the phone's secure storage (Keychain or Keystore), never in plain preferences. Handle 401 by returning to sign-in. Keep the app working on poor signal by queueing status changes and retrying, but never queue the delivery code check: it must happen online at the door.

## 7. Remaining mockup features (dashboard)

The audit report in the storefront repo (`docs/reff/AUDIT_REPORT.md`) has the per-screen scores. Still missing after this round:

| Screen | Still missing |
|---|---|
| Overview | Date picker for any day, coverage map, "Create order" for phone orders |
| Orders | Bulk selection, side-panel view |
| Dispatch | Rider availability and live load, route map, saving a draft assignment |
| Brand partners | Performance tab, documents, settlement statements, emailed invitations |
| Delivery partners | Live capacity, cash settlement history (settling still just resets to zero) |
| PIN coverage | Map, per-PIN cash-on-delivery setting, assignment-rule editor with impact preview |
| Customers | Shared inbox, call logging, segments, SMS and WhatsApp consent |
| Message studio | Drafts, test send, formatted (HTML) emails, SMS and WhatsApp |
| Product editor | Required-content checklist, preview, drag and drop, media library |
| Payments | Reconciliation against provider settlement reports, cash settlement tab |
| Reviews | Awaiting and Reported tabs, rating and date filters, moderation reason, reporting by customers |
| Partner workspace | Items per order, due times, earnings statement, contact operations |
| Rider screens | Now an API (section 2); the phone app itself is phase 1 above |
