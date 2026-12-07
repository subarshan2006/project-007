import React from 'react';
import {
  Building2,
  Users,
  CalendarDays,
  CheckSquare,
  MessageSquare,
  Wallet,
  BarChart3,
  BookOpen,
  Settings,
} from 'lucide-react';
import { useWorkspaceMode } from '../shared/theme/ModeContext';
import { ModeSwitcher } from '../shared/ui/ModeSwitcher';

interface NavItem {
  label: string;
  icon: React.ComponentType<{ className?: string }>;
  sprint: string;
}

const ADMIN_NAV: NavItem[] = [
  { label: 'Centre Overview', icon: Building2, sprint: 'S4' },
  { label: 'Students & Guardians', icon: Users, sprint: 'S2' },
  { label: 'Batches & Timetable', icon: CalendarDays, sprint: 'S3' },
  { label: 'Attendance', icon: CheckSquare, sprint: 'S5' },
  { label: 'WhatsApp Logs', icon: MessageSquare, sprint: 'S6' },
  { label: 'Fees & Payments', icon: Wallet, sprint: 'S7' },
  { label: 'Reports & Exports', icon: BarChart3, sprint: 'S8' },
  { label: 'Academics & AI', icon: BookOpen, sprint: 'S9' },
  { label: 'Centre Settings', icon: Settings, sprint: 'S1' },
];

const TUTOR_NAV: NavItem[] = [
  { label: 'My Classes Today', icon: CalendarDays, sprint: 'S4' },
  { label: 'Assigned Batches', icon: Users, sprint: 'S3' },
  { label: 'Mark Attendance', icon: CheckSquare, sprint: 'S5' },
  { label: 'Tests & Remarks', icon: BookOpen, sprint: 'S9' },
  { label: 'Batch Reports', icon: BarChart3, sprint: 'S8' },
];

export function AppShell({ children }: { children: React.ReactNode }) {
  const { mode } = useWorkspaceMode();
  const isAdmin = mode === 'admin';
  const navItems = isAdmin ? ADMIN_NAV : TUTOR_NAV;

  return (
    <div className="min-h-screen flex flex-col lg:flex-row bg-[var(--tf-bg-canvas)]">
      {/* Navigation Rail: Deep Navy in Admin Mode, Light Cerulean Accent in Tutor Mode */}
      <aside
        aria-label="Primary navigation"
        className={`w-full lg:w-64 shrink-0 border-b lg:border-b-0 lg:border-r transition-colors ${
          isAdmin
            ? 'bg-[var(--tf-navy-900)] border-[var(--tf-navy-800)] text-white'
            : 'bg-white border-[var(--tf-border-subtle)] text-[var(--tf-text-primary)] border-t-4 border-t-[var(--tf-sky-600)]'
        }`}
      >
        <div className="flex items-center justify-between px-5 py-4 border-b border-current/10">
          <div>
            <div className="text-lg font-bold tracking-tight">TutorFlow</div>
            <div
              className={`text-xs ${
                isAdmin ? 'text-[var(--tf-blue-200)]' : 'text-[var(--tf-sky-700)] font-medium'
              }`}
            >
              {isAdmin ? 'Centre Workspace • Admin' : 'Teaching Focus • Tutor'}
            </div>
          </div>
        </div>

        <nav className="p-3 flex lg:flex-col gap-1 overflow-x-auto">
          {navItems.map((item, idx) => {
            const Icon = item.icon;
            const active = idx === 0;
            return (
              <button
                key={item.label}
                type="button"
                className={`flex items-center justify-between gap-3 rounded-lg px-3 py-2 text-sm font-medium whitespace-nowrap transition-colors ${
                  isAdmin
                    ? active
                      ? 'bg-[var(--tf-navy-800)] text-[var(--tf-blue-200)]'
                      : 'text-slate-300 hover:bg-[var(--tf-navy-850)] hover:text-white'
                    : active
                      ? 'bg-[var(--tf-sky-50)] text-[var(--tf-sky-700)]'
                      : 'text-[var(--tf-text-secondary)] hover:bg-[var(--tf-bg-subtle)] hover:text-[var(--tf-text-primary)]'
                }`}
              >
                <span className="inline-flex items-center gap-2.5">
                  <Icon className="h-4 w-4 shrink-0" />
                  {item.label}
                </span>
                <span
                  className={`text-[10px] font-semibold px-1.5 py-0.5 rounded ${
                    isAdmin
                      ? 'bg-white/10 text-[var(--tf-blue-200)]'
                      : 'bg-[var(--tf-sky-100)] text-[var(--tf-sky-800)]'
                  }`}
                >
                  {item.sprint}
                </span>
              </button>
            );
          })}
        </nav>
      </aside>

      {/* Main Content Shell */}
      <div className="flex-1 flex flex-col min-w-0">
        <header
          className={`sticky top-0 z-10 flex flex-wrap items-center justify-between gap-4 border-b px-6 py-3.5 ${
            isAdmin
              ? 'bg-white border-[var(--tf-border-subtle)]'
              : 'bg-[var(--tf-sky-50)] border-[#BAE6FD]'
          }`}
        >
          <div className="flex items-center gap-3">
            <span
              className={`inline-flex items-center rounded-full px-3 py-1 text-xs font-bold tracking-wide ${
                isAdmin
                  ? 'bg-[var(--tf-navy-800)] text-white'
                  : 'bg-[var(--tf-sky-100)] text-[var(--tf-sky-800)]'
              }`}
            >
              {isAdmin ? 'ADMIN MODE • Centre-Wide' : 'TUTOR MODE • Assigned Only'}
            </span>
            <span className="text-xs text-[var(--tf-text-secondary)]">
              Sprint 0 Foundation Baseline
            </span>
          </div>

          <ModeSwitcher />
        </header>

        <main className="flex-1 p-6 max-w-6xl w-full mx-auto">{children}</main>
      </div>
    </div>
  );
}
