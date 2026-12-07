# TutorFlow — Blue Color System & UI Theme Plan

**Source Baseline:** `TutorFlow_Complete_Sprint_Plan.pdf` (v1.0)  
**Frontend Stack:** React + TypeScript + Tailwind CSS  
**Design Goal:** A calm, high-trust, light-first **Blue SaaS** interface inspired by the navy/steel-blue aesthetic of the TutorFlow specification, engineered for long daily sessions, unmistakable Admin vs. Tutor mode differentiation, WCAG 2.1 AA contrast compliance, and non-ambiguous domain states (attendance, WhatsApp delivery, fees, and AI review gates).

---

## 1. Color Architecture Principles

1. **Blue carries structure, navigation, primary actions, selection, and focus.** Never use primary blue for destructive actions, overdue debt, or student absences.
2. **Cool slate neutrals prevent visual glare.** Pairing `#FFFFFF` cards with a `#F8FAFC` cool canvas keeps dense student, timetable, and ledger tables readable.
3. **Admin Mode vs. Tutor Mode must be unmistakable in < 1 second.** Because a solo teacher can hold both Admin and Tutor permissions under one account (Sprint 4), switching modes changes the shell color accent (`Deep Navy + Royal Blue` vs. `Cerulean Sky + Crisp Light`) while preserving identical accessibility and layout grammar.
4. **Domain statuses use distinct semantic hues.** Present, Absent, Late, Leave, Paid, Overdue, and AI Drafts never compete with primary navigation blue.
5. **Every text/surface pair meets WCAG 2.1 AA** (≥ 4.5:1 for normal text, ≥ 3:1 for large text, icons, and focus borders — aligned with Section 6 Accessibility NFRs).

---

## 2. Core Blue & Neutral Palette

### 2.1 Brand & Shell Blues

| Token | Hex | Tailwind Equivalent | Usage |
| :--- | :--- | :--- | :--- |
| `--tf-navy-900` | `#0F2744` | Custom / `slate-900` navy | Admin Mode sidebar background, PDF report table headers, top brand bar |
| `--tf-navy-850` | `#132F4C` | Custom navy | Admin sidebar hover/elevated panel, modal/drawer dark header |
| `--tf-navy-800` | `#1E3A5F` | Custom navy | Section headings (`H1`/`H2`), PDF report subheaders, active sidebar item backdrop |
| `--tf-blue-700` | `#1D4ED8` | `blue-700` | Primary button hover, active links, Admin primary text highlights, table sort icons |
| `--tf-blue-600` | `#2563EB` | `blue-600` | **Primary Brand CTA** (`Save`, `Finalize Attendance`, `Create Batch`), focus rings |
| `--tf-blue-500` | `#3B82F6` | `blue-500` | Chart primary series, progress bars, subtle active borders |
| `--tf-blue-200` | `#BFDBFE` | `blue-200` | Active nav text/icons on `--tf-navy-900`, subtle card divider accents |
| `--tf-blue-100` | `#DBEAFE` | `blue-100` | Selected table row highlight, active tab pill fill, focus halo |
| `--tf-blue-50` | `#EFF6FF` | `blue-50` | Zebra table alternate tint, selected list item surface, info callout background |

### 2.2 Tutor Mode Blues (Calm Cerulean Accent)

| Token | Hex | Tailwind Equivalent | Usage |
| :--- | :--- | :--- | :--- |
| `--tf-sky-800` | `#075985` | `sky-800` | Tutor Mode badge text, assigned-batch header label |
| `--tf-sky-700` | `#0369A1` | `sky-700` | **Tutor Mode Primary CTA** (`Mark Attendance`, `Save Remarks`), Tutor active nav text |
| `--tf-sky-600` | `#0284C7` | `sky-600` | Tutor Mode top accent stripe (3px), active tab indicator, icons on light backgrounds |
| `--tf-sky-100` | `#E0F2FE` | `sky-100` | `TUTOR MODE` pill background, `Leave` attendance badge |
| `--tf-sky-50` | `#F0F9FF` | `sky-50` | Tutor Mode workspace top bar tint, upcoming fee reminder surface |

### 2.3 Cool Slate Neutrals (Surfaces, Borders & Typography)

| Token | Hex | Tailwind Equivalent | Usage |
| :--- | :--- | :--- | :--- |
| `--tf-bg-canvas` | `#F8FAFC` | `slate-50` | Application page background |
| `--tf-bg-surface` | `#FFFFFF` | `white` | Cards, forms, modals, data table containers |
| `--tf-bg-subtle` | `#F1F5F9` | `slate-100` | Secondary button fill, table header background (light tables), disabled fields |
| `--tf-border-subtle` | `#E2E8F0` | `slate-200` | Card borders, table row dividers, sidebar dividers |
| `--tf-border-input` | `#CBD5E1` | `slate-300` | Form input borders, secondary button borders |
| `--tf-text-primary` | `#0F172A` | `slate-900` | Body copy, student names, currency totals |
| `--tf-text-secondary` | `#475569` | `slate-600` | Labels, timestamps, batch metadata, breadcrumbs |
| `--tf-text-muted` | `#64748B` | `slate-500` | Placeholders, empty-state helper text (use sparingly on white; 4.76:1) |

---

## 3. Admin Mode vs. Tutor Mode Visual Differentiation (Sprint 4)

Users who hold both Admin and Tutor permissions need instant spatial clarity when toggling modes:

| UI Element | Admin Mode (Centre-Wide Control) | Tutor Mode (Assigned Batches Focus) |
| :--- | :--- | :--- |
| **Navigation Shell** | Deep Navy (`#0F2744`) fixed left sidebar with `#BFDBFE` active item tint | Clean White (`#FFFFFF`) header/rail with 3px `#0284C7` top bar and `#F0F9FF` active nav fill |
| **Mode Badge** | Navy pill (`#1E3A5F` bg / `#FFFFFF` text): `ADMIN MODE • Centre-Wide` | Sky pill (`#E0F2FE` bg / `#075985` text): `TUTOR MODE • Assigned Only` |
| **Primary CTA** | `#2563EB` (`blue-600`), hover `#1D4ED8` (`blue-700`) | `#0369A1` (`sky-700`), hover `#075985` (`sky-800`) |
| **Tenant Indicator** | Always pinned next to mode switcher in header (`Centre Name • Timezone`) | Always pinned next to mode switcher in header (`Centre Name • Today's Classes`) |
| **Mode Switcher Control** | Segmented pill `[ Admin | Tutor ]` with active blue indicator & confirmation if unsaved attendance edits exist | Identical position; never changes login identity or bypasses server-side permissions |

---

## 4. Domain Semantic Colors (Harmonized with Blue)

To prevent visual confusion on dense operational screens (attendance grids, notification logs, fee ledgers, and AI summaries), semantic tokens follow strict status mappings:

### 4.1 Attendance Statuses (Sprint 5)

| State | Text Hex | Surface Hex | Border Hex | Notes |
| :--- | :--- | :--- | :--- | :--- |
| **Present** | `#166534` (`green-800`) | `#DCFCE7` (`green-100`) | `#86EFAC` | Default bulk-mark target |
| **Absent** | `#991B1B` (`red-800`) | `#FEE2E2` (`red-100`) | `#FCA5A5` | Triggers WhatsApp alert after finalization |
| **Late** | `#92400E` (`amber-800`) | `#FEF3C7` (`amber-100`) | `#FCD34D` | Distinct from Absent & Present |
| **Leave** | `#075985` (`sky-800`) | `#E0F2FE` (`sky-100`) | `#7DD3FC` | Approved excused absence |
| **Finalized Lock** | `#1E40AF` (`blue-800`) | `#DBEAFE` (`blue-100`) | `#93C5FD` | Indicates attendance is committed & audited |

### 4.2 WhatsApp Notification States (Sprint 6)

| State | Text Hex | Surface Hex | Visual Cue |
| :--- | :--- | :--- | :--- |
| **Pending / Queued** | `#475569` (`slate-600`) | `#F1F5F9` (`slate-100`) | Clock icon |
| **Sent / Delivered** | `#075985` (`sky-800`) | `#E0F2FE` (`sky-100`) | Double check (sky blue) |
| **Read** | `#1D4ED8` (`blue-700`) | `#DBEAFE` (`blue-100`) | Double check (cobalt blue) |
| **Failed (Retry/Alert)** | `#991B1B` (`red-800`) | `#FEE2E2` (`red-100`) | Alert icon + visible retry reason |
| **Cancelled / No Consent** | `#64748B` (`slate-500`) | `#F1F5F9` (`slate-100`) | Muted slash icon |

### 4.3 Fee & Payment States (Sprint 7)

| State | Text Hex | Surface Hex | Notes |
| :--- | :--- | :--- | :--- |
| **Paid / Settled** | `#166534` (`green-800`) | `#DCFCE7` (`green-100`) | Excluded from payment reminders |
| **Partial Payment** | `#1E40AF` (`blue-800`) | `#DBEAFE` (`blue-100`) | Shows remaining balance in `#0F172A` |
| **Upcoming / Due** | `#0369A1` (`sky-700`) | `#F0F9FF` (`sky-50`) | Active open invoice before due date |
| **Overdue** | `#991B1B` (`red-800`) | `#FEE2E2` (`red-100`) | Highlighted in Admin finance & reminders |
| **Waived / Reversed / Adjusted** | `#4338CA` (`indigo-700`) | `#E0E7FF` (`indigo-100`) | Auditable adjustment entry |

### 4.4 AI-Assisted Academic Summaries (Sprint 9)

Per Section 9 acceptance criteria, **AI output must be clearly marked and require human approval before parent delivery**:
- **AI Draft Banner / Card:** Background `#EEF2FF` (`indigo-50`), dashed border `#818CF8` (`indigo-400`), badge `#4338CA` on `#E0E7FF` labeled `AI Draft • Review Required`.
- **Approved by Tutor:** Transitions cleanly to standard surface `#FFFFFF` with solid `#BFDBFE` border and `#1D4ED8` on `#DBEAFE` badge labeled `Tutor Approved`.

---

## 5. Reports, Charts & Export Styling (Sprint 8)

### 5.1 Chart Series Palette (Blue-Anchored, Colorblind-Safe)

Use this ordered sequence for attendance trends, batch comparisons, and fee collection charts:
1. `#1E3A5F` — Deep Navy (Primary baseline / Billed amount)
2. `#2563EB` — Royal Blue (Collected amount / Attendance %)
3. `#0284C7` — Cerulean Sky (Secondary batch / Target)
4. `#0D9488` — Teal (Present count / On-time)
5. `#D97706` — Amber (Late / Partial / Discounts)
6. `#DC2626` — Crimson (Absent / Overdue / Refunds)

### 5.2 PDF & Excel Export Styling

Mirror the exact visual style of `TutorFlow_Complete_Sprint_Plan.pdf`:
- **Header Banner / Table Headers:** `#0F2744` background with `#FFFFFF` bold text
- **Section Titles:** `#1E3A5F` bold text
- **Zebra Striping:** Alternating `#FFFFFF` and `#F4F8FB` / `#EFF6FF` rows
- **Grid Borders:** `#CBD5E1` (1px hairline)

---

## 6. Verified WCAG 2.1 AA Contrast Matrix

All primary foreground/background pairings below were mathematically verified against WCAG 2.1 relative luminance formulas (minimum target `4.5:1` for normal text):

| Pairing | Foreground | Background | Verified Contrast | Status |
| :--- | :--- | :--- | :--- | :--- |
| Admin Primary Heading on White | `#0F2744` | `#FFFFFF` | **15.06:1** | AAA Pass |
| Admin Subheading on White | `#1E3A5F` | `#FFFFFF` | **11.50:1** | AAA Pass |
| Body Text on App Canvas | `#0F172A` | `#F8FAFC` | **17.06:1** | AAA Pass |
| Secondary Metadata on White | `#475569` | `#FFFFFF` | **7.58:1** | AAA Pass |
| Primary Button Text on Blue 600 | `#FFFFFF` | `#2563EB` | **5.17:1** | AA Pass |
| Primary Button Hover on Blue 700 | `#FFFFFF` | `#1D4ED8` | **6.70:1** | AA+ Pass |
| Link / Accent Text on Blue 50 | `#1E40AF` | `#EFF6FF` | **8.01:1** | AAA Pass |
| Tutor CTA Text on Sky 700 | `#FFFFFF` | `#0369A1` | **5.93:1** | AA+ Pass |
| Tutor Mode Pill (`sky-800` / `sky-100`) | `#075985` | `#E0F2FE` | **6.59:1** | AA+ Pass |
| Nav Text on Admin Navy Sidebar | `#BFDBFE` | `#0F2744` | **10.60:1** | AAA Pass |
| Present / Paid Badge | `#166534` | `#DCFCE7` | **6.49:1** | AA+ Pass |
| Absent / Overdue Badge | `#991B1B` | `#FEE2E2` | **6.80:1** | AA+ Pass |
| Late / Warning Badge | `#92400E` | `#FEF3C7` | **6.37:1** | AA+ Pass |
| AI Draft / Adjustment Badge | `#4338CA` | `#E0E7FF` | **6.41:1** | AA+ Pass |

> **Rule:** Never place `#FFFFFF` text on `#0284C7` (`sky-600`, only `4.10:1`) or lighter blues. Always use `#0369A1` (`sky-700`) or `#2563EB` (`blue-600`) or darker for white-text buttons.

---

## 7. Sprint 0 Implementation Starter (`src/styles/tokens.css`)

Drop these semantic CSS custom properties into the React + Tailwind CSS project during **Sprint 0** so all modules consume consistent blue tokens from day one:

```css
:root {
  /* Shell & Brand Blues */
  --tf-navy-900: #0F2744;
  --tf-navy-850: #132F4C;
  --tf-navy-800: #1E3A5F;
  --tf-blue-700: #1D4ED8;
  --tf-blue-600: #2563EB;
  --tf-blue-500: #3B82F6;
  --tf-blue-200: #BFDBFE;
  --tf-blue-100: #DBEAFE;
  --tf-blue-50:  #EFF6FF;

  /* Tutor Mode Accent */
  --tf-sky-800: #075985;
  --tf-sky-700: #0369A1;
  --tf-sky-600: #0284C7;
  --tf-sky-100: #E0F2FE;
  --tf-sky-50:  #F0F9FF;

  /* Cool Slate Neutrals */
  --tf-bg-canvas:    #F8FAFC;
  --tf-bg-surface:   #FFFFFF;
  --tf-bg-subtle:    #F1F5F9;
  --tf-border-subtle:#E2E8F0;
  --tf-border-input: #CBD5E1;
  --tf-text-primary: #0F172A;
  --tf-text-secondary:#475569;
  --tf-text-muted:   #64748B;

  /* Mode-scoped defaults (Admin Mode default) */
  --tf-mode-primary:       var(--tf-blue-600);
  --tf-mode-primary-hover: var(--tf-blue-700);
  --tf-mode-tint:          var(--tf-blue-50);
  --tf-mode-ring:          rgba(37, 99, 235, 0.35);
}

[data-mode="tutor"] {
  --tf-mode-primary:       var(--tf-sky-700);
  --tf-mode-primary-hover: var(--tf-sky-800);
  --tf-mode-tint:          var(--tf-sky-50);
  --tf-mode-ring:          rgba(3, 105, 161, 0.35);
}
```
