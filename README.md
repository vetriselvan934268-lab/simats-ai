# NEXORA HUB

A cinematic campus technology experience with administrator-created student accounts, private campus announcements, an AI assistant, and a MySQL-backed Spring Boot API.

## Requirements

- Java 21
- Maven 3.9 or newer
- XAMPP MySQL, or Docker with Docker Compose
- An OpenAI API key for the AI assistant (optional)

## Run with XAMPP

1. Start **MySQL** in the XAMPP Control Panel.
2. Open phpMyAdmin at `http://localhost/phpmyadmin` and create a database named `nexora_hub` using the `utf8mb4_unicode_ci` collation.
3. Copy `.env.example` to `.env`. Set a random `JWT_SECRET` (at least 32 characters) and a unique `ADMIN_PASSWORD` (at least 12 characters). The administrator email is `vetriselvan934268@gmail.com`; the password is deliberately not stored in the repository. If a password has been shared in chat or another public place, rotate it before using the app.
4. Confirm `DB_URL`, `DB_USER`, and `DB_PASSWORD` match your XAMPP MySQL configuration. Leave the password blank only if your local root account has no password.
5. From this folder, run `mvn spring-boot:run` and open [http://localhost:3000](http://localhost:3000). Spring creates the application tables and provisions the admin account on first startup.

Set `OPENAI_API_KEY` in `.env` to enable the assistant. The key stays on the server. Without it, the rest of the portal works and the assistant shows a configuration message. The app loads `.env` for local Maven runs; Docker Compose supplies those settings as container environment variables.

## Run with Docker

Copy `.env.example` to `.env`, set the secret values, and add a strong `DB_ROOT_PASSWORD`. Run `docker compose up --build` and open [http://localhost:3000](http://localhost:3000). Compose runs the Spring Boot application and its own MySQL container; this option does not use XAMPP. Do not expose the database port publicly.

## Deploy on Render

The repository includes `render.yaml` for a Docker-based Render web service. In Render, create a new Blueprint from this GitHub repository and provide the requested environment values. `DB_URL`, `DB_USER`, and `DB_PASSWORD` must point to a separately hosted MySQL 8-compatible database reachable from Render; Render does not provision MySQL, and a local XAMPP instance is not reachable by the cloud service. Create the `nexora_hub` database first, then provide a strong unique `JWT_SECRET`, `ADMIN_PASSWORD`, and your OpenAI API key. The Blueprint uses Render's free web-service plan, which may sleep when idle.

## Accounts and access

- Admin provisioning uses `ADMIN_EMAIL` and `ADMIN_PASSWORD` at startup. Existing admin passwords are not overwritten on later restarts.
- Sign in as admin and enter a student's name, email, and temporary password of at least 12 characters. Share the temporary password privately; the server stores only a BCrypt hash and does not send email.
- Students sign in with the account their administrator created. They can read admin-published updates and change their password.
- Contact messages and newsletter subscriptions are saved to MySQL. Student updates and AI chat require authentication; student management and update publishing require the admin role.

## API overview

- `POST /api/auth/login`, `GET /api/auth/me`, `PATCH /api/auth/password`
- `GET /api/announcements` (signed-in users)
- `POST /api/admin/students`, `GET /api/admin/students`, `POST /api/admin/announcements` (admin only)
- `POST /api/contact`, `POST /api/newsletter`
- `POST /api/ai/chat` (signed-in users; requires `OPENAI_API_KEY`)
- `GET /api/health`

JSON Server is intentionally not used for authentication or student data: it is a mock-data server, not a secure role-based application backend. Use Spring Boot for the API and MySQL for persistence.

Use HTTPS and a strong secret in production. This starter stores JWTs in browser session storage; for a public deployment, prefer secure HTTP-only cookies, configure email delivery and account recovery, and review privacy/retention requirements for student data.
