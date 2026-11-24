# 05. Discord Rich Presence

[Implementation order](../client-settings-review.md)

New integration; no Rich Presence implementation was found in inspected V2 code.
Connect to the local Discord client asynchronously; no login flow is implied.
Discord being absent or restarting must not block game ticks or settings changes.
Clear this application's presence when disabled and on shutdown. Coalesce updates.

Keep the four requested controls. **Recommended defaults:** presence off; advertisement
on when presence is enabled; server sharing and server icon off. Clear server text
and image on disconnect or sharing being disabled, even if Discord reconnects later.
Use neutral menu/singleplayer text without disclosing a world name or local path.

The advertisement links to `https://myaulex.sullens.cloud`.

Keep Myaulex's default icon as an application asset
hosted directly on Discord. When Server Icon is effective and a valid server
favicon exists, decode the Minecraft base64 PNG, upload its PNG bytes to Uguu,
and use the returned public image URL in Rich Presence. Do not upload the
default client icon or replace dynamic favicons with fixed server-logo choices.

Uguu's API documentation is `https://uguu.se/api`; the actual upload is a
multipart POST to `https://uguu.se/upload`, with the file in `files[]` and a JSON
response by default. Validate the PNG before upload and validate a successful
response and HTTPS image URL before publishing it. Use a generic icon filename;
only the favicon image needs uploading, not server addresses or other metadata.

Upload only while Rich Presence, server sharing and Server Icon are effective.
Run uploads off the game/render thread, coalesce identical pending uploads and
cache the result by image content hash with its upload time. Uguu currently
expires files after three hours: refresh before expiry while the icon is still
needed and never treat an uploaded URL as permanent. Use bounded retry/backoff;
do not upload on every presence update or frame.

Use the Discord-hosted default icon while the favicon is absent, invalid,
uploading, expired or unavailable. Disabling server sharing or changing servers
must invalidate pending presence updates so a late upload cannot restore an old
server's image. An upload already made is public until Uguu expires/removes it;
clearing presence does not delete the hosted file. Test expiry and stale results
with fake time/transport rather than real uploads.

Sources: [Discord ActivityAssets reference](https://discord.com/developers/docs/social-sdk/classdiscordpp_1_1ActivityAssets.html),
[Uguu API](https://uguu.se/api), [Uguu file lifetime](https://uguu.se/faq).
The public endpoint is implemented. Live Discord desktop behavior still requires a configured backend and matching Discord application asset.

## Implementation

`myau/presence` owns the feature. `DiscordPresence` runs on the client thread and
only captures an immutable `PresenceView`; one daemon worker owns the IPC socket
and uploads. `PresenceEngine` compares the produced activity so unchanged views
send nothing, and clears the activity when the view is disabled or shut down.

- Settings keys: `discord-presence` (off), `discord-advertisement` (on),
  `discord-server-sharing` (off) and `discord-server-icon` (off). The child rows
  require their parents and keep saved values while inactive.
- IPC uses the Discord desktop client's local endpoint (`discord-ipc-0` to `-9`
  under `XDG_RUNTIME_DIR`, `TMPDIR`, `/tmp`, plus the snap/Flatpak runtime dirs;
  named pipes on Windows). It performs the opcode 0 handshake and verifies the
  READY dispatch. Failures retry from 5 s up to 5 min without blocking ticks.
- Application ID and asset key: production values load asynchronously from the public
  `GET /v1/client/config` endpoint on the existing auth base URL
  (`myaulex.auth.url` / `MYAULEX_AUTH_URL`). The configuration is read once per client
  launch, with up to three attempts 1.5 s apart; a missing, unavailable or invalid
  response disables Rich Presence for the rest of the launch, and there are no
  production fallbacks. Development can override both values with
  `-Dmyau.discord.applicationId` plus `-Dmyau.discord.assetKey`, or
  `MYAULEX_DISCORD_APP_ID` plus `MYAULEX_DISCORD_ASSET_KEY`; complete pairs bypass the
  endpoint, and a half-configured pair disables presence. The endpoint returns
  `{ discord: { application_id, asset_key } }` and is cacheable for five minutes.
- The presence worker connects to the Discord client on the same machine as soon as the
  configuration is known, before presence is enabled, so the toggle takes effect at
  once. An absent Discord retries from 5 s up to 5 min in the background.
- The activity carries one text line only (`details`); no `state` line is sent,
  so the card never shows a second "Myaulex V2" line. The application name still
  appears as the large image's hover text (`large_text`).
- Menu and singleplayer text never includes a world name or path. Server text
  and image are omitted unless server sharing is on.
- Favicons are validated as PNG bytes before upload, uploaded to
  `https://uguu.se/upload` as `files[]`, cached by SHA-256 with its upload time,
  refreshed 15 min before the three-hour expiry, and retried from 30 s up to
  10 min. Only an HTTPS image URL from a successful response is published;
  otherwise the activity keeps the `myaulex` asset.

## Acceptance

Use fake IPC and upload transport to exercise opt-in, URL expiry, fallback
and stale completion. Verify the Discord application ID and asset key, then
check the desktop client separately.
