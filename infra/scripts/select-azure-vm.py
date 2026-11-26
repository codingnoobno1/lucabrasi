#!/usr/bin/env python3
"""
Luca Brasi — Dynamic Azure VM Availability, Quota & Cost-Selection Engine.

Strictly READ-ONLY against Azure CLI and the official Azure Retail Prices API.
Discovers available SKUs across preferred Indian regions (centralindia, southindia, westindia),
checks subscription/regional/zone restrictions and vCPU quotas, fetches paginated Linux PAYG
INR prices (730 hrs/mo), computes full-stack monthly & annual cost including 18% GST, ranks
candidates against mandatory production constraints (>=2 vCPU, >=4 GiB RAM, non-Spot, <= INR 3,500),
and writes machine-readable reports into reports/.
"""

from __future__ import annotations

import argparse
import gzip
import json
import os
import shutil
import subprocess
import sys
import time
import urllib.parse
import urllib.request
from datetime import datetime, timezone
from pathlib import Path
from typing import Any

PREFERRED_REGIONS = ["centralindia", "southindia", "westindia"]

CANDIDATE_SKUS = [
    "Standard_B2als_v2",
    "Standard_B2ls_v2",
    "Standard_B2s",
    "Standard_B2pls_v2",
    "Standard_B2as_v2",
    "Standard_B2s_v2",
    "Standard_B2ms",
    "Standard_F2s_v2",
    "Standard_D2as_v5",
    "Standard_D2s_v5",
    # Extra ultra-budget reference SKUs (reported as fallback/non-compliant if < 4 GiB)
    "Standard_B1ms",
    "Standard_B2ats_v2",
    "Standard_B2pts_v2",
]

HOURS_PER_MONTH = 730
GST_RATE = 0.18
MIN_VCPU = 2
MIN_RAM_GB = 4.0
DEFAULT_BUDGET_INR = 3500.0
PREFERRED_BUDGET_LOW_INR = 2500.0
PREFERRED_BUDGET_HIGH_INR = 3200.0


def _az_env() -> dict[str, str]:
    env = dict(os.environ)
    env["AZURE_CORE_ENABLE_BROKER_ON_WINDOWS"] = "false"
    env["AZURE_CORE_LOGIN_EXPERIENCE_V2"] = "off"
    env["AZURE_CORE_COLLECT_TELEMETRY"] = "no"
    return env


def run_az_json(args: list[str], timeout: int = 90) -> tuple[bool, Any, str]:
    az_bin = shutil.which("az")
    if not az_bin:
        return False, None, "Azure CLI ('az') not found on PATH."
    try:
        proc = subprocess.run(
            [az_bin, *args, "--output", "json"],
            capture_output=True,
            text=True,
            encoding="utf-8",
            errors="replace",
            timeout=timeout,
            env=_az_env(),
        )
        if proc.returncode != 0:
            return False, None, (proc.stderr or proc.stdout).strip()
        return True, json.loads(proc.stdout or "null"), ""
    except Exception as exc:
        return False, None, str(exc)


def fetch_retail_prices(odata_filter: str, currency: str = "INR", max_pages: int = 10) -> list[dict[str, Any]]:
    base_url = (
        f"https://prices.azure.com/api/retail/prices?currencyCode={currency}"
        f"&$filter={urllib.parse.quote(odata_filter, safe='')}"
    )
    items: list[dict[str, Any]] = []
    next_url: str | None = base_url
    pages = 0
    while next_url and pages < max_pages:
        last_err: Exception | None = None
        payload: dict[str, Any] = {}
        for attempt in range(4):
            try:
                req = urllib.request.Request(
                    next_url,
                    headers={"User-Agent": "LucaBrasi-AzureSelector/1.0", "Connection": "close"},
                )
                with urllib.request.urlopen(req, timeout=30) as resp:
                    payload = json.loads(resp.read().decode("utf-8"))
                last_err = None
                break
            except Exception as exc:
                last_err = exc
                time.sleep(1.5 * (attempt + 1))
        if last_err is not None:
            raise last_err
        items.extend(payload.get("Items", []))
        next_url = payload.get("NextPageLink")
        pages += 1
    return items


def fetch_region_infra_prices(region: str) -> dict[str, Any]:
    """Fetch live INR pricing for Public IP, Standard SSD/HDD disks, and Blob Storage in a region."""
    pip_items = fetch_retail_prices(
        f"armRegionName eq '{region}' and serviceName eq 'Virtual Network' and contains(meterName,'Standard IPv4 Static Public IP')"
    )
    pip_hr = next((float(i["unitPrice"]) for i in pip_items if i.get("unitOfMeasure") == "1 Hour"), None)

    disk_items = fetch_retail_prices(
        f"armRegionName eq '{region}' and serviceName eq 'Storage' and "
        "(meterName eq 'E4 LRS Disk' or meterName eq 'E6 LRS Disk' or meterName eq 'S4 LRS Disk' or meterName eq 'S6 LRS Disk')"
    )
    disks: dict[str, float] = {}
    for d in disk_items:
        m = str(d.get("meterName", ""))
        if d.get("unitOfMeasure") == "1/Month" and m not in disks:
            disks[m] = float(d["unitPrice"])

    blob_items = fetch_retail_prices(
        f"armRegionName eq '{region}' and serviceName eq 'Storage' and productName eq 'Blob Storage' and meterName eq 'Hot LRS Data Stored'"
    )
    blob_hot_gb = next((float(i["unitPrice"]) for i in blob_items if float(i.get("tierMinimumUnits", 0)) == 0.0), None)

    blob_ops_items = fetch_retail_prices(
        f"armRegionName eq '{region}' and serviceName eq 'Storage' and productName eq 'Blob Storage' and (meterName eq 'Hot LRS Write Operations' or meterName eq 'Hot Read Operations')"
    )
    blob_write_10k = next(
        (float(i["unitPrice"]) for i in blob_ops_items if i.get("meterName") == "Hot LRS Write Operations"),
        None,
    )
    blob_read_10k = next(
        (float(i["unitPrice"]) for i in blob_ops_items if i.get("meterName") == "Hot Read Operations"),
        None,
    )

    bw_items = fetch_retail_prices(
        f"armRegionName eq '{region}' and serviceName eq 'Bandwidth' and contains(meterName,'Data Transfer Out')"
    )
    egress_gb = next(
        (float(i["unitPrice"]) for i in bw_items if float(i.get("tierMinimumUnits", 0)) > 0 and float(i.get("unitPrice", 0)) > 0),
        None,
    )

    return {
        "region": region,
        "public_ip_hourly_inr": pip_hr,
        "public_ip_monthly_inr": round(pip_hr * HOURS_PER_MONTH, 2) if pip_hr is not None else None,
        "disk_e4_32gb_ssd_monthly_inr": round(disks["E4 LRS Disk"], 2) if "E4 LRS Disk" in disks else None,
        "disk_e6_64gb_ssd_monthly_inr": round(disks["E6 LRS Disk"], 2) if "E6 LRS Disk" in disks else None,
        "disk_s4_32gb_hdd_monthly_inr": round(disks["S4 LRS Disk"], 2) if "S4 LRS Disk" in disks else None,
        "disk_s6_64gb_hdd_monthly_inr": round(disks["S6 LRS Disk"], 2) if "S6 LRS Disk" in disks else None,
        "blob_hot_lrs_per_gb_inr": round(blob_hot_gb, 4) if blob_hot_gb is not None else None,
        "blob_write_per_10k_inr": round(blob_write_10k, 4) if blob_write_10k is not None else None,
        "blob_read_per_10k_inr": round(blob_read_10k, 4) if blob_read_10k is not None else None,
        "bandwidth_egress_per_gb_after_100gb_free_inr": round(egress_gb, 4) if egress_gb is not None else None,
    }


def fetch_vm_linux_prices(region: str, sku_names: list[str]) -> dict[str, dict[str, Any]]:
    """Fetch pure Linux Consumption hourly INR prices for a list of VM SKUs in one region."""
    or_clause = " or ".join(f"armSkuName eq '{s}'" for s in sku_names)
    odata = (
        f"armRegionName eq '{region}' and serviceName eq 'Virtual Machines' "
        f"and priceType eq 'Consumption' and ({or_clause})"
    )
    raw = fetch_retail_prices(odata)
    result: dict[str, dict[str, Any]] = {}
    for item in raw:
        arm_sku = str(item.get("armSkuName", ""))
        sku_name = str(item.get("skuName", ""))
        prod_name = str(item.get("productName", ""))
        meter_name = str(item.get("meterName", ""))
        uom = str(item.get("unitOfMeasure", ""))
        if uom != "1 Hour":
            continue
        if any(bad in prod_name.lower() for bad in ("windows", "cloud services", "dedicated host", "rhel", "sles", "ubuntu pro", "sql")):
            continue
        if any(bad in sku_name.lower() or bad in meter_name.lower() for bad in ("spot", "low priority")):
            continue
        price = float(item["unitPrice"])
        # Keep the lowest pure Linux base compute meter for that SKU (excludes add-on OS licenses)
        if arm_sku not in result or price < result[arm_sku]["hourly_inr"]:
            result[arm_sku] = {
                "hourly_inr": round(price, 4),
                "monthly_730h_inr": round(price * HOURS_PER_MONTH, 2),
                "product_name": prod_name,
                "meter_name": meter_name,
                "currency": item.get("currencyCode", "INR"),
            }
    return result


def get_arm_token() -> str | None:
    ok, data, _ = run_az_json(["account", "get-access-token", "--resource", "https://management.azure.com/"], timeout=30)
    if ok and isinstance(data, dict):
        return data.get("accessToken")
    return None


def arm_get_json(url: str, token: str, timeout: int = 45) -> dict[str, Any] | None:
    req = urllib.request.Request(
        url,
        headers={
            "Authorization": f"Bearer {token}",
            "Accept": "application/json",
            "Accept-Encoding": "gzip",
            "User-Agent": "LucaBrasi-AzureSelector/1.0",
        },
    )
    with urllib.request.urlopen(req, timeout=timeout) as resp:
        raw = resp.read()
        if resp.headers.get("Content-Encoding", "").lower() == "gzip":
            raw = gzip.decompress(raw)
        return json.loads(raw.decode("utf-8"))


def get_region_quotas(region: str, subscription_id: str | None = None, arm_token: str | None = None) -> dict[str, dict[str, int]]:
    rows: list[dict[str, Any]] = []
    if subscription_id and arm_token:
        try:
            url = (
                f"https://management.azure.com/subscriptions/{subscription_id}"
                f"/providers/Microsoft.Compute/locations/{region}/usages?api-version=2024-03-01"
            )
            payload = arm_get_json(url, arm_token, timeout=30)
            if isinstance(payload, dict) and isinstance(payload.get("value"), list):
                rows = payload["value"]
        except Exception:
            rows = []
    if not rows:
        ok, data, _ = run_az_json(["vm", "list-usage", "--location", region])
        if ok and isinstance(data, list):
            rows = data
    out: dict[str, dict[str, int]] = {}
    for row in rows:
        name_val = str((row.get("name") or {}).get("value", ""))
        out[name_val.lower()] = {
            "localized": str((row.get("name") or {}).get("localizedValue", name_val)),
            "used": int(row.get("currentValue", 0)),
            "limit": int(row.get("limit", 0)),
            "available": max(0, int(row.get("limit", 0)) - int(row.get("currentValue", 0))),
        }
    return out


def get_region_skus(
    region: str,
    target_skus: set[str],
    subscription_id: str | None = None,
    arm_token: str | None = None,
) -> dict[str, dict[str, Any]]:
    """Query Azure Compute ResourceSkus via fast gzipped direct ARM REST (with pagination)."""
    raw_list: list[dict[str, Any]] = []
    if subscription_id and arm_token:
        try:
            next_url: str | None = (
                f"https://management.azure.com/subscriptions/{subscription_id}"
                f"/providers/Microsoft.Compute/skus?api-version=2021-07-01&$filter=location%20eq%20'{region}'"
            )
            pages = 0
            while next_url and pages < 20:
                payload = arm_get_json(next_url, arm_token, timeout=45)
                if not isinstance(payload, dict):
                    break
                for item in payload.get("value") or []:
                    if item.get("resourceType") == "virtualMachines" and item.get("name") in target_skus:
                        raw_list.append(item)
                next_url = payload.get("nextLink")
                pages += 1
        except Exception as exc:
            print(f"[warn] direct ARM SKU query failed for {region}: {exc}", file=sys.stderr, flush=True)

    if not raw_list:
        ok, data, _ = run_az_json(
            ["vm", "list-skus", "--location", region, "--resource-type", "virtualMachines", "--all"],
            timeout=120,
        )
        if ok and isinstance(data, list):
            raw_list = data

    found: dict[str, dict[str, Any]] = {}
    for sku in raw_list:
        name = str(sku.get("name", ""))
        if name not in target_skus:
            continue
        caps = {c["name"]: c["value"] for c in (sku.get("capabilities") or []) if "name" in c}
        restrictions = sku.get("restrictions") or []
        location_restricted = any(r.get("type") == "Location" for r in restrictions)
        loc_info = (sku.get("locationInfo") or [{}])[0]
        all_zones = list(loc_info.get("zones") or [])
        restricted_zones: set[str] = set()
        for r in restrictions:
            if r.get("type") == "Zone":
                ri = r.get("restrictionInfo") or {}
                for z in ri.get("zones") or []:
                    restricted_zones.add(str(z))
        available_zones = [z for z in all_zones if str(z) not in restricted_zones]
        found[name] = {
            "name": name,
            "family": str(sku.get("family", "")),
            "vcpus": int(float(caps.get("vCPUs", 0))),
            "memory_gb": float(caps.get("MemoryGB", 0)),
            "architecture": str(caps.get("CpuArchitectureType", "x64")),
            "premium_io": str(caps.get("PremiumIO", "False")).lower() == "true",
            "hyperv_generations": str(caps.get("HyperVGenerations", "")),
            "all_zones": all_zones,
            "available_zones": available_zones,
            "location_restricted": location_restricted,
            "restrictions": [
                {
                    "type": r.get("type"),
                    "reason": r.get("reasonCode"),
                    "zones": (r.get("restrictionInfo") or {}).get("zones", []),
                }
                for r in restrictions
            ],
        }
    return found


def build_cost_breakdown(
    vm_monthly_inr: float,
    infra: dict[str, Any],
    os_disk_gb: int = 32,
    data_disk_gb: int = 32,
    blob_media_gb: float = 15.0,
    blob_backup_gb: float = 5.0,
) -> dict[str, Any]:
    os_disk_inr = (
        infra["disk_e6_64gb_ssd_monthly_inr"] if os_disk_gb >= 64 else infra["disk_e4_32gb_ssd_monthly_inr"]
    )
    data_disk_inr = 0.0
    if data_disk_gb > 0:
        data_disk_inr = (
            infra["disk_e6_64gb_ssd_monthly_inr"] if data_disk_gb >= 64 else infra["disk_e4_32gb_ssd_monthly_inr"]
        )
    pip_inr = infra["public_ip_monthly_inr"]
    blob_gb_rate = infra["blob_hot_lrs_per_gb_inr"]
    blob_storage_inr = round((blob_media_gb + blob_backup_gb) * blob_gb_rate, 2) if blob_gb_rate is not None else None
    # Conservative monthly estimate for ~50k writes + ~500k reads on Hot LRS Blob + ~250k Standard SSD disk txns
    blob_ops_inr = None
    if infra["blob_write_per_10k_inr"] is not None and infra["blob_read_per_10k_inr"] is not None:
        blob_ops_inr = round(5 * infra["blob_write_per_10k_inr"] + 50 * infra["blob_read_per_10k_inr"], 2)
    disk_txn_est_inr = 25.0  # Standard SSD transaction overhead estimate (~INR 20-30/mo for small storefront)
    # First 100 GB/month internet egress from Azure is free; Cloudflare CDN absorbs static/image traffic
    egress_est_inr = 0.0

    unknown_items: list[str] = []
    if os_disk_inr is None:
        unknown_items.append("os_disk_inr")
    if pip_inr is None:
        unknown_items.append("public_ip_inr")
    if blob_storage_inr is None:
        unknown_items.append("blob_storage_inr")
    if blob_ops_inr is None:
        unknown_items.append("blob_ops_inr")

    subtotal = round(
        vm_monthly_inr
        + (os_disk_inr or 0.0)
        + (data_disk_inr or 0.0)
        + (pip_inr or 0.0)
        + (blob_storage_inr or 0.0)
        + (blob_ops_inr or 0.0)
        + disk_txn_est_inr
        + egress_est_inr,
        2,
    )
    gst_inr = round(subtotal * GST_RATE, 2)
    total_monthly_inr = round(subtotal + gst_inr, 2)
    return {
        "os_disk_gb": os_disk_gb,
        "data_disk_gb": data_disk_gb,
        "vm_compute_730h_inr": round(vm_monthly_inr, 2),
        "os_disk_ssd_inr": os_disk_inr,
        "data_disk_ssd_inr": data_disk_inr,
        "disk_transactions_est_inr": disk_txn_est_inr,
        "public_ip_static_inr": pip_inr,
        "blob_storage_20gb_hot_lrs_inr": blob_storage_inr,
        "blob_operations_est_inr": blob_ops_inr,
        "outbound_bandwidth_est_inr": egress_est_inr,
        "monitoring_inr": 0.0,
        "subtotal_before_gst_inr": subtotal,
        "estimated_gst_18pct_inr": gst_inr,
        "total_monthly_inr": total_monthly_inr,
        "total_annual_inr": round(total_monthly_inr * 12, 2),
        "unknown_cost_items": unknown_items,
    }


def main() -> int:
    parser = argparse.ArgumentParser(description="Dynamic Azure VM Discovery & Cost Selector for Luca Brasi")
    parser.add_argument("--budget-inr", type=float, default=DEFAULT_BUDGET_INR)
    parser.add_argument("--regions", nargs="+", default=PREFERRED_REGIONS)
    parser.add_argument("--reports-dir", default="reports")
    args = parser.parse_args()

    now_iso = datetime.now(timezone.utc).isoformat()
    acct_ok, account, acct_err = run_az_json(["account", "show"])
    subs_ok, subscriptions, _ = run_az_json(["account", "list"])
    locs_ok, locations, _ = run_az_json(["account", "list-locations"])
    arm_token = get_arm_token() if acct_ok else None
    sub_id = (account or {}).get("id") if isinstance(account, dict) else None

    indian_locations = [
        {"name": loc["name"], "display_name": loc.get("displayName")}
        for loc in (locations or [])
        if "india" in str(loc.get("name", "")).lower()
    ]

    all_candidates: list[dict[str, Any]] = []
    region_summaries: dict[str, Any] = {}
    target_set = set(CANDIDATE_SKUS)

    for reg_idx, region in enumerate(args.regions):
        print(f"[discovery] querying {region}...", file=sys.stderr, flush=True)
        infra = fetch_region_infra_prices(region)
        prices = fetch_vm_linux_prices(region, CANDIDATE_SKUS)
        skus = get_region_skus(region, target_set, sub_id, arm_token) if acct_ok else {}
        quotas = get_region_quotas(region, sub_id, arm_token) if acct_ok else {}
        total_cores_q = quotas.get("cores", {"used": 0, "limit": 0, "available": 0})
        print(
            f"[discovery] {region}: {len(skus)} SKUs, {len(prices)} prices, total regional vCPU avail={total_cores_q.get('available')}",
            file=sys.stderr,
            flush=True,
        )

        region_summaries[region] = {
            "infra_prices_inr": infra,
            "total_regional_vcpu_quota": total_cores_q,
            "discovered_skus_count": len(skus),
        }

        for sku_name in CANDIDATE_SKUS:
            meta = skus.get(sku_name)
            price = prices.get(sku_name)
            reasons_rejected: list[str] = []

            if not meta:
                reasons_rejected.append("SKU metadata not returned for region")
                vcpus, mem_gb, arch, family = 0, 0.0, "unknown", ""
                avail_zones: list[str] = []
                loc_restricted = True
            else:
                vcpus = meta["vcpus"]
                mem_gb = meta["memory_gb"]
                arch = meta["architecture"]
                family = meta["family"]
                avail_zones = meta["available_zones"]
                loc_restricted = meta["location_restricted"]

            if vcpus < MIN_VCPU:
                reasons_rejected.append(f"Below minimum vCPU requirement ({vcpus} < {MIN_VCPU})")
            if mem_gb < MIN_RAM_GB:
                reasons_rejected.append(f"Below minimum RAM requirement ({mem_gb} GiB < {MIN_RAM_GB} GiB)")
            if loc_restricted:
                reasons_rejected.append("Restricted at Location level in subscription")
            elif meta and meta["all_zones"] and not avail_zones:
                reasons_rejected.append("All availability zones restricted in subscription")

            fam_q = quotas.get(family.lower()) if family else None
            fam_avail = fam_q["available"] if fam_q else None
            if fam_q is not None and fam_avail < vcpus:
                reasons_rejected.append(f"Insufficient family quota ({family}: {fam_avail} available < {vcpus} needed)")
            if total_cores_q.get("limit", 0) > 0 and total_cores_q.get("available", 0) < vcpus:
                reasons_rejected.append(f"Insufficient regional vCPU quota ({total_cores_q['available']} < {vcpus})")

            if not price:
                reasons_rejected.append("No Linux PAYG hourly retail price found")
                cost_64_single = None
                cost_32_plus_32 = None
            else:
                # Option 1: 64 GiB single Standard SSD OS disk; Option 2: 32 GiB OS + 32 GiB persistent Postgres data disk
                cost_64_single = build_cost_breakdown(price["monthly_730h_inr"], infra, os_disk_gb=64, data_disk_gb=0)
                cost_32_plus_32 = build_cost_breakdown(price["monthly_730h_inr"], infra, os_disk_gb=32, data_disk_gb=32)

            monthly_with_gst = cost_32_plus_32["total_monthly_inr"] if cost_32_plus_32 else None
            within_budget = monthly_with_gst is not None and monthly_with_gst <= args.budget_inr
            if monthly_with_gst is not None and not within_budget:
                reasons_rejected.append(
                    f"Exceeds INR {args.budget_inr:,.0f}/mo cap including 18% GST (est. INR {monthly_with_gst:,.2f}/mo)"
                )

            eligible = len(reasons_rejected) == 0
            # Rank: eligible first, preferred band (<= INR 3,200) x64 parity preferred for native CI/CD & Docker parity,
            # then lowest cost, centralindia preference, B2als_v2 preference
            in_preferred_band = monthly_with_gst is not None and monthly_with_gst <= PREFERRED_BUDGET_HIGH_INR
            pref_bonus = 0 if sku_name == "Standard_B2als_v2" else 1
            arch_penalty = 0 if arch.lower() == "x64" else 1

            all_candidates.append({
                "region": region,
                "region_priority": reg_idx + 1,
                "sku": sku_name,
                "family": family,
                "vcpus": vcpus,
                "memory_gb": mem_gb,
                "architecture": arch,
                "available_zones": avail_zones,
                "family_quota": fam_q,
                "hourly_linux_inr": price["hourly_inr"] if price else None,
                "monthly_vm_730h_inr": price["monthly_730h_inr"] if price else None,
                "cost_32gb_os_plus_32gb_data_disk": cost_32_plus_32,
                "cost_64gb_single_os_disk": cost_64_single,
                "meets_min_specs": vcpus >= MIN_VCPU and mem_gb >= MIN_RAM_GB,
                "within_budget": within_budget,
                "eligible": eligible,
                "rejection_reasons": reasons_rejected,
                "_sort_key": (
                    0 if eligible else 1,
                    0 if (vcpus >= MIN_VCPU and mem_gb >= MIN_RAM_GB) else 1,
                    0 if in_preferred_band else 1,
                    arch_penalty if in_preferred_band else 0,
                    monthly_with_gst if monthly_with_gst is not None else 999999.0,
                    reg_idx,
                    pref_bonus,
                ),
            })

    all_candidates.sort(key=lambda c: c["_sort_key"])
    for c in all_candidates:
        c.pop("_sort_key", None)

    eligible_list = [c for c in all_candidates if c["eligible"]]
    selected = eligible_list[0] if eligible_list else None
    cheapest_4gb_any_budget = next(
        (c for c in all_candidates if c["meets_min_specs"] and c["monthly_vm_730h_inr"] is not None and not any("Restricted" in r or "quota" in r.lower() for r in c["rejection_reasons"])),
        None,
    )

    reports_path = Path(args.reports_dir)
    reports_path.mkdir(parents=True, exist_ok=True)

    candidates_report = {
        "generated_at_utc": now_iso,
        "mode": "read-only-discovery",
        "authenticated": acct_ok,
        "auth_error": acct_err if not acct_ok else None,
        "active_subscription": {
            "id": account.get("id"),
            "name": account.get("name"),
            "tenant_id": account.get("tenantId"),
            "user": (account.get("user") or {}).get("name"),
            "state": account.get("state"),
        } if acct_ok and isinstance(account, dict) else None,
        "subscriptions_count": len(subscriptions) if subs_ok and isinstance(subscriptions, list) else 0,
        "indian_regions_available": indian_locations,
        "budget_policy": {
            "preferred_inr_min": PREFERRED_BUDGET_LOW_INR,
            "preferred_inr_max": PREFERRED_BUDGET_HIGH_INR,
            "max_without_approval_inr": args.budget_inr,
            "gst_rate": GST_RATE,
            "hours_per_month": HOURS_PER_MONTH,
            "min_vcpu": MIN_VCPU,
            "min_ram_gb": MIN_RAM_GB,
            "spot_allowed": False,
        },
        "regions": region_summaries,
        "candidates": all_candidates,
    }
    (reports_path / "azure-vm-candidates.json").write_text(json.dumps(candidates_report, indent=2) + "\n", encoding="utf-8")

    chosen = selected or cheapest_4gb_any_budget
    cost_report = {
        "generated_at_utc": now_iso,
        "budget_cap_inr_incl_gst": args.budget_inr,
        "budget_status": "WITHIN_BUDGET" if selected else "EXCEEDS_BUDGET_OR_NO_ELIGIBLE_4GB_SKU",
        "selected_sku": chosen["sku"] if chosen else None,
        "selected_region": chosen["region"] if chosen else None,
        "selected_architecture": chosen["architecture"] if chosen else None,
        "recommended_disk_layout": "32 GiB Standard SSD OS + 32 GiB Standard SSD Persistent Data Disk (/var/lib/lucabrasi)",
        "primary_estimate": chosen["cost_32gb_os_plus_32gb_data_disk"] if chosen else None,
        "single_64gb_disk_comparison": chosen["cost_64gb_single_os_disk"] if chosen else None,
        "regional_fallbacks": [
            {
                "region": c["region"],
                "sku": c["sku"],
                "architecture": c["architecture"],
                "vcpus": c["vcpus"],
                "memory_gb": c["memory_gb"],
                "total_monthly_inr": (c["cost_32gb_os_plus_32gb_data_disk"] or {}).get("total_monthly_inr"),
                "eligible": c["eligible"],
            }
            for c in all_candidates
            if c["meets_min_specs"] and c["monthly_vm_730h_inr"] is not None
        ][:12],
    }
    (reports_path / "azure-cost-estimate.json").write_text(json.dumps(cost_report, indent=2) + "\n", encoding="utf-8")

    selected_infra = {
        "generated_at_utc": now_iso,
        "status": "READY_FOR_DEPLOYMENT_APPROVAL" if selected else "REQUIRES_BUDGET_OR_QUOTA_REVIEW",
        "provisioned": False,
        "subscription_id": (account or {}).get("id") if isinstance(account, dict) else None,
        "subscription_name": (account or {}).get("name") if isinstance(account, dict) else None,
        "region": chosen["region"] if chosen else "centralindia",
        "vm_size": chosen["sku"] if chosen else "Standard_B2als_v2",
        "vm_architecture": chosen["architecture"] if chosen else "x64",
        "vcpus": chosen["vcpus"] if chosen else 2,
        "memory_gb": chosen["memory_gb"] if chosen else 4,
        "available_zones": chosen["available_zones"] if chosen else [],
        "os_disk_size_gb": 32,
        "data_disk_size_gb": 32,
        "monthly_total_inr_incl_gst": (chosen["cost_32gb_os_plus_32gb_data_disk"] or {}).get("total_monthly_inr") if chosen else None,
        "annual_total_inr_incl_gst": (chosen["cost_32gb_os_plus_32gb_data_disk"] or {}).get("total_annual_inr") if chosen else None,
        "within_approved_budget": bool(selected),
        "fallback_candidates": [
            {"region": c["region"], "sku": c["sku"], "architecture": c["architecture"], "total_monthly_inr": c["cost_32gb_os_plus_32gb_data_disk"]["total_monthly_inr"]}
            for c in eligible_list[1:5]
        ],
    }
    (reports_path / "selected-infrastructure.json").write_text(json.dumps(selected_infra, indent=2) + "\n", encoding="utf-8")

    print(json.dumps(selected_infra, indent=2))
    return 0


if __name__ == "__main__":
    sys.exit(main())
