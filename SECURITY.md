# Security policy

Security fixes target the latest stable Pocket release. Reports against
prerelease builds and older versions are welcome. Include the affected build
or commit, iOS version and PrintBench server version where relevant.

## Report privately

Please do not open a public issue or pull request for a suspected vulnerability.
Use **Security → Report a vulnerability** in this repository when available.
If private reporting is unavailable, email [support@owl-media.co.uk](mailto:support@owl-media.co.uk)
with the subject **PrintBench Pocket security report**. Start with a brief
description and request a private exchange before sending sensitive material.

Describe the impact, expected behaviour, minimum reproduction steps and
required token scopes. Use synthetic data. Omit tokens, signing material,
private URLs, model files and unredacted logs.

## Scope

Examples include credentials sent to an unexpected host, data left accessible
after disconnect, unintended disclosure through a Live Activity or a printer
action performed without confirmation. For a server vulnerability, follow the
[PrintBench security policy](https://github.com/PrintBench/printbench/security/policy).

If a token was exposed, revoke it in PrintBench Account settings. Disconnecting
Pocket removes the local copy. It does not revoke the server token.
