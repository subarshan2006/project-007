import React from 'react';
import {
  Building2,
  Users,
  UserCog,
  CalendarDays,
  CheckSquare,
  ClipboardList,
  MessageSquare,
  Wallet,
  BarChart3,
  BookOpen,
  Settings,
  LogOut,
} from 'lucide-react';
import { useAuth } from '../shared/auth/AuthContext';
import { useWorkspaceMode } from '../shared/theme/ModeContext';
import { ModeSwitcher } from '../shared/ui/ModeSwitcher';

export type NavSectionId =
  | 'overview'
  | 'tutors'
  | 'students'
  | 'batches'
  | 'attendance'
  | 'session-updates'
  | 'whatsapp'
  | 'fees'
  | 'reports'
  | 'academics'
  | 'settings';

export interface NavItem {
  id: NavSectionId;
  label: string;
  icon: React.ComponentType<{ className?: string }>;
  sprint: string;
  requiredAnyPermission?: string[];
}

export const ADMIN_NAV: NavItem[] = [
  { id: 'overview', label: 'Centre Overview', icon: Building2, sprint: 'S4' },
  {
    id: 'tutors',
    label: 'Tutors & Access',
    icon: UserCog,
    sprint: 'S4',
    requiredAnyPermission: ['USERS_MANAGE_TUTORS', 'CENTRE_MANAGE'],
  },
  { id: 'students', label: 'Students & Guardians', icon: Users, sprint: 'S2' },
  { id: 'batches', label: 'Batches & Timetable', icon: CalendarDays, sprint: 'S3' },
  { id: 'attendance', label: 'Attendance', icon: CheckSquare, sprint: 'S5' },
  {
    id: 'session-updates',
    label: 'Session Updates',
    icon: ClipboardList,
    sprint: 'S15',
    requiredAnyPermission: ['ACADEMICS_MANAGE', 'ATTENDANCE_MARK', 'BATCH_VIEW_ALL', 'BATCH_VIEW_ASSIGNED'],
  },
  {
    id: 'whatsapp',
    label: 'WhatsApp Logs',
    icon: MessageSquare,
    sprint: 'S6',
    requiredAnyPermission: ['CENTRE_MANAGE', 'SETTINGS_MANAGE', 'ATTENDANCE_VIEW_ALL'],
  },
  {
    id: 'fees',
    label: 'Fees & Payments',
    icon: Wallet,
    sprint: 'S7',
    requiredAnyPermission: ['FEES_VIEW_ALL', 'FEES_MANAGE', 'PAYMENT_RECORD', 'PAYMENT_ADJUST'],
  },
  {
    id: 'reports',
    label: 'Reports & Exports',
    icon: BarChart3,
    sprint: 'S8',
    requiredAnyPermission: ['REPORTS_VIEW_ALL', 'REPORTS_VIEW_ASSIGNED'],
  },
  {
    id: 'academics',
    label: 'Academics & AI',
    icon: BookOpen,
    sprint: 'S9',
    requiredAnyPermission: ['ACADEMICS_MANAGE', 'ACADEMICS_APPROVE_AI', 'BATCH_VIEW_ALL', 'BATCH_VIEW_ASSIGNED'],
  },
  {
    id: 'settings',
    label: 'Centre Settings',
    icon: Settings,
    sprint: 'S1',
    requiredAnyPermission: ['CENTRE_MANAGE', 'SETTINGS_MANAGE'],
  },
];

export const TUTOR_NAV: NavItem[] = [
  { id: 'overview', label: 'My Classes Today', icon: CalendarDays, sprint: 'S4' },
  {
    id: 'batches',
    label: 'Assigned Batches',
    icon: Users,
    sprint: 'S3',
    requiredAnyPermission: ['BATCH_VIEW_ASSIGNED', 'BATCH_VIEW_ALL'],
  },
  {
    id: 'students',
    label: 'My Students',
    icon: Users,
    sprint: 'S2',
    requiredAnyPermission: ['STUDENT_VIEW_ASSIGNED', 'STUDENT_VIEW_ALL', 'STUDENT_REGISTER'],
  },
  { id: 'attendance', label: 'Mark Attendance', icon: CheckSquare, sprint: 'S5' },
  {
    id: 'session-updates',
    label: 'Session Updates',
    icon: ClipboardList,
    sprint: 'S15',
    requiredAnyPermission: ['ACADEMICS_MANAGE', 'ATTENDANCE_MARK', 'BATCH_VIEW_ASSIGNED', 'BATCH_VIEW_ALL'],
  },
  {
    id: 'fees',
    label: 'Collect Fees',
    icon: Wallet,
    sprint: 'S7',
    requiredAnyPermission: ['FEES_VIEW_ALL', 'FEES_MANAGE', 'PAYMENT_RECORD', 'PAYMENT_ADJUST'],
  },
  {
    id: 'academics',
    label: 'Tests & Remarks',
    icon: BookOpen,
    sprint: 'S9',
    requiredAnyPermission: ['ACADEMICS_MANAGE', 'ACADEMICS_APPROVE_AI', 'BATCH_VIEW_ASSIGNED', 'BATCH_VIEW_ALL'],
  },
  {
    id: 'reports',
    label: 'Batch Reports',
    icon: BarChart3,
    sprint: 'S8',
    requiredAnyPermission: ['REPORTS_VIEW_ALL', 'REPORTS_VIEW_ASSIGNED'],
  },
];

export function AppShell({
  activeSection,
  onSelectSection,
  children,
}: {
  activeSection: NavSectionId;
  onSelectSection: (section: NavSectionId) => void;
  children: React.ReactNode;
}) {
  const { mode } = useWorkspaceMode();
  const { user, centre, hasAnyPermission, signOut } = useAuth();
  const isAdmin = mode === 'admin';
  const rawNav = isAdmin ? ADMIN_NAV : TUTOR_NAV;
  const navItems = rawNav.filter((item) => {
    if (!item.requiredAnyPermission || item.requiredAnyPermission.length === 0) {
      return true;
    }
    return hasAnyPermission(...item.requiredAnyPermission);
  });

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
          {navItems.map((item) => {
            const Icon = item.icon;
            const active = item.id === activeSection;
            return (
              <button
                key={item.label}
                type="button"
                onClick={() => onSelectSection(item.id)}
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
                  <Icon className="h-4 w-4 shrink-0" aria-hidden="true" />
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
          <div className="flex flex-wrap items-center gap-3">
            <span
              className={`inline-flex items-center rounded-full px-3 py-1 text-xs font-bold tracking-wide ${
                isAdmin
                  ? 'bg-[var(--tf-navy-800)] text-white'
                  : 'bg-[var(--tf-sky-100)] text-[var(--tf-sky-800)]'
              }`}
            >
              {isAdmin ? 'ADMIN MODE • Centre-Wide' : 'TUTOR MODE • Assigned Only'}
            </span>
            {centre && (
              <span className="text-xs font-semibold text-[var(--tf-text-primary)]">
                {centre.name} • {centre.timezone}
              </span>
            )}
          </div>

          <div className="flex flex-wrap items-center gap-3">
            <ModeSwitcher />
            {user && (
              <button
                type="button"
                onClick={() => void signOut()}
                className="inline-flex items-center gap-1.5 rounded-lg border border-[var(--tf-border-input)] bg-white px-3 py-1.5 text-xs font-semibold text-[var(--tf-text-primary)] hover:bg-[var(--tf-bg-subtle)]"
              >
                <LogOut className="h-3.5 w-3.5" aria-hidden="true" />
                Sign Out
              </button>
            )}
          </div>
        </header>

        <main className="flex-1 p-6 max-w-6xl w-full mx-auto">{children}</main>
      </div>
    </div>
  );
}
