# Build workflow secrets

The workflows no longer use a GitHub App. Configure these repository Actions secrets under **Settings → Secrets and variables → Actions**:

- `SIGNING_KEYSTORE_BASE64`: the base64-encoded contents of `keystore.jks`. Generate the value with `base64 < keystore.jks | tr -d '\n'` and save the output directly as a secret; do not commit it.
- `SIGNING_STORE_PASSWORD`: the keystore password. The current build uses this value for both the keystore and key password.
- `ARCHIVE_REPOSITORY_TOKEN`: required by the archive workflow to push to the separate `recloudstream/cloudstream-archive` repository. Use a fine-grained personal access token limited to that repository with **Contents: Read and write** permission.
- `DOKKA_REPOSITORY_TOKEN`: required by the Dokka workflow to check out and update the separate `recloudstream/dokka` repository. Use a fine-grained personal access token limited to that repository with **Contents: Read and write** permission.

The repository's built-in `GITHUB_TOKEN` is used for the locale workflow, which only pushes changes to this repository. Existing build secrets such as `GRADLE_ENCRYPTION_KEY`, `SIMKL_CLIENT_ID`, and other API keys remain unchanged. Keep all tokens and signing material in Actions secrets; never commit them, and rotate tokens if exposed.
