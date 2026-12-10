# Purrsi in-app update server

The Cloudflare Worker in this directory serves ABI-specific release metadata and a universal compatibility package. The Android client requests
`/v1/latest?channel=stable&abi=<device-abi>`; the Worker returns only the matching APK URL, SHA-256 and
size. Requests from older app versions that do not send an ABI receive the universal bootstrap APK, allowing
existing installs to upgrade safely to the ABI-aware client. The client independently verifies the download, package, version code and signing certificate before
opening Android's installer.

## GitHub Actions configuration

Add these repository Actions secrets:

- `CF_TOKEN`: Cloudflare API token with permission to manage Workers scripts and Durable Objects for the account.
- `CF_ACCOUNT_ID`: the Cloudflare account that owns the Worker.
- `PURRSI_UPDATE_KEY`: a random publish bearer key of at least 32 characters. Use the same value for deploy and publish.

On a `v*` tag build, CI deploys `worker.js`, obtains the `workers.dev` URL, injects it into the release APK,
then publishes the signed universal bootstrap APK and both signed ABI-specific APKs to `/v1/publish`. No separate `PURRSI_UPDATE_URL` secret is needed when
the Cloudflare deployment secrets are configured.

All three Cloudflare secrets are required for a tagged release. CI refuses to publish the new client without
deploying the ABI-aware Worker first, so an older single-APK endpoint can never be baked into the release by
mistake. The Worker URL is discovered during deployment and injected into the APK automatically.

## Local deployment

```sh
CF_TOKEN=... CF_ACCOUNT_ID=... PURRSI_UPDATE_KEY=... python3 tools/update-server/deploy.py
```

The script stores the resulting URL and key in `~/.purrsi_update_server.json` with owner-only permissions.
Keep the publish key private. Do not commit that file or place credentials in source control.
