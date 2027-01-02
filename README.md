# WordBingo

Multiplayer synonym and antonym Bingo. This repository is called Vocal-Tambola. See the [audit](docs/repository_audit.md) and [delivery plan](docs/recovery_plan.md) for the original prototype and recovery milestones.

**Current implementation** — One Spring instance handles rooms, timed turns, Bingo, rankings and personal vocabulary reviews. PostgreSQL stores accepted answers and results. The built-in word bank supports all 45 mode combinations without Redis or a model key. See the [runtime contract](docs/runtime.md) and [operations guide](docs/operations.md).

**Classroom features** — [Prepare a lesson](docs/classroom.md) with custom vocabulary, QR invites, read-aloud clues, a host dashboard, private practice and adaptive difficulty. Start with the [10-word synonym list](client/public/synonyms.tsv).

**Single-host release** — Follow [production setup](docs/production.md) for Docker Compose, HTTPS on your domain, off-repository credentials, private metrics, backup and rollback. The production profile purges records 24 hours after expiry. Run `node scripts/rehearse-release.mjs` with Docker and Node 26 to verify a disposable installation locally.

For the local HTTP option, set the two environment variables below and run `docker compose -f compose.stack.yml -p wordbingo-local up --build --wait`. Open http://localhost:8181.

## Local setup

Use Java 17, Maven 3.9, Node 26.7.0 and Docker Compose v2. Start from the project root. Supply `DB_PASS` and `JWT_SECRET` in your environment. Spring does not load dotenv files. Never commit credentials. For a fresh development database, generate temporary values in PowerShell like this.

```powershell
$env:DB_PASS = [guid]::NewGuid().ToString("N")
$env:JWT_SECRET = [guid]::NewGuid().ToString("N") + [guid]::NewGuid().ToString("N")
docker compose up -d postgres
mvn -f server/pom.xml spring-boot:run
```

Keep the same database password for an existing volume. Store it in your local secret manager. Restarting with a different signing secret invalidates active tokens. Defaults are PostgreSQL on localhost port 5432, user and database `wordbingo`. Override with `DB_URL` and `DB_USER`. Use a fresh development database for tests.

In a second terminal run `cd client`, `npm ci` and `npm run dev`. Visit http://localhost:5173 in separate browser profiles to create and join a room. Vite proxies the API and WebSocket to port 8080.

### Optional generation

For local AI generation, provide the same random `BANK_TOKEN` to Spring and the Node adapter. Give only the adapter a `GROQ_API_KEY`. In `mcp-server` run `npm ci` and `npm start`. Override `MCP_URL` on Spring or `PORT` on Node to change the default http://localhost:3001 location. Set `BANK_CACHE=true` only if Redis is running. Neither the model service nor the cache is required for local play.

## Checks

- Client — `cd client`, `npm ci`, `npm run lint`, `npm test`, `npm run build`.
- Browser — with Spring running against a test database and port 5173 free, run `npx playwright install chromium` and `npm run e2e` in `client`. Set `BROWSER_CHANNEL=chrome` to use installed Chrome. This plays two real ten-round matches, exercises a full lobby and takes about five minutes.
- Word-bank adapter — `cd mcp-server`, `npm ci`, `npm test`. It reads local configuration with dotenv. Groq is optional.
- Backend — `mvn -f server/pom.xml verify`. For database tests set `RUN_DB_TESTS=true` and provide a disposable PostgreSQL database and the environment above. Never point tests at shared data.
- Load tests — see [multi-room results and test commands](docs/load-testing.md). With Docker running, use `node scripts/load-rooms.mjs 50 20 3000 --poll --batch=10` from the project root for the CI scenario.
- [Measured performance](docs/load-testing.md#https-scale-test) — All three paced HTTPS/WSS trials on 3c51741 verified 20,000 concurrent synthetic players each. The highest p99 across ten operations was 79 ms. See the report for the workload, earlier misses and host limitations. The default admission limit remains one classroom.
- High-density test — the [Backend scale workflow](.github/workflows/scale.yml) runs `node scripts/load-direct.mjs 500 40` and checks p99 latency. This private backend benchmark uses a larger [optional configuration](docs/production.md#optional-high-density-configuration) and bypasses TLS.
- Publication — `node scripts/check-index.mjs` inspects staged paths and compares sensitive local configuration values without printing them. Also scan the commit range with Gitleaks before pushing.

For end-to-end HTTPS and WSS testing on disposable infrastructure, run the [HTTPS scale workflow](.github/workflows/https-scale.yml). The [system test and acceptance guide](docs/system-testing.md) covers real browser journeys, supervised UAT and the custom classroom test.

The March planning documents describe the original goals. See [recovery plan](docs/recovery_plan.md) for proposed changes.
