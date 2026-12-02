# Verification record

Verified locally on 2 December 2026 on Windows, using Java 21 / Maven 3.9.11 or Python 3.12 as applicable.

- `mvn verify`: **6 tests passed**, no skipped tests.
- Started the real application process(es), waited for HTTP health, and ran the repository's `scripts/demo.py`: **passed**.
- API documentation was fetched from the running service.
- YAML and JSON configuration files parsed successfully.

Live demo output:

```text
INV-001 MATCHED
INV-002 AMOUNT_MISMATCH
INV-003 MISSING_PROVIDER
INV-004 DUPLICATE
INV-005 MISSING_INTERNAL
PASS: all five reconciliation outcomes
```

Docker is unavailable in the local authoring environment. GitHub Actions is configured to build the container, start the Compose stack and run the same demo; its actual result appears on the repository's Actions page. Oracle runtime execution was not performed locally. AWS templates/workflows are supplied but have not been deployed to an AWS account. Do not describe those paths as deployed or Oracle-tested until you have run them.

## Hosted container verification

[GitHub Actions run 46980722825](https://github.com/Markellos-Dev/financial-reconciliation/actions/runs/46980722825) passed for application commit `ef291d960f836fadd6622e186b61cbd7dee96be9`. It ran the automated tests, built the Docker image, started the Compose stack and completed `scripts/demo.py`. This verifies the default demo database/container path, not Oracle or AWS execution.

All three OpenAPI specifications passed `openapi-spec-validator`. All three CloudFormation templates passed `cfn-lint` without errors. These are static checks, not cloud deployment evidence.
