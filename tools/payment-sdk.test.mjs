import assert from "node:assert/strict";
import { test, beforeEach } from "node:test";
import { openCheckout } from "../src/main/resources/static/payment-sdk/checkout.js";

const code = "LBI_TEST_1";
const order = {
  orderCode: code,
  paymentConfigured: true,
  paymentStatus: "PENDING",
  amountPaise: 10000,
  currency: "INR",
  paymentProvider: "PAYTM",
  paytm: {
    merchantId: "TESTMID123",
    orderId: code,
    txnToken: "test-token",
    amount: "100.00",
    scriptUrl:
      "https://securestage.paytmpayments.com/merchantpgpui/checkoutjs/merchants/TESTMID123.js",
  },
};
let request;
let paytmConfig;
let razorpayConfig;

beforeEach(() => {
  request = null;
  globalThis.window = {
    location: { origin: "https://store.example.test" },
    Paytm: {
      CheckoutJS: {
        init: async (config) => {
          paytmConfig = config;
        },
        invoke: () =>
          paytmConfig.handler.transactionStatus({ STATUS: "TXN_SUCCESS" }),
        close() {},
      },
    },
    Razorpay: class {
      constructor(config) {
        razorpayConfig = config;
      }
      on() {}
      open() {
        void razorpayConfig.handler({
          razorpay_payment_id: "pay_123",
          razorpay_signature: "untrusted-client-signature",
        });
      }
    },
  };
  globalThis.document = {
    createElement: () => ({}),
    head: { append: (script) => queueMicrotask(() => script.onload()) },
  };
  globalThis.fetch = async (url, options) => {
    request = { url, body: JSON.parse(options.body) };
    return {
      ok: true,
      json: async () => ({
        verified: true,
        orderCode: code,
        paymentStatus: "PAID",
      }),
    };
  };
});

test("a Paytm SDK success event requires backend verification", async () => {
  const result = await openCheckout(order, { contact: "buyer@example.test" });
  assert.equal(result.verified, true);
  assert.equal(
    request.url,
    "https://store.example.test/api/v1/payments/paytm/verify",
  );
  assert.deepEqual(request.body, {
    orderCode: code,
    contact: "buyer@example.test",
  });
  assert.equal(paytmConfig.merchant.redirect, false);
});

test("a forged SDK success with a pending backend response is rejected", async () => {
  globalThis.fetch = async () => ({
    ok: false,
    json: async () => ({
      verified: false,
      orderCode: code,
      paymentStatus: "PENDING",
    }),
  });
  await assert.rejects(
    openCheckout(order, { contact: "buyer@example.test" }),
    /not confirmed/,
  );
});

test("untrusted script hosts and client amount mismatches never open checkout", async () => {
  await assert.rejects(
    openCheckout(
      {
        ...order,
        paytm: {
          ...order.paytm,
          scriptUrl: "https://evil.example/checkout.js",
        },
      },
      { contact: "buyer@example.test" },
    ),
    /SDK address/,
  );
  await assert.rejects(
    openCheckout(
      { ...order, paytm: { ...order.paytm, amount: "99.99" } },
      { contact: "buyer@example.test" },
    ),
    /amount mismatch/,
  );
  assert.equal(request, null);
});

test("Razorpay checkout verifies against the stored server order ID", async () => {
  await openCheckout({
    ...order,
    paymentProvider: "RAZORPAY",
    keyId: "rzp_test_mock",
    razorpayOrderId: "order_123",
  });
  assert.equal(
    request.url,
    "https://store.example.test/api/v1/payments/verify",
  );
  assert.equal(request.body.razorpayOrderId, "order_123");
  assert.equal(request.body.razorpayPaymentId, "pay_123");
  assert.equal(razorpayConfig.amount, 10000);
});

test("a Razorpay callback cannot override rejected server verification", async () => {
  globalThis.fetch = async () => ({
    ok: false,
    json: async () => ({ verified: false, paymentStatus: "PENDING" }),
  });
  await assert.rejects(
    openCheckout({
      ...order,
      paymentProvider: "RAZORPAY",
      keyId: "rzp_test_mock",
      razorpayOrderId: "order_123",
    }),
    /not confirmed/,
  );
});

test("closed and already paid orders cannot open a new SDK session", async () => {
  await assert.rejects(
    openCheckout(
      { ...order, paymentStatus: "PAID" },
      { contact: "buyer@example.test" },
    ),
    /not ready/,
  );
  await assert.rejects(
    openCheckout({ ...order, paymentConfigured: false }),
    /not ready/,
  );
  assert.equal(request, null);
});
