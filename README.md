# WordBingo

Multiplayer synonym and antonym Bingo. This repository is called Vocal-Tambola. See the [audit](docs/repository_audit.md) and [delivery plan](docs/recovery_plan.md) for the original prototype and recovery milestones.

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

## Checks

- Client — `cd client`, `npm ci`, `npm run lint`, `npm test`, `npm run build`.
- Word-bank adapter — `cd mcp-server`, `npm ci`, `npm test`. It reads local configuration with dotenv. Groq is optional.
- Backend — `mvn -f server/pom.xml verify`. For database tests set `RUN_DB_TESTS=true` and provide a disposable PostgreSQL database and the environment above. Never point tests at shared data.
- Publication — `node scripts/check-index.mjs` inspects staged paths and compares sensitive local configuration values without printing them. Also scan the commit range with Gitleaks before pushing.

The March planning documents describe the original goals. See [recovery plan](docs/recovery_plan.md) for proposed changes.
