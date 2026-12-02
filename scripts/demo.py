"""Upload synthetic CSV files and check all five reconciliation outcomes."""
import uuid
from pathlib import Path
from client import request

def upload(source, name):
    boundary = "portfolio-" + uuid.uuid4().hex
    content = (Path(__file__).resolve().parents[1] / "examples" / name).read_bytes()
    raw = ("--" + boundary + '\r\nContent-Disposition: form-data; name="file"; filename="' + name + '"\r\nContent-Type: text/csv\r\n\r\n').encode() + content + ("\r\n--" + boundary + "--\r\n").encode()
    return request("POST", "/api/imports/" + source, raw=raw, headers={
        "Content-Type": "multipart/form-data; boundary=" + boundary,
        "Idempotency-Key": "demo-" + uuid.uuid4().hex,
    })

internal = upload("INTERNAL", "internal.csv")
provider = upload("PROVIDER", "provider.csv")
run = request("POST", "/api/reconciliations", {"internalBatchId": internal["id"], "providerBatchId": provider["id"]})
results = request("GET", "/api/reconciliations/" + run["id"] + "/results")
assert {r["status"] for r in results} == {"MATCHED", "DUPLICATE", "AMOUNT_MISMATCH", "MISSING_INTERNAL", "MISSING_PROVIDER"}
for row in results:
    print(row["reference"], row["status"])
print("PASS: all five reconciliation outcomes")
