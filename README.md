# MedAlert

[![MedAlert Backend CI](https://github.com/ILAYAKANTH66/medalert/actions/workflows/backend-ci.yml/badge.svg?branch=main)](https://github.com/ILAYAKANTH66/medalert/actions/workflows/backend-ci.yml)

MedAlert is a medicine reminder app for patients and their caretakers. Patients schedule reminders, record doses and track how much medicine is left. A linked caretaker can review missed doses and adherence trends while the patient retains control of the medicine schedule.

[Open MedAlert](https://medalert-gray.vercel.app/) · [Explore the Java service](backend/src/main/java/com/medalert/service/MedicineService.java) · [Read the nine unit tests](backend/src/test/java/com/medalert/service/MedicineServiceTest.java)

## How it works

1. **Schedule.** The patient adds a medicine, a stock count and daily reminder times. The backend creates a schedule entry for each time.
2. **Track.** The patient records doses. The dashboard shows dose history and seven-day adherence trends.
3. **Follow up.** A caretaker can monitor a linked patient. Optional Twilio voice calls support follow-up on unacknowledged reminders. The local setup below uses simulation mode.
4. **Plan refills.** The service estimates whole days of supply by dividing the remaining stock by the number of daily reminders. It flags three days or less.

For example, a test medicine with reminders at 08:00 and 20:00 and a stock of 20 units has an estimated 10 days left. At 6 units, the refill warning turns on. This calculation assumes one unit per reminder.

## Architecture

| Component | Implementation |
| --- | --- |
| [Web app](frontend/) | Next.js 16, React 19, TypeScript and Tailwind CSS. The progressive web app provides separate patient and caretaker views. |
| [REST API](backend/) | Java 17, Spring Boot 3, Spring Security and JWT authentication. Service methods check roles, ownership and caretaker links. |
| Storage | Spring Data JPA and PostgreSQL store medicines, schedules and dose records. Deleting a medicine marks it inactive. |
| [Build and test](.github/workflows/backend-ci.yml) | Maven, JUnit 5, Mockito, Docker and GitHub Actions. |

## Run the tests first

With JDK 17 and Maven installed, run these commands from the repository root.

```sh
cd backend
mvn clean test -Dtest=MedicineServiceTest
```

The nine service tests use mocked repositories. They run without PostgreSQL, a running API or Twilio credentials.

| Behavior | Cases |
| --- | ---: |
| Create a medicine with reminders, reject a caretaker and reject an unknown user | 3 |
| Retrieve a patient's medicines and deny access to another patient's medicine | 2 |
| Allow the owner to deactivate a medicine and reject deletion by a caretaker or a different patient | 3 |
| Check the refill warning at three and four days of supply | 1 |

## Run the app locally

These steps use Docker Desktop on Windows, PostgreSQL running on the host, and Node.js 22 with npm. Use a separate development database with fictional data. At startup, Hibernate can update the schema and scheduled jobs can create alerts.

### 1. Configure the backend

Create an empty PostgreSQL database named `medalert` and give your development user access. From the repository root, open PowerShell and run the following once for a fresh checkout. If you already have `backend/.env`, keep it and review the settings below.

```powershell
cd backend
if (-not (Test-Path .env)) { Copy-Item .env.example .env }
```

Edit `backend/.env` locally. Replace the placeholders with your development credentials and a private, randomly generated JWT secret. Keep this file out of Git.

```dotenv
DB_URL=jdbc:postgresql://host.docker.internal:5432/medalert
DB_USERNAME=<development-user>
DB_PASSWORD=<development-password>
JWT_SECRET=<private-random-secret>
TWILIO_ENABLED=false
CORS_ALLOWED_ORIGINS=http://localhost:3000,http://127.0.0.1:3000
```

### 2. Start the API

From the `backend` folder, build the image and start the container. The database runs on your computer. Docker Desktop reaches it through `host.docker.internal`.

```powershell
docker build -t medalert-backend .
docker run -d --name medalert-app -p 127.0.0.1:8080:8080 --env-file .env -e DB_URL=jdbc:postgresql://host.docker.internal:5432/medalert -e TWILIO_ENABLED=false medalert-backend
docker logs --tail 40 medalert-app
```

Look for `Started MedAlertApplication`. Open [the current-user endpoint](http://localhost:8080/api/auth/me) without a token. A `401 Authentication required` response confirms the API is reachable and rejects anonymous access.

If you already created the container with these settings, use `docker start medalert-app` to restart it. Use `docker stop medalert-app` when finished.

### 3. Start the web app

Create `frontend/.env.local` with this line so the web app calls your local API.

```dotenv
NEXT_PUBLIC_API_URL=http://localhost:8080/api
```

Open a second terminal at the repository root.

```sh
cd frontend
npm ci
npm run dev
```

Open [localhost:3000](http://localhost:3000). Use a fictional patient account to try scheduling a medicine, recording a dose and reviewing the dashboard.

## Continuous integration

[MedAlert Backend CI](https://github.com/ILAYAKANTH66/medalert/actions/workflows/backend-ci.yml) runs on pushes that change the backend or workflow, and on pull requests with those changes targeting `main`. It can also be started manually.

The [multi-stage Dockerfile](backend/Dockerfile) runs the Maven tests during packaging and copies the application JAR into a Java 17 runtime image. The workflow checks that the JAR exists and Java runs in the image. Database connectivity and authenticated user flows require separate checks.

[View the successful build for pull request #1 on main](https://github.com/ILAYAKANTH66/medalert/actions/runs/52066977973)
