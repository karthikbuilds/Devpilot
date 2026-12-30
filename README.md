# DevPilot

DevPilot connects to GitHub, indexes a repository's code, and lets you ask questions about it. Answers are grounded in retrieved repository content and include file citations.

## Features

- Connect public or private repositories with GitHub OAuth.
- Index source files into PostgreSQL with pgvector.
- Ask questions about a repository and inspect cited files.
- Re-index repositories after changes. After the initial baseline, DevPilot compares Git blob SHAs, re-embeds changed or new files, removes deleted-file vectors, and reuses unchanged embeddings.

## Requirements

- Java 21
- Maven
- Node.js 20.9 or later and npm
- Docker with Docker Compose
- A Gemini API key
- A GitHub OAuth App

## Local setup

### 1. Start PostgreSQL with pgvector

From the repository root:

```bash
docker compose up -d postgres
```

The database is available at `localhost:5124`. The Compose service creates the `devpilot` database and enables the required PostgreSQL extensions.

### 2. Configure and run the backend

Set the Gemini and GitHub OAuth credentials in the backend shell (or your IDE run configuration). Do not commit credentials.

```bash
export GEMINI_API_KEY=your_gemini_api_key
export GITHUB_CLIENT_ID=your_github_oauth_client_id
export GITHUB_CLIENT_SECRET=your_github_oauth_client_secret

cd backend
mvn spring-boot:run
```

Configure the GitHub OAuth App callback URL as `http://localhost:8080/login/oauth2/code/github`.

The backend uses environment variables for optional settings:

| Variable | Default | Purpose |
| --- | --- | --- |
| `DB_USERNAME` | `postgres` | PostgreSQL username |
| `DB_PASSWORD` | `postgres` | PostgreSQL password |
| `GITHUB_REDIRECT_URI` | `http://localhost:8080/login/oauth2/code/github` | GitHub OAuth callback |
| `FRONTEND_URL` | `http://localhost:3000` | Frontend URL after OAuth |
| `CORS_ALLOWED_ORIGINS` | `http://localhost:3000` | Allowed browser origin |
| `TOKEN_ENCRYPTOR_PASSWORD` | Local development default | Password used to encrypt stored GitHub tokens |
| `TOKEN_ENCRYPTOR_SALT` | Local development default | Salt used by the token encryptor |

Use strong, private token-encryption values outside local development.

### 3. Run the frontend

In a second terminal:

```bash
cd client
npm install
npm run dev
```

Open [http://localhost:3000](http://localhost:3000). The frontend calls `http://localhost:8080` by default; set `NEXT_PUBLIC_API_BASE_URL` to override it.

## Tests and checks

Run backend tests from `backend/` with PostgreSQL available:

```bash
mvn test
```

Run frontend checks from `client/`:

```bash
npm run lint
npm run build
```

## Architecture

- **Backend:** Java 21, Spring Boot, Spring AI, GitHub OAuth, and the GitHub REST API.
- **Database:** PostgreSQL and pgvector store repository chunks and embeddings.
- **AI:** Gemini embeddings and chat responses.
- **Frontend:** Next.js, React, TypeScript, and TanStack Query.

The first index for a repository creates its file-SHA baseline. Subsequent indexing runs only embed changed files, while completed files are checkpointed so an interrupted run can continue without repeating their embedding requests. Gemini API quotas still apply; a daily quota reset or a higher project quota may be needed for a large initial baseline.
