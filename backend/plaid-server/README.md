# CoreLens Production Plaid Backend

This lightweight Node.js (>=20, zero external dependencies) service keeps `PLAID_CLIENT_ID`, `PLAID_SECRET`, and Plaid `access_token` values strictly on your server while issuing opaque `private_session_token` handles to the CoreLens Android app.

## Environment Variables
- `PLAID_CLIENT_ID`: Your Plaid Dashboard `client_id`
- `PLAID_SECRET`: Your Plaid Dashboard Production or Sandbox `secret`
- `PRIVATE_API_TOKEN`: A strong random Bearer token shared with authorized mobile clients (stored encrypted in Android Keystore on the phone)
- `PORT`: Listening port (defaults to `8080`)

## Run Locally or Deploy (e.g., Cloud Run)
```bash
PLAID_CLIENT_ID=... PLAID_SECRET=... PRIVATE_API_TOKEN=$(openssl rand -hex 32) node server.mjs
```

## Endpoints Configured in CoreLens (`Relays → Hub → Sign in with Plaid`)
- `POST https://<your-domain>/api/plaid/create_link_token`
- `POST https://<your-domain>/api/plaid/exchange_public_token`
