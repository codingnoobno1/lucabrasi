# Razorpay and Paytm payment SDKs

This prepares the Java backend and a reusable browser checkout module for both gateways. Razorpay remains the default for existing clients. Paytm is disabled by default. The storefront's existing checkout has not been changed to offer a Paytm selector; it must explicitly request `paymentProvider: "PAYTM"` and invoke the prepared browser module when that option is added.

## SDK and layer choices

- Razorpay uses the official `com.razorpay:razorpay-java:1.4.10` SDK for order creation and payment retrieval. Existing constant-time checkout/webhook HMAC verification remains in place, and only captured INR payments with the stored order and amount are accepted.
- Paytm uses the official `io.github.paytm:paytmpayments-checksum:2.1.1` library and signed HTTPS transaction APIs. This avoids the older full PG SDK documentation's HTTP artifact repository. Initiation and transaction-status responses are checksum verified. Callback form checksums are verified before calling the status API.
- `PaytmGatewayService` handles provider I/O; `PaytmPaymentService` checks order access and coordinates verification; `PaytmSettlementService` writes the verified state in a short database transaction under an order lock. Paytm verification performs network I/O before acquiring that lock.
- `org.json`, Commons Text and Commons Lang are pinned to newer releases instead of inheriting the Razorpay SDK's old transitive versions. OkHttp and its logging interceptor use the compatible 4.12.0 BOM. SDK tests exercise the resolved runtime; SDK HTTP body logging is disabled.

Official references: [Razorpay Java SDK](https://github.com/razorpay/razorpay-java), [Paytm checksum library](https://github.com/paytm/Paytm_JAVA_Checksum), [initiate transaction](https://www.paytmpayments.com/docs/api/initiate-transaction-api/), [transaction status](https://www.paytmpayments.com/docs/api/v3/transaction-status-api/), and [Paytm CheckoutJS reference](https://github.com/paytm/paytm-agent-skills/blob/main/skills/js-checkout/references/REFERENCE.md).

## Merchant configuration

Keep credentials on the backend, in the existing protected Azure environment file or secret store. Never use `NEXT_PUBLIC_` variables for either merchant secret. Credentials are not returned by the provider discovery endpoint.

For local Windows development, put credentials in the checkout's ignored `.env` file. Run `powershell -NoProfile -File tools/run-local.ps1 -CheckConfig` to check presence and mode without displaying values, or run it without `-CheckConfig` to start Spring Boot with that environment. A local `.env` does not change Azure's runtime configuration. Start the local PostgreSQL database first when running the application.

```dotenv
# Start with Razorpay test-mode keys.
RAZORPAY_KEY_ID=rzp_test_...
RAZORPAY_KEY_SECRET=...
RAZORPAY_WEBHOOK_SECRET=...

# Paytm sandbox, independently enabled.
PAYTM_ENABLED=true
PAYTM_ENVIRONMENT=STAGING
PAYTM_MERCHANT_ID=...
PAYTM_MERCHANT_KEY=...
PAYTM_WEBSITE_NAME=WEBSTAGING
```

Paytm merchant keys are 16 characters. For a production merchant, use `PAYTM_ENVIRONMENT=PRODUCTION`, the production MID/key and `PAYTM_WEBSITE_NAME=DEFAULT` unless the merchant dashboard gives a custom website name. Production Paytm checkout requires an HTTPS `APP_PUBLIC_BASE_URL`. Leaving `PAYTM_WEBSITE_NAME` blank selects the environment's default.

The environment fixes both API hosts and the merchant CheckoutJS host. The callback URL is built from the configured public backend URL. Client input cannot choose provider endpoints or payment amounts. The VM Compose file passes the new variables through to the backend.

## API contracts

`GET /api/v1/payments/providers` lists gateway configuration state. It does not establish merchant activation or bank settlement status.

`POST /api/v1/orders` retains its existing cart/address contract. It accepts an optional `paymentProvider` of `RAZORPAY` or `PAYTM`; absence means Razorpay. The server calculates the payable amount from catalog prices, coupon and delivery settings.

The existing response fields stay available. Added fields are `paymentProvider`, `paymentStatus`, and `paytm`. A configured Paytm response includes:

```json
{
  "orderCode": "LBI-2026-EXAMPLE",
  "paymentProvider": "PAYTM",
  "paymentStatus": "PENDING",
  "paymentConfigured": true,
  "amountPaise": 10000,
  "currency": "INR",
  "paytm": {
    "merchantId": "MERCHANT_MID",
    "orderId": "LBI-2026-EXAMPLE",
    "txnToken": "short-lived-provider-token",
    "amount": "100.00",
    "scriptUrl": "https://securestage.paytmpayments.com/merchantpgpui/checkoutjs/merchants/MERCHANT_MID.js"
  }
}
```

The token is returned to the requesting checkout and is not stored in the database or payment audit. Treat checkout responses as private, short-lived data. A Paytm request while the gateway is disabled returns HTTP 503 without creating an order. The legacy unconfigured Razorpay behavior of recording a pending order is preserved.

`POST /api/v1/payments/verify` retains the existing Razorpay request: `razorpayOrderId`, `razorpayPaymentId`, `razorpaySignature`.

`POST /api/v1/payments/paytm/verify` takes `orderCode` and the order's email or phone as `contact`. It queries Paytm and compares the signed result with the stored merchant, provider order reference, exact amount and INR currency. HTTP 200 with `verified: true` means the recorded order is paid; an unconfirmed result returns HTTP 409. `PAID` is never downgraded by a later failure, and `REFUNDED` is never changed back to paid.

Paytm callbacks and dashboard webhooks use form-encoded POSTs to:

- `/api/v1/payments/paytm/callback`
- `/api/v1/payments/paytm/webhook`

Both require a valid `CHECKSUMHASH` and merchant ID. Repeated fields are rejected. A valid notification is independently checked using the transaction-status API before any payment state changes. Configure the webhook URL in the Paytm merchant dashboard; callback delivery alone depends on the buyer's browser. HTTP 200 acknowledges a verified notification, including a transaction that remains pending.

Razorpay continues using `/api/v1/payments/webhook`, with the configured webhook secret and captured/failed payment events.

## Browser module

The module is served at `/api/v1/payments/checkout.js`, so it works with the existing Azure `/api` proxy route. Call it in the browser from a buyer's Pay action after obtaining the order response:

```javascript
import { openCheckout } from "/api/v1/payments/checkout.js";

// order is the backend's CreateOrderResponse; contact is from the checkout form.
const verified = await openCheckout(order, {
  contact: checkoutEmail,
  // For a separate frontend host, set the configured backend origin here.
  apiBaseUrl: window.location.origin,
});
// Show confirmation only after this resolves. Handle rejection as unconfirmed.
confirmation.textContent = `Payment verified for ${verified.orderCode}`;
```

It loads the gateway's hosted checkout script, opens the SDK modal and calls the matching backend verification endpoint. Paytm's merchant script URL is restricted to the expected HTTPS hosts and MID path. SDK success events alone never resolve the checkout as paid. Only one modal may be opened at a time.

Keep one unpredictable idempotency key for an HTTP retry of the same checkout attempt. Reusing it for a different provider or customer is rejected. A paid, refunded, cancelled or rejected order never returns an active checkout. For a Paytm session expiry or failed attempt, check the stored order/payment status before starting a fresh attempt with a new idempotency key; automatic payment retries are not implemented. Delayed confirmations should be handled through the webhook and status endpoint rather than repeated charges.

## Persistence and deployment

Flyway V6 adds provider-neutral order/payment references and backfills existing Razorpay references. Razorpay's original columns remain for compatibility. New Paytm audits store the verified reference, amount and state without callback checksums, checkout tokens or customer contact data.

This update uses the current commerce PostgreSQL instance and adds no monthly infrastructure service. The separate payment-database migration directory and scalability branch remain future work; this SDK update does not activate a second database or cross-database writes. No real card data is collected or stored by the application.

Before activation, run a merchant sandbox checkout for each enabled gateway, including a lost browser callback and a duplicate webhook. Test credentials were not available during implementation, so automated tests use mocked provider I/O and the real checksum/HMAC libraries. No live payment, refund or Azure rollout was performed. Refund execution, settlement reconciliation, payment-attempt history and a background status poller are outside this preparation.

## Checks

```powershell
mvn -B test package
node --test tools/payment-sdk.test.mjs
```

Java tests cover SDK request amounts, response signatures and mismatches, callback checksums, provider access, duplicate confirmation, coupon usage and paid/refunded state protection. Browser-module contract tests require server confirmation even when the SDK reports success. The existing admin integration tests continue to render the updated payment views.
