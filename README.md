# GitHub Portfolio & One-Page Résumé Generator (PS01)

Spring Boot application that generates a customizable public developer portfolio and a one-page PDF résumé from a GitHub username.

## Stack
- **Backend:** Java 21+, Spring Boot 4.2.0 (Spring MVC REST + SSE, Spring Data JPA, Spring Cache + Caffeine, Apache PDFBox 3.0.4, H2 Database)
- **Frontend:** Vanilla HTML/CSS/JS served from `src/main/resources/static/`

## Run Locally
```powershell
.\mvnw.cmd spring-boot:run
```
Open `http://localhost:8080`.

Optional environment variables:
- `GITHUB_TOKEN` — GitHub personal access token for higher API rate limits (5,000 req/hr). Without it, unauthenticated GitHub REST API is used, and `@demo` (or offline fallback) is available.
- `AI_API_URL` & `AI_API_KEY` & `AI_MODEL` — Optional OpenAI-compatible chat completions endpoint. Without it, a deterministic validated offline copy generator runs automatically.

## Run Tests
```powershell
.\mvnw.cmd test
```

## Documented Repository Scoring Formula (0–100)
Implemented in `RepoScoringService`:
- **Star impact:** `min(40.0, log10(stars + 1) * 14.0)`
- **Fork traction:** `min(15.0, log10(forks + 1) * 10.0)`
- **Recency:** `max(0.0, 20.0 - daysSinceLastPush * 0.05)`
- **Documentation:** `+5.0` if description present, `+10.0` if README fetched
- **Ecosystem:** `+5.0` if primary language present, `+min(5.0, topicsCount * 1.5)`
- **Penalties:** `-15.0` for forks with `< 50` stars; `-20.0` for archived repos
Top 6 repositories by score are marked `featured = true`.

## Key API & Event Routes
- `POST /api/portfolios/generate` — Start async generation/resync job
- `GET /api/jobs/{id}/events` — SSE progress stream
- `GET /api/portfolios/{id}` / `PATCH /api/portfolios/{id}` — Live editor (slug, template, publish, headline, summary)
- `PATCH /api/portfolios/{id}/projects/{projectId}` — Edit/hide project (tracked in `editedFields` to survive resync)
- `PUT /api/portfolios/{id}/projects/reorder` — Reorder projects
- `POST /api/portfolios/{id}/projects` — Add custom project
- `GET /u/{slug}` — Public portfolio page (3 templates: `minimal-editorial`, `bento-noir`, `terminal-craft`)
- `GET /u/{slug}/resume.pdf` — Download 1-page PDFBox résumé
- `GET /api/admin/overview` / `POST /api/admin/cache/evict` — Admin & Caffeine cache telemetry

## Contributors
- Shyam Saini
