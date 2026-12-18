# Security Policy

## Supported versions

| Version | Status |
|---|---|
| 0.1.x alpha | Receives fixes on `main`; alpha builds are for testing and should not yet be trusted with irreplaceable documents without independent backups |

## Reporting a vulnerability

Please **do not open a public issue** for security vulnerabilities. Use GitHub's private vulnerability reporting:

<https://github.com/khiyarusa/pulp-pdf/security/advisories/new>

Include, when possible:

- Affected version/commit.
- Android version and device/ABI.
- A minimal synthetic or non-sensitive PDF that reproduces the issue.
- Impact assessment and steps to reproduce.

Do not attach personal, confidential, or copyrighted PDFs. We aim to acknowledge reports within 7 days and provide a remediation plan for confirmed high-severity issues.

## Security model in brief

- Every imported PDF is treated as untrusted input. Parsing happens in-process through PDFium and PDFBox-Android, which are memory-unsafe/Java parsers respectively; Pulp cannot guarantee immunity from parser vulnerabilities. Keep dependencies updated and prefer current Android security patches.
- No `INTERNET` permission, no WebView, no JavaScript execution from PDFs, no embedded file extraction/execution, no automatic external link launch.
- Passwords are requested with masked input, never stored/logged, and zeroed where APIs allow.
- Backup encryption uses PBKDF2-HMAC-SHA256 + AES-256-GCM with random salt/IV and authenticated headers (JCA providers). No custom cryptography is implemented.
- Annotation payloads, drafts, and backup entries are length-limited and checksum-verified before decoding.
- Storage Access Framework scopes access to files/folders you choose; Pulp requests no broad storage permissions.
- Cloud backup/device-transfer extraction is disabled in the manifest.

See [THREAT_MODEL.md](THREAT_MODEL.md) for assets, threats, mitigations, and residual risks.

## Dependency and release hygiene

- Dependencies are pinned in `gradle/libs.versions.toml`.
- CI does not publish release artifacts unless tests/lint/build pass.
- No keystore, password, token, or machine-specific configuration is committed.
- Release artifacts include SHA-256 checksums.
- If you find a leaked secret in the repository or release artifacts, report it privately immediately.
