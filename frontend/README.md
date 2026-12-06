# Together Matrimony frontend

This React and TypeScript client uses Vite. Follow the [local setup guide](../README.md) to start PostgreSQL, Spring Boot, and any services you need for your test.

```sh
npm ci
npm run dev
```

Open [the frontend](http://127.0.0.1:5173/). Vite proxies `/api` and chat WebSocket requests to `http://127.0.0.1:8080`. Use `MATRIMONY_API_TARGET` to point Vite at a different backend. A deployed site needs to serve the frontend and API on one HTTPS origin and forward the chat WebSocket upgrade.

Run `npm run lint` and `npm run build` before sharing changes. Run `npm run test:e2e` to start the isolated browser integration checks.
