// Browser-only checkout adapter. Provider callbacks never decide whether an order is paid.
const scripts = new Map();
let checkoutOpen = false;

async function loadScript(url, ready) {
  if (!scripts.has(url)) {
    const pending = new Promise((resolve, reject) => {
      const script = document.createElement("script");
      const timer = setTimeout(
        () => reject(new Error("Payment SDK timed out loading.")),
        15000,
      );
      script.src = url;
      script.async = true;
      script.onload = () => {
        clearTimeout(timer);
        ready() ? resolve() : reject(new Error("Payment SDK is unavailable."));
      };
      script.onerror = () => {
        clearTimeout(timer);
        reject(new Error("Unable to load the payment SDK."));
      };
      document.head.append(script);
    });
    scripts.set(url, pending);
    pending.catch(() => scripts.delete(url));
  }
  return scripts.get(url);
}

async function verifiedResponse(apiBaseUrl, path, body, orderCode) {
  const response = await fetch(`${apiBaseUrl}${path}`, {
    method: "POST",
    headers: { "Content-Type": "application/json" },
    body: JSON.stringify(body),
    signal: AbortSignal.timeout(20000),
    cache: "no-store",
  });
  const result = await response.json();
  if (
    !response.ok ||
    result.verified !== true ||
    result.paymentStatus !== "PAID" ||
    result.orderCode !== orderCode
  ) {
    throw new Error(
      "Payment is not confirmed yet. Check the order status before trying another payment.",
    );
  }
  return result;
}

/** Call from a buyer's Pay action with the server's CreateOrderResponse. */
export async function openCheckout(
  order,
  { apiBaseUrl = "", contact = "", prefill = {} } = {},
) {
  if (typeof window === "undefined" || typeof document === "undefined")
    throw new Error("Checkout requires a browser.");
  if (checkoutOpen) throw new Error("A checkout is already open.");
  if (
    !order?.paymentConfigured ||
    order.paymentStatus === "PAID" ||
    order.currency !== "INR" ||
    !Number.isSafeInteger(order.amountPaise) ||
    order.amountPaise <= 0 ||
    !order.orderCode
  ) {
    throw new Error("This order is not ready for payment.");
  }
  const api = new URL(apiBaseUrl || window.location.origin);
  if (
    !["http:", "https:"].includes(api.protocol) ||
    api.username ||
    api.password ||
    api.search ||
    api.hash
  )
    throw new Error("Invalid API address.");
  const base = api.href.replace(/\/$/, "");
  checkoutOpen = true;
  try {
    if (order.paymentProvider === "RAZORPAY") {
      if (
        !order.keyId ||
        !/^order_[A-Za-z0-9]+$/.test(order.razorpayOrderId || "")
      )
        throw new Error("Invalid Razorpay order.");
      await loadScript(
        "https://checkout.razorpay.com/v1/checkout.js",
        () => typeof window.Razorpay === "function",
      );
      return await new Promise((resolve, reject) => {
        let verifying = false;
        const checkout = new window.Razorpay({
          key: order.keyId,
          order_id: order.razorpayOrderId,
          amount: order.amountPaise,
          currency: "INR",
          name: "Luca Brasi International",
          prefill,
          handler: async (result) => {
            if (verifying) return;
            verifying = true;
            try {
              resolve(
                await verifiedResponse(
                  base,
                  "/api/v1/payments/verify",
                  {
                    razorpayOrderId: order.razorpayOrderId,
                    razorpayPaymentId: result.razorpay_payment_id,
                    razorpaySignature: result.razorpay_signature,
                  },
                  order.orderCode,
                ),
              );
            } catch (error) {
              reject(error);
            }
          },
          modal: {
            ondismiss: () => {
              if (!verifying)
                reject(
                  new Error(
                    "Checkout closed. Check order status before retrying.",
                  ),
                );
            },
          },
        });
        checkout.on("payment.failed", () => {
          if (!verifying) reject(new Error("Payment was not completed."));
        });
        checkout.open();
      });
    }
    if (order.paymentProvider !== "PAYTM" || !contact.trim())
      throw new Error("Paytm verification requires the order contact.");
    const data = order.paytm;
    if (
      !data ||
      !/^[A-Za-z0-9]{1,64}$/.test(data.merchantId || "") ||
      !data.orderId ||
      !data.txnToken ||
      !/^\d+\.\d{2}$/.test(data.amount || "")
    )
      throw new Error("Invalid Paytm checkout.");
    const [rupees, paise] = data.amount.split(".");
    if (BigInt(rupees) * 100n + BigInt(paise) !== BigInt(order.amountPaise))
      throw new Error("Checkout amount mismatch.");
    const script = new URL(data.scriptUrl);
    if (
      script.protocol !== "https:" ||
      !["securestage.paytmpayments.com", "secure.paytmpayments.com"].includes(
        script.hostname,
      ) ||
      script.port ||
      script.username ||
      script.password ||
      script.search ||
      script.hash ||
      script.pathname !==
        `/merchantpgpui/checkoutjs/merchants/${data.merchantId}.js`
    )
      throw new Error("Invalid Paytm SDK address.");
    await loadScript(script.href, () => Boolean(window.Paytm?.CheckoutJS));
    return await new Promise((resolve, reject) => {
      let settled = false;
      let verifying = false;
      const finish = (error, result) => {
        if (settled) return;
        settled = true;
        window.Paytm.CheckoutJS.close?.();
        error ? reject(error) : resolve(result);
      };
      const verify = async () => {
        if (verifying || settled) return;
        verifying = true;
        try {
          finish(
            null,
            await verifiedResponse(
              base,
              "/api/v1/payments/paytm/verify",
              { orderCode: order.orderCode, contact },
              order.orderCode,
            ),
          );
        } catch (error) {
          finish(error);
        }
      };
      const config = {
        root: "",
        flow: "DEFAULT",
        merchant: { redirect: false },
        data: {
          orderId: data.orderId,
          token: data.txnToken,
          tokenType: "TXN_TOKEN",
          amount: data.amount,
        },
        handler: {
          transactionStatus: () => {
            void verify();
          },
          notifyMerchant: (event) => {
            if (event === "CHECK_ORDER_STATUS") void verify();
            else if (
              ["SESSION_EXPIRED", "APP_CLOSED"].includes(event) &&
              !verifying
            )
              finish(
                new Error(
                  "Checkout closed or expired. Check order status before retrying.",
                ),
              );
          },
        },
      };
      Promise.resolve(window.Paytm.CheckoutJS.init(config))
        .then(() => window.Paytm.CheckoutJS.invoke())
        .catch(finish);
    });
  } finally {
    checkoutOpen = false;
  }
}
