# Pre-release workflow secrets

The pre-release workflow no longer uses a GitHub App to download signing files. Configure these repository Actions secrets under **Settings → Secrets and variables → Actions**:

- `SIGNING_KEYSTORE_BASE64`: the base64-encoded contents of `keystore.jks`. Generate the value with `base64 < keystore.jks | tr -d '\n'` and save the output directly as a secret; do not commit it.
- `SIGNING_STORE_PASSWORD`: the keystore password. The current build uses this value for both the keystore and key password.

The archive, Dokka, and locale workflows are unchanged and still use their existing GitHub App configuration. The archive and Dokka workflows access other repositories, so they need a credential with access to those repositories if migrated away from a GitHub App.
