# Testing & Verification Report

## Scope Verified

1. **Backend Architecture & Unit Suites** (`backend/`):
   - Modular Boundaries (`ModularBoundariesTest` — 7 tests) verifying strict package isolation across `tenant`, `audit`, `student`, `batch`, `timetable`, `attendance`, `notification`, `fee`, `academic`, `report`, and `dashboard`.
   - Student Auto-ID, Import/Export Formula Safety & Phone Validation (`StudentImportExportTest`, `PhoneValidatorTest`).
   - Attendance Arrival/Departure & Duplicate Notification Suppression (`AttendanceArrivalDepartureTest`).
   - Daily Study Natural-Language Multi-Student / Multi-Subject Parser & Parent Formatter (`DailyStudyMessageParserTest` — 3 tests).
   - Multi-Page Scanner, SHA-256 Digest & Printable Register PDF Exporter (`DailyStudyScannerTest` — 1 test).
   - Deterministic Rule-Based Early-Warning Alerts (`EarlyWarningRuleTest` — 1 test).
   - Fee Reminder Schedule `-2d / 0d / +2d` & Overnight Quiet Hours (`FeeReminderScheduleAndChatbotTest` — 1 test).
   - Branded Tamil & English Monthly PDF Report Rendering (`MonthlyPdfReportTest` — 1 test).

2. **Frontend TypeScript, Production Build & Vitest Suites** (`frontend/`):
   - `npm run typecheck` (`tsc --noEmit`) — 0 errors.
   - `npm run build` (`tsc -b && vite build`) — production bundle succeeds with route code-splitting.
   - Vitest Suite covering all UI components, AppShell navigation & mobile bottom bar, Admin Dashboard KPIs & charts, Student import/profile, Attendance timings, Daily Study Message NLP & Voice Entry, Multi-page Scanner & Register PDF, Homework/Syllabus/Early-Warnings, Fee Controls & Parent Chatbot Simulator, Meetings/Analytics/Monthly PDF Reports, Offline Sync queue/dedup, and core E2E UI regression workflows (`src/App.test.tsx`).

3. **WhatsApp Bridge Unit Tests** (`whatsapp-bridge/`):
   - Phone E.164 normalization & QR lifecycle & `messages.update` forwarding pass.

## Environment & External Integration Constraints

- **Docker Testcontainers (`Sprint*IntegrationTest`)**: Not executed inside the restricted sandbox because `/var/run/docker.sock` is blocked (`EPERM`). Integration against live PostgreSQL/Docker should be run in CI or local Docker environment.
- **Mockito Agent on Host JDK 26**: Pre-existing `TamilTranslationAndOcrParserTest` fails on JDK 26 due to Mockito's inline agent restriction when initializing `RestClient` mocks; all newly authored backend tests avoid Mockito bytecode agents and run natively on JDK 21/26.
- **Loopback Socket Bridge Test**: `bridge.test.mjs` HTTP bind test cannot open loopback port `127.0.0.1` inside the restricted terminal sandbox (`EPERM`).
- **External Credentials**: Real Meta WhatsApp Cloud API delivery and Gemini Vision/Audio API live calls require runtime credentials (`TUTORFLOW_WHATSAPP_ACCESS_TOKEN`, `TUTORFLOW_GEMINI_API_KEY`) and were verified via deterministic fallback + mock transport paths without transmitting external WhatsApp messages.
