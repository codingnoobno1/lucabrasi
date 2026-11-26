#!/usr/bin/env python3
"""Generate detailed monthly & annual Azure INR cost table (including 18% GST) from azure-vm-candidates.json."""

from __future__ import annotations

import json
import sys
from pathlib import Path


def main() -> int:
    candidates_file = Path("reports/azure-vm-candidates.json")
    if not candidates_file.exists():
        print("Run infra/scripts/select-azure-vm.py first to populate reports/azure-vm-candidates.json", file=sys.stderr)
        return 1

    data = json.loads(candidates_file.read_text(encoding="utf-8"))
    print(f"Subscription : {data.get('active_subscription', {}).get('name')} ({data.get('active_subscription', {}).get('id')})")
    print(f"Budget Cap   : INR {data['budget_policy']['max_without_approval_inr']:,.0f}/mo (incl. 18% GST)\n")
    header = f"{'Region':<13} {'SKU':<19} {'Arch':<6} {'vCPU/RAM':<10} {'VM 730h':>9} {'Full Mo+GST':>12} {'Annual+GST':>12} {'Status'}"
    print(header)
    print("-" * len(header))
    for c in data["candidates"]:
        c32 = c.get("cost_32gb_os_plus_32gb_data_disk")
        vm_mo = f"₹{c['monthly_vm_730h_inr']:,.0f}" if c.get("monthly_vm_730h_inr") is not None else "N/A"
        tot_mo = f"₹{c32['total_monthly_inr']:,.0f}" if c32 else "N/A"
        tot_yr = f"₹{c32['total_annual_inr']:,.0f}" if c32 else "N/A"
        status = "ELIGIBLE" if c["eligible"] else "; ".join(c["rejection_reasons"])[:60]
        print(f"{c['region']:<13} {c['sku']:<19} {c['architecture']:<6} {c['vcpus']}c/{int(c['memory_gb'])}G{'':<4} {vm_mo:>9} {tot_mo:>12} {tot_yr:>12} {status}")
    return 0


if __name__ == "__main__":
    sys.exit(main())
