# TutorFlow — Smart Tuition Management System

Single-centre tuition management system designed for a Tuition Owner/Admin, Staff/Tutors, and Parents (via WhatsApp — no student login or app required).

## Architecture Overview

- **Backend (`/backend`)**: Java 21 + Spring Boot 3.5.0 modular monolith (`tenant`, `identity`, `student`, `batch`, `timetable`, `attendance`, `academic`, `fee`, `notification`, `report`, `dashboard`, `audit`, `common`) backed by PostgreSQL 16 + Flyway migrations `V1`–`V24`.
- **Frontend (`/frontend`)**: React 19.1 + TypeScript 5.8 + Vite 6.3 + Tailwind CSS v4 with Indigo/Slate design tokens (`#4F46E5` primary, Inter + Noto Sans Tamil typography), lazy-loaded workspaces, collapsible grouped desktop sidebar, bottom mobile navigation, and IndexedDB/localStorage offline sync queue.
- **WhatsApp Bridge (`/whatsapp-bridge`)**: Node.js ESM service using `@whiskeysockets/baileys` for QR linking, outbound WhatsApp Web delivery, delivery status callbacks, and inbound parent chatbot forwarding.

## Key Modules Implemented

1. **Single-Centre Auth & RBAC**: Admin & Tutor workspaces with server-side and client-side permission validation; multi-centre registration restricted once the centre exists (`tutorflow.single-centre.enabled=true`).
2. **Real-Time Dashboard**: Live DB-computed KPIs, 6 Recharts/SVG analytics charts, Today's Activities, and Quick Actions.
3. **Students & Guardians**: Auto `ST001+` student IDs, Tamil/English/Tanglish language preference, Excel/CSV template + bulk import, duplicate phone/name detection, archive/restore, and 8-tab Student Profile.
4. **Batches, Staff & Attendance**: Non-conflicting tutor scheduling, fast mobile attendance with Draft / Finalize / Audited Corrections, Arrival/Departure times & optional notifications.
5. **Daily Study Workspace (Flagship)**:
   - **Message Entry**: Multi-student/multi-subject natural-language parser (English/Tamil/Tanglish) + Gemini NLP with deterministic fallback.
   - **Scanner Entry**: Multi-page JPEG/PNG/WEBP/PDF upload, camera capture, client-side zoom/rotate/crop & quality checks, SHA-256 duplicate sheet detection, printable Register PDF template, side-by-side verification.
   - **Voice Entry**: Record/Pause/Resume/Stop/Retry controls, live browser dictation + audio transcription, editable transcript -> structured activity extraction.
   - **Safety Guarantees**: Never invents missing `correctAnswers`, enforces manual resolution for ambiguous/unmatched names, previews exact localized per-parent WhatsApp messages before dispatch, and supports Draft saving.
6. **Homework, Syllabus & Early-Warning Alerts**: Batch/individual homework tracking, State Board/CBSE/ICSE/Custom syllabus progress + revisions, and configurable factual rule-based alerts (continuous absence, late arrivals, incomplete homework, declining exam marks).
7. **Manual Fees & Reminder Automation**: `-2d / 0d / +2d and every 2d` reminder schedule, quiet hours, max-reminder cap, pause/resume, due-date extension, partial balance reminders, and automatic stop upon full payment.
8. **WhatsApp Automation & Parent Chatbot**: Meta Cloud API + QR Bridge routing, guardian verification, multi-child disambiguation, 10 parent self-service commands (Attendance, Fees, Homework, Study, Report, Exams, Timetable, Leave Request, Meeting Request, Contact Tutor), `STOP` opt-out, Tamil voice script summaries, and staff handover inbox.
9. **Announcements, Meetings, Analytics & Monthly PDF Reports**: Targeted announcements, parent meeting scheduling & slots, Staff Activity & Admin-only Business P&L (with salaries & operational expenses), and Tamil Unicode PDF monthly academic reports.
10. **Offline Tutor Mode**: Offline Attendance drafts, Daily Study drafts, and Homework updates queued locally with superseded-attendance deduplication and automatic reconnection sync.

## Local Development Instructions

### Prerequisites
- Java 21+, Maven 3.9+, PostgreSQL 16+, Node.js 20+

### 1. Environment Setup
```bash
cp .env.example .env
# Edit PostgreSQL credentials and optional API keys (never commit .env)
```

### 2. Backend & Flyway Database Migrations
Flyway migrations `V1` through `V24` run automatically on Spring Boot startup against `TUTORFLOW_DB_URL`.
```bash
cd backend
mvn spring-boot:run -Dspring-boot.run.profiles=dev
```
API Swagger UI is available at `http://localhost:8080/swagger-ui.html`.

### 3. Frontend
```bash
cd frontend
npm install
npm run dev
```

### 4. WhatsApp & AI Configuration
- **WhatsApp Sandbox / Dev Mode (Default)**: `TUTORFLOW_WHATSAPP_MODE=SANDBOX` logs messages cleanly without sending live external traffic.
- **WhatsApp QR Bridge**: Start `cd whatsapp-bridge && npm start`, link phone under **WhatsApp Logs -> Connect WhatsApp (QR)**.
- **Meta WhatsApp Cloud API (Production)**: Set `TUTORFLOW_WHATSAPP_MODE=CLOUD_API`, `TUTORFLOW_WHATSAPP_ACCESS_TOKEN`, `TUTORFLOW_WHATSAPP_PHONE_NUMBER_ID`, `TUTORFLOW_WHATSAPP_VERIFY_TOKEN`, and `TUTORFLOW_WHATSAPP_APP_SECRET`.
- **AI / OCR**: Set `TUTORFLOW_GEMINI_API_KEY` for Vision handwriting/PDF extraction and Voice audio transcription. Local Tesseract OCR (`tutorflow.translation.ocr-enabled=true`) serves as offline fallback.

### 5. Production Deployment
See [docker-compose.prod.yml](file:///Users/subarshan/Desktop/project-007/docker-compose.prod.yml) and `deploy/`. Ensure `SPRING_PROFILES_ACTIVE=prod`, strong `TUTORFLOW_JWT_SECRET` (32+ chars), HTTPS termination, and Tamil font package (`fonts-noto-core` / `Tamil Sangam MN`) installed on host for Tamil PDF glyph embedding.
