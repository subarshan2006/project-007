# TutorFlow — Upgrade & Completion Sprint Plan (`IMPLEMENTATION_PLAN.md`)

**Goal:** Transform the existing TutorFlow codebase into a cohesive, mobile-first, production-ready **Single-Centre Smart Tuition Management System** without rewriting working Spring Boot / PostgreSQL / React foundations.

This plan is split into **two coordinated tracks**:
- **Track U (UI/UX Upgrade Sprints U1–U4):** Complete visual redesign (`#4F46E5` Indigo design system, Inter + Tamil typography, reusable UI component library, grouped collapsible navigation + mobile 5-tab bottom bar, real-time dashboards with 6 charts, responsive 360px–1920px polish).
- **Track F (Extra & Missing Feature Sprints F1–F8):** All missing and partial capabilities (Single-centre hardening, Daily Study Message/Scanner/Voice unified engine, Attendance Arrival/Departure, Homework, Syllabus, Early-Warning Alerts, Fee Reminder automation controls, WhatsApp Parent Chatbot + Tanglish + Tamil Audio, Branded Tamil-safe Monthly PDF Reports, Meetings, Staff Activity, Business Analytics/Expenses, and Offline Sync).

---

## Cleanup Already Completed (Pre-Sprint Baseline)

Before starting Sprint U1/F1, the following unwanted elements were safely retired from the active UX without modifying database schemas or breaking historical records:
- Removed multi-centre `"Register Centre"` tab and `"Specify centre code"` switcher from `AuthPortal.tsx`.
- Removed AI student weakness detection / negative student flagging (`"Academics & AI"`, `"Generate AI Draft"`, `"Approve AI Summary"`, `"Insufficient Data Warning"`) from `AcademicsWorkspaceView.tsx` and `AppShell.tsx`.
- Removed digital payment receipt generation framing (`"Send WhatsApp Receipt"`, `"Save Payment Receipt"`, `"Payment Receipts Ledger"`) from `FeesWorkspaceView.tsx`.
- Removed internal developer sprint scaffolding (`S1`–`S15` sidebar badges, `"Sprint Hooks"`, `"Scheduled for Sprint X"` fallback, `sprintTarget` headings) across `AppShell.tsx`, `App.tsx`, `AdminDashboardView.tsx`, `TutorDashboardView.tsx`, and `StudentProfilePanel.tsx`.

---

## TRACK U — UI/UX UPGRADE SPRINT PLAN

### Sprint U1 — Design System, Typography & Reusable Component Library (1 week)
**Objective:** Establish the `#4F46E5` Indigo/Slate design system and build the shared component kit so every screen looks cohesive and Linear/Stripe-clean.
- **Design Tokens (`frontend/src/styles/tokens.css`, `index.css`, `index.html`):**
  - Primary `#4F46E5`, Hover `#4338CA`, Background `#F8FAFC`, Surface `#FFFFFF`, Primary Text `#0F172A`, Secondary Text `#64748B`, Border `#E2E8F0`, Success `#16A34A`, Warning `#D97706`, Danger `#DC2626`.
  - Load `Inter` and `Noto Sans Tamil` web fonts for crisp English, Tamil, and Tanglish rendering.
- **Reusable UI Library (`frontend/src/components/ui/` & `components/shared/`):**
  - `Button`, `Input`, `Select`, `SearchableSelect`, `DatePicker`, `Card`, `DataTable` (responsive card collapse on mobile), `StatusBadge`, `ConfirmDialog`, `Drawer`, `Modal`, `Pagination`, `FilterBar`, `FileDropzone`, `EmptyState`, `Skeleton`, `ToastProvider` + `useToast`.
- **Routing & Code Splitting (`frontend/src/routes/`):**
  - Introduce `react-router-dom` with lazy-loaded feature routes (eliminating the `608 kB` single-bundle warning).

### Sprint U2 — Navigation Shell, Top Bar & Mobile Bottom Navigation (1 week)
**Objective:** Replace the flat sidebar with role-adapted grouped navigation and one-handed mobile tutor workflows.
- **Collapsible Grouped Desktop Sidebar (`frontend/src/layouts/AppShell.tsx`):**
  - Groups: **MAIN** (`Dashboard`, `Students`, `Staff`, `Batches`), **ACADEMICS** (`Attendance`, `Daily Study`, `Homework`, `Examinations`, `Syllabus`), **MANAGEMENT** (`Fees`, `Reports`, `Announcements`, `Parent Communication`, `Meetings`), **SYSTEM** (`Notifications`, `Settings`).
  - Persist collapsed state; adapt strictly to Admin vs Tutor role and delegated permissions.
- **Top Navigation Bar:**
  - Dynamic current page title, **Global Student Search** (`Ctrl/Cmd+K` instant jump to Student Profile), current centre date (`Asia/Kolkata`), Notification Centre popover (early-warning alerts + failed WhatsApp count), Quick Actions menu (`+ Add Student`, `Mark Attendance`, `Enter Daily Study`, `Scan Study Sheet`, `Record Fee Payment`, `Send Announcement`), and User Profile / Mode Switcher.
- **Mobile Bottom Navigation (`< 1024px`):**
  - Sticky thumb-friendly 5-item bottom bar: **Home**, **Students**, **Attendance**, **Daily Study**, **More** (drawer for remaining authorized modules).

### Sprint U3 — Real-Time Admin & Tutor Dashboards with Charts (1 week)
**Objective:** Replace basic KPI cards with real database analytics, interactive charts, and actionable Today's Activities.
- **Backend Dashboard Upgrade (`DashboardService.java`):**
  - Add real queries for Today's Present/Absent/Late/Leave counts, Monthly Expected/Collected/Pending fees, Pending Daily Study submissions, Upcoming Examinations, Pending Parent Communications, and Today's Activities (scheduled classes, attendance pending, daily study pending, upcoming meetings, fee follow-ups, recent announcements, failed WhatsApp alerts).
  - Add chart series endpoints: (1) Attendance trends, (2) Monthly fee collection, (3) Admission trends, (4) Batch-wise attendance, (5) Daily study completion, (6) Monthly income & expenses.
- **Frontend Dashboard (`AdminDashboardView.tsx`, `TutorDashboardView.tsx`):**
  - Integrate lightweight SVG/Recharts responsive charts in `src/components/charts/`.
  - Make every KPI card clickable to open its filtered destination view (e.g., clicking "Pending Fees" opens `/fees?status=OVERDUE`).
  - Add Quick Actions toolbar with zero fake stats and skeleton loading states.

### Sprint U4 — Page-by-Page Redesign & Responsive Polish (360px–1920px) (1–2 weeks)
**Objective:** Break up 900–1300 line feature views into modular components and ensure zero horizontal overflow at `360px`, `390px`, `430px`, `768px`, `1024px`, `1440px`, and `1920px`.
- Decompose `StudentsWorkspaceView`, `StudentProfilePanel` (8 clean tabs), `AttendanceWorkspaceView` (fast mobile tap cards), `SessionUpdatesWorkspaceView` (Daily Study split desktop / mobile camera-sticky layout), `FeesWorkspaceView`, `AcademicsWorkspaceView`, `ReportsWorkspaceView`, and `WhatsAppLogsView`.
- Replace native `window.confirm` / inline alerts with accessible `ConfirmDialog` and `Toast` notifications.

---

## TRACK F — EXTRA & MISSING FEATURES SPRINT PLAN

### Sprint F1 — Single-Centre Hardening & Student Management Upgrades (1 week)
- **Single-Centre Mode:** Add `tutorflow.single-centre.enabled=true` option to disable self-service multi-centre signup (`/api/v1/auth/register-centre`) in production once the centre is initialized, and disable legacy `/api/v1/academics/remarks/ai-draft` endpoint.
- **Student Schema & Import/Export (`V18__student_enhancements.sql`):**
  - Add `education_board` (`TN_STATE`, `CBSE`, `ICSE`, `CUSTOM`), `assigned_tutor_id`, `alternative_contact_number`, `preferred_language` (`en`, `ta`, `tanglish`), and `notification_preferences` JSON.
  - Add duplicate detection on name + phone / admission number before save.
  - Implement CSV/Excel bulk student import (`POST /api/v1/students/import`), downloadable import template (`GET /api/v1/students/import-template`), and authorised CSV/XLSX student export.
  - Complete all 8 Student Profile tabs: `Overview`, `Attendance`, `Daily Study`, `Homework`, `Examination Results`, `Fees`, `Monthly Reports`, `Communication History`.

### Sprint F2 — Attendance Arrival/Departure & Staff/Batch Enhancements (1 week)
- **Attendance Arrival & Departure (`V19__attendance_arrival_departure.sql`):**
  - Add `arrival_time`, `departure_time`, `early_departure`, `late_arrival`, and `UNMARKED` UI state (never auto-converting unmarked students to absent).
  - Add student search inside the attendance register + optional Arrival/Departure WhatsApp notification toggles with duplicate-alert suppression.
- **Staff Edit & Schedule Verification:**
  - Allow Admin to edit existing staff details/subjects directly in `TutorManagementView` and enforce tutor schedule conflict checks across batch creation/updates.

### Sprint F3 — Daily Study Module: Unified Model + Message NLP + Voice Entry (2 weeks)
- **Common Structured Data Model (`V20__daily_study_structured.sql`):**
  - Upgrade Daily Study records to store `input_method` (`MESSAGE`, `SCANNER`, `VOICE`, `MANUAL`), `verification_status` (`DRAFT`, `NEEDS_REVIEW`, `VERIFIED`), `notification_status`, and structured `daily_study_activities` rows (`subject`, `topic`, `quantity`, `unit`, `correct_answers`, `assigned_quantity`) supporting `sums`, `questions`, `chapters`, `pages`, `exercises`, `topics`, `problems`, `worksheets`, `lessons`, and custom units—never combining incompatible units or inventing unstated values.
- **Method 1 — Message-Based Entry (`DailyStudyParserService.java`):**
  - Chat-style entry box accepting multi-student, multi-subject natural language in English, Tamil, and Tanglish (`"Subarshan completed 20 sums in Algebra and 10 sums in Trigonometry..."`).
  - AI-assisted structured extraction + deterministic validation + ambiguous-name selector + editable preview table + manual fallback + inbound tutor WhatsApp Daily Study draft capture (requiring web verification before parent send).
- **Method 3 — Voice-Based Entry:**
  - Browser audio recorder (record, pause, resume, stop, retry) with Web Speech / backend Gemini Audio transcription supporting English, Tamil, and Tanglish -> editable transcript -> shared structured extractor -> verification table.
- **Parent Notification Preview:**
  - Combine a student's verified daily activities into one clean WhatsApp update in the parent's preferred language (`en`, `ta`, `tanglish`) with exact preview before sending.

### Sprint F4 — Daily Study Scanner Upgrade (Multi-Page Handwritten OCR) (1–2 weeks)
- **Multi-Page & Image Quality Pipeline:**
  - Support JPEG, PNG, WEBP, and multi-page PDF uploads + mobile camera capture.
  - Client-side rotation & crop canvas before upload + server-side SHA-256 duplicate-image upload guard and duplicate-record detection.
  - Highlight uncertain/low-confidence fields, unmatched students, ambiguous names, and invalid quantities in the side-by-side desktop review UI (document left, editable rows right) and mobile card flow with sticky confirm button.
  - Provide a downloadable printable **Daily Study Register PDF Template** with fixed columns.

### Sprint F5 — Homework, Syllabus & Rule-Based Early-Warning Alerts (2 weeks)
- **Homework Module (`V21__homework_and_syllabus.sql`):**
  - Assign homework to a batch or individual students with due dates, completion statuses (`ASSIGNED`, `COMPLETED`, `PARTIALLY_COMPLETED`, `PENDING`, `OVERDUE`), tutor remarks, and optional parent WhatsApp updates.
- **Syllabus Module:**
  - Support `Tamil Nadu State Board`, `CBSE`, `ICSE`, and `Custom` syllabi with subjects, chapters, topics, completion dates, revision sessions, and completion percentage tracking.
- **Rule-Based Early-Warning Alerts (`EarlyWarningService.java`):**
  - Configurable Admin thresholds for: continuous absence, repeated late arrivals, repeated incomplete homework, and declining comparable test marks. Displayed privately to Admin & assigned tutors (strictly deterministic, zero AI weakness labeling).

### Sprint F6 — Fee Reminder Automation & WhatsApp Parent Chatbot (2 weeks)
- **Fee Reminder Schedule & Controls (`V22__fee_controls_and_chatbot.sql`):**
  - Implement exact automated schedule in `Asia/Kolkata`: `-2 days`, `due date`, `+2 days`, and `every 2 days thereafter` while unpaid.
  - Add configurable max reminder limits, quiet hours, due-date extensions, manual pause toggle per student/invoice, immediate stop on full payment, and outstanding-balance-only text for partial payments.
- **WhatsApp Parent Chatbot (`ParentChatbotService.java`):**
  - Handle inbound messages from Meta Cloud API webhook & Baileys QR bridge (`whatsapp-bridge` inbound forwarder).
  - Verify guardian phone, support parents with multiple children (child selector), and handle commands: `Attendance`, `Fees`, `Homework`, `Today's Study`, `Monthly Report`, `Exam Results`, `Timetable`, `Leave Request`, `Meeting Request`, `Contact Tutor`.
  - Support human handover to tuition staff, `STOP`/opt-out handling, and optional Tamil voice audio summaries.

### Sprint F7 — Meetings, Staff Activity, Business Analytics & Branded Monthly PDFs (2 weeks)
- **Announcements & Meetings (`V23__meetings_expenses_reports.sql`):**
  - Promote Announcements to dedicated page with `Holiday`, `Class Cancellation`, `Timing Change`, `Special Class`, `Exam Schedule`, `Emergency`, and `Staff` scopes.
  - Build Parent Meetings workflow: parent request (via chatbot/admin), approve/reject/reschedule, tutor availability slots, private meeting notes, and WhatsApp reminders.
- **Staff Activity & Business Analytics:**
  - Staff Activity screen (classes conducted, attendance/daily study submitted vs pending, homework reviewed, exam updates, syllabus progress).
  - Expenses & Staff Salaries ledger + Admin-only Business Analytics (admissions, withdrawals, expected vs collected revenue, outstanding fees, salaries, operational expenses, operating profit, downloadable CSV/XLSX/PDF).
- **Branded Tamil-Safe Monthly PDF Reports (`PdfReportExporter.java`):**
  - Bundle `NotoSansTamil` + `Inter` TTF fonts so Tamil text renders accurately inside PDFs.
  - Build comprehensive Monthly Student Report (centre logo/name, attendance dates & stats, Daily Study subject/topic history & sums/questions/chapters totals, homework completion, exam results, tutor remarks, next month's goals) in parent's preferred language, with single & batch generation, scheduled monthly runs, and WhatsApp PDF delivery tracking.

### Sprint F8 — Offline Sync Queue, Full Test Matrix & Production Readiness (1–2 weeks)
- **Offline Support (`frontend/src/offline/`):**
  - Persist offline drafts in IndexedDB for Attendance marking, Daily Study drafts, and Homework completion.
  - Show online/offline indicator, pending sync count, automatic retry with exponential backoff, duplicate-prevention idempotency keys, conflict resolution, and sync history.
  - Suppress outdated attendance alerts if a later correction supersedes an offline mark before sync.
- **Verification & Final Documentation:**
  - Fix Java 26 Mockito agent configuration in `backend/pom.xml` so all unit + integration tests run cleanly.
  - Test all 30 scenarios from Phase 25 and audit every page across `360px`, `390px`, `430px`, `768px`, `1024px`, `1440px`, and `1920px`.
  - Deliver final `README.md`, schema & API docs, WhatsApp & AI/OCR setup guides, migration guide, and QA testing report.
