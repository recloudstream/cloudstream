# Build workflow secrets

The pre-release and archive workflows no longer use a GitHub App. Configure these repository Actions secrets under **Settings → Secrets and variables → Actions**:

- `SIGNING_KEYSTORE_BASE64`: the base64-encoded contents of `keystore.jks`. Generate the value with `base64 < keystore.jks | tr -d '\n'` and save the output directly as a secret; do not commit it.
- `SIGNING_STORE_PASSWORD`: the keystore password. The current build uses this value for both the keystore and key password.

The archive workflow also needs `ARCHIVE_REPOSITORY_TOKEN` because the repository's built-in `GITHUB_TOKEN` cannot push to the separate `recloudstream/cloudstream-archive` repository. Use a fine-grained personal access token limited to that repository with **Contents: Read and write** permission. Keep the token in Actions secrets and rotate it if it is exposed.

Existing build secrets such as `GRADLE_ENCRYPTION_KEY`, `SIMKL_CLIENT_ID`, and other API keys remain unchanged.
