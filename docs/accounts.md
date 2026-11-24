# Accounts and credentials

Two independent account systems exist. myau/account authenticates the user's
Myaulex identity with the separate Myaulex-Auth backend. myau/accounts manages
Minecraft accounts and the active game session. Changing one must not silently
replace the other.

AccountManager owns Myaulex restore, device-link polling, refresh, logout and
cancellation. AuthApi/HttpAuthApi provide transport; TokenStore implementations
provide storage. AccountService owns Minecraft account validation, queued work
and explicit session selection. Validation must not implicitly log into the game.
Its queue uses bounded retries/cooldown and persists rotated refresh tokens.
Production startup uses the OS keyring for Minecraft refresh tokens (Linux
Secret Service through `secret-tool`). Access tokens remain in memory and are
renewed from the saved refresh token. Without a working keyring, credentials
remain session-only; new tokens are never written to accounts.json. Test startup
injects an isolated in-memory store and never selects the production keyring.
Cancellation and stale-generation checks must reject late completions.

Run network work off the render/game threads. Publish results through the client
scheduler. Close services, pending work and head caches during shutdown; resource
reload invalidates skin/font resources. Until a skin is ready, use the active
resource pack's Steve fallback.

Tests inject fake APIs/providers, MemoryTokenStore and MemoryMinecraftTokenStore.
Do not call production keyring selection or real Microsoft/Discord endpoints from
probes. Relevant tests include AccountQueueTest, AccountHeadsTest,
AccountLoginProgressTest and AccountLoginUiTest. scripts/check-accounts.sh checks
the UI with fake authentication, separately from successful real sign-in.

For explicit private-session development, MYAULEX_SESSION_FILE points to a local
JSON file with username, hyphenated uuid and Minecraft Services accessToken.
Use a private directory (mode 700) and file (mode 600). Never put actual tokens
in arguments, logs, documentation or Git. .secrets/ is ignored. Optional
MYAULEX_SERVER and MYAULEX_PORT select the connection target. Session injection
is separate from acquiring or refreshing credentials.
