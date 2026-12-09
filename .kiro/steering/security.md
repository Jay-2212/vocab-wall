---
inclusion: always
---
# Security rules (non-negotiable)

- **Never** write a real token, API key, password, Cloudflare account ID or keystore into any file in this repo, any test, any log line, or any commit. Use placeholders like `<YOUR_VOCAB_WALL_TOKEN>`.
- The Worker reads the bearer token only from the Wrangler secret `MCP_TOKEN` (`env.MCP_TOKEN`). It is set with `wrangler secret put MCP_TOKEN` by the operator, never in `wrangler.toml`, never in `.dev.vars` committed to git.
- Tests use a fake token defined in `vitest.config.ts` miniflare bindings (e.g. `test-token-not-secret`). That string is obviously fake and fine to commit.
- Compare bearer tokens in constant time. Return 401 with a JSON body `{ "error": "unauthorized" }` and a `WWW-Authenticate: Bearer` header. Never echo the supplied token.
- Never log request headers or bodies that may contain the token. Never include stack traces in HTTP responses.
- Android: the Worker URL and token are typed by the user in Settings and stored only in `EncryptedSharedPreferences`. Never hardcode a URL default that includes a token. Never log the token (no `Log.d` of headers; OkHttp logging interceptor, if any, must redact `Authorization` and be disabled in release).
- Release signing: keystore and passwords come only from GitHub Actions secrets (`ANDROID_KEYSTORE_BASE64`, `ANDROID_KEYSTORE_PASSWORD`, `ANDROID_KEY_ALIAS`, `ANDROID_KEY_PASSWORD`). If they are absent, CI falls back to debug signing. The only committed keystore is `android/keystore/vocabwall-debug.jks`: a public debug key (password `android`) so sideloaded updates install over the old app. Never commit any other keystore.
- `.gitignore` must cover `.dev.vars`, `.env*`, `*.jks`, `*.keystore`, `keystore.properties`, `local.properties`, `.wrangler/`, `node_modules/`, build outputs.
