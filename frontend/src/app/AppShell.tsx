import React, { useEffect, useMemo, useRef, useState } from 'react';
import {
  BarChart3,
  Bell,
  BookMarked,
  BookOpen,
  BookOpenCheck,
  Building2,
  CalendarClock,
  CalendarDays,
  CheckSquare,
  ChevronDown,
  ClipboardList,
  GraduationCap,
  Home,
  LineChart,
  LogOut,
  Megaphone,
  Menu,
  MessageSquare,
  PanelLeftClose,
  PanelLeftOpen,
  Plus,
  Search,
  Settings,
  UserCog,
  Users,
  Wallet,
  X,
} from 'lucide-react';
import { fetchStudents, type StudentDto } from '../features/students/studentsApi';
import { useAuth } from '../shared/auth/AuthContext';
import { OfflineSyncBar } from '../shared/offline/OfflineSyncBar';
import { useWorkspaceMode } from '../shared/theme/ModeContext';
import { ModeSwitcher } from '../shared/ui/ModeSwitcher';

export type NavSectionId =
  | 'overview'
  | 'tutors'
  | 'students'
  | 'batches'
  | 'attendance'
  | 'session-updates'
  | 'homework'
  | 'syllabus'
  | 'whatsapp'
  | 'fees'
  | 'reports'
  | 'announcements'
  | 'meetings'
  | 'analytics'
  | 'academics'
  | 'settings';

export type NavGroupId = 'MAIN' | 'ACADEMICS' | 'MANAGEMENT' | 'SYSTEM';

export interface NavItem {
  id: NavSectionId;
  label: string;
  group: NavGroupId;
  icon: React.ComponentType<{ className?: string }>;
  requiredAnyPermission?: string[];
}

export const NAV_GROUP_ORDER: NavGroupId[] = ['MAIN', 'ACADEMICS', 'MANAGEMENT', 'SYSTEM'];

export const ADMIN_NAV: NavItem[] = [
  { id: 'overview', label: 'Centre Overview', group: 'MAIN', icon: Building2 },
  { id: 'students', label: 'Students & Guardians', group: 'MAIN', icon: Users },
  {
    id: 'tutors',
    label: 'Tutors & Access',
    group: 'MAIN',
    icon: UserCog,
    requiredAnyPermission: ['USERS_MANAGE_TUTORS', 'CENTRE_MANAGE'],
  },
  { id: 'batches', label: 'Batches & Timetable', group: 'MAIN', icon: CalendarDays },

  { id: 'attendance', label: 'Attendance', group: 'ACADEMICS', icon: CheckSquare },
  {
    id: 'session-updates',
    label: 'Daily Study',
    group: 'ACADEMICS',
    icon: ClipboardList,
    requiredAnyPermission: ['ACADEMICS_MANAGE', 'ATTENDANCE_MARK', 'BATCH_VIEW_ALL', 'BATCH_VIEW_ASSIGNED'],
  },
  {
    id: 'homework',
    label: 'Homework',
    group: 'ACADEMICS',
    icon: BookOpenCheck,
    requiredAnyPermission: ['ACADEMICS_MANAGE', 'ATTENDANCE_MARK', 'BATCH_VIEW_ALL', 'BATCH_VIEW_ASSIGNED'],
  },
  {
    id: 'academics',
    label: 'Examinations & Remarks',
    group: 'ACADEMICS',
    icon: BookOpen,
    requiredAnyPermission: ['ACADEMICS_MANAGE', 'ACADEMICS_APPROVE_AI', 'BATCH_VIEW_ALL', 'BATCH_VIEW_ASSIGNED'],
  },
  {
    id: 'syllabus',
    label: 'Syllabus',
    group: 'ACADEMICS',
    icon: BookMarked,
    requiredAnyPermission: ['ACADEMICS_MANAGE', 'ATTENDANCE_MARK', 'BATCH_VIEW_ALL', 'BATCH_VIEW_ASSIGNED'],
  },

  {
    id: 'fees',
    label: 'Fees & Payments',
    group: 'MANAGEMENT',
    icon: Wallet,
    requiredAnyPermission: ['FEES_VIEW_ALL', 'FEES_MANAGE', 'PAYMENT_RECORD', 'PAYMENT_ADJUST'],
  },
  {
    id: 'reports',
    label: 'Reports & Exports',
    group: 'MANAGEMENT',
    icon: BarChart3,
    requiredAnyPermission: ['REPORTS_VIEW_ALL', 'REPORTS_VIEW_ASSIGNED'],
  },
  {
    id: 'announcements',
    label: 'Announcements',
    group: 'MANAGEMENT',
    icon: Megaphone,
    requiredAnyPermission: ['ACADEMICS_MANAGE', 'CENTRE_MANAGE'],
  },
  {
    id: 'whatsapp',
    label: 'WhatsApp Logs',
    group: 'MANAGEMENT',
    icon: MessageSquare,
    requiredAnyPermission: ['CENTRE_MANAGE', 'SETTINGS_MANAGE', 'ATTENDANCE_VIEW_ALL'],
  },
  {
    id: 'meetings',
    label: 'Meetings',
    group: 'MANAGEMENT',
    icon: CalendarClock,
    requiredAnyPermission: ['ACADEMICS_MANAGE', 'ATTENDANCE_MARK', 'CENTRE_MANAGE'],
  },
  {
    id: 'analytics',
    label: 'Business Analytics',
    group: 'MANAGEMENT',
    icon: LineChart,
    requiredAnyPermission: ['CENTRE_MANAGE', 'FEES_MANAGE'],
  },

  {
    id: 'settings',
    label: 'Centre Settings',
    group: 'SYSTEM',
    icon: Settings,
    requiredAnyPermission: ['CENTRE_MANAGE', 'SETTINGS_MANAGE'],
  },
];

export const TUTOR_NAV: NavItem[] = [
  { id: 'overview', label: 'My Classes Today', group: 'MAIN', icon: CalendarDays },
  {
    id: 'students',
    label: 'My Students',
    group: 'MAIN',
    icon: Users,
    requiredAnyPermission: ['STUDENT_VIEW_ASSIGNED', 'STUDENT_VIEW_ALL', 'STUDENT_REGISTER'],
  },
  {
    id: 'batches',
    label: 'Assigned Batches',
    group: 'MAIN',
    icon: GraduationCap,
    requiredAnyPermission: ['BATCH_VIEW_ASSIGNED', 'BATCH_VIEW_ALL'],
  },

  { id: 'attendance', label: 'Mark Attendance', group: 'ACADEMICS', icon: CheckSquare },
  {
    id: 'session-updates',
    label: 'Daily Study',
    group: 'ACADEMICS',
    icon: ClipboardList,
    requiredAnyPermission: ['ACADEMICS_MANAGE', 'ATTENDANCE_MARK', 'BATCH_VIEW_ASSIGNED', 'BATCH_VIEW_ALL'],
  },
  {
    id: 'homework',
    label: 'Homework',
    group: 'ACADEMICS',
    icon: BookOpenCheck,
    requiredAnyPermission: ['ACADEMICS_MANAGE', 'ATTENDANCE_MARK', 'BATCH_VIEW_ASSIGNED', 'BATCH_VIEW_ALL'],
  },
  {
    id: 'academics',
    label: 'Tests & Remarks',
    group: 'ACADEMICS',
    icon: BookOpen,
    requiredAnyPermission: ['ACADEMICS_MANAGE', 'ACADEMICS_APPROVE_AI', 'BATCH_VIEW_ASSIGNED', 'BATCH_VIEW_ALL'],
  },
  {
    id: 'syllabus',
    label: 'Syllabus',
    group: 'ACADEMICS',
    icon: BookMarked,
    requiredAnyPermission: ['ACADEMICS_MANAGE', 'ATTENDANCE_MARK', 'BATCH_VIEW_ASSIGNED', 'BATCH_VIEW_ALL'],
  },

  {
    id: 'fees',
    label: 'Collect Fees',
    group: 'MANAGEMENT',
    icon: Wallet,
    requiredAnyPermission: ['FEES_VIEW_ALL', 'FEES_MANAGE', 'PAYMENT_RECORD', 'PAYMENT_ADJUST'],
  },
  {
    id: 'reports',
    label: 'Batch Reports',
    group: 'MANAGEMENT',
    icon: BarChart3,
    requiredAnyPermission: ['REPORTS_VIEW_ALL', 'REPORTS_VIEW_ASSIGNED'],
  },
  {
    id: 'meetings',
    label: 'Meetings',
    group: 'MANAGEMENT',
    icon: CalendarClock,
    requiredAnyPermission: ['ACADEMICS_MANAGE', 'ATTENDANCE_MARK', 'CENTRE_MANAGE'],
  },
];

const SIDEBAR_COLLAPSE_KEY = 'tutorflow.sidebar.collapsed.v1';

function formatCentreToday(timezone: string | undefined): string {
  try {
    return new Intl.DateTimeFormat('en-IN', {
      weekday: 'short',
      day: '2-digit',
      month: 'short',
      year: 'numeric',
      timeZone: timezone || 'Asia/Kolkata',
    }).format(new Date());
  } catch {
    return new Date().toISOString().slice(0, 10);
  }
}

export function AppShell({
  activeSection,
  onSelectSection,
  onOpenStudentProfile,
  children,
}: {
  activeSection: NavSectionId;
  onSelectSection: (section: NavSectionId) => void;
  onOpenStudentProfile?: (studentId: string) => void;
  children: React.ReactNode;
}) {
  const { mode } = useWorkspaceMode();
  const { user, centre, hasAnyPermission, signOut } = useAuth();
  const isAdmin = mode === 'admin';
  const rawNav = isAdmin ? ADMIN_NAV : TUTOR_NAV;

  const navItems = useMemo(
    () =>
      rawNav.filter((item) => {
        if (!item.requiredAnyPermission || item.requiredAnyPermission.length === 0) {
          return true;
        }
        return hasAnyPermission(...item.requiredAnyPermission);
      }),
    [rawNav, hasAnyPermission]
  );

  const groupedNav = useMemo(() => {
    return NAV_GROUP_ORDER.map((group) => ({
      group,
      items: navItems.filter((item) => item.group === group),
    })).filter((entry) => entry.items.length > 0);
  }, [navItems]);

  const [collapsed, setCollapsed] = useState<boolean>(() => {
    try {
      return window.localStorage.getItem(SIDEBAR_COLLAPSE_KEY) === 'true';
    } catch {
      return false;
    }
  });

  const [mobileMoreOpen, setMobileMoreOpen] = useState(false);
  const [quickActionsOpen, setQuickActionsOpen] = useState(false);
  const [notifOpen, setNotifOpen] = useState(false);

  // Global Student Search
  const [searchQuery, setSearchQuery] = useState('');
  const [searchResults, setSearchResults] = useState<StudentDto[]>([]);
  const [searchOpen, setSearchOpen] = useState(false);
  const [searching, setSearching] = useState(false);
  const searchInputRef = useRef<HTMLInputElement>(null);
  const searchBoxRef = useRef<HTMLDivElement>(null);

  const activeNavItem = navItems.find((item) => item.id === activeSection);
  const currentPageTitle = activeNavItem?.label ?? 'TutorFlow Workspace';
  const formattedDate = useMemo(() => formatCentreToday(centre?.timezone), [centre?.timezone]);

  const toggleSidebar = () => {
    setCollapsed((prev) => {
      const next = !prev;
      try {
        window.localStorage.setItem(SIDEBAR_COLLAPSE_KEY, String(next));
      } catch {
        // Ignore storage restrictions
      }
      return next;
    });
  };

  useEffect(() => {
    const onKeyDown = (e: KeyboardEvent) => {
      if ((e.metaKey || e.ctrlKey) && e.key.toLowerCase() === 'k') {
        e.preventDefault();
        searchInputRef.current?.focus();
      } else if (e.key === 'Escape') {
        setSearchOpen(false);
        setQuickActionsOpen(false);
        setNotifOpen(false);
        setMobileMoreOpen(false);
      }
    };
    window.addEventListener('keydown', onKeyDown);
    return () => window.removeEventListener('keydown', onKeyDown);
  }, []);

  useEffect(() => {
    const onClickOutside = (e: MouseEvent) => {
      if (searchBoxRef.current && !searchBoxRef.current.contains(e.target as Node)) {
        setSearchOpen(false);
      }
    };
    document.addEventListener('mousedown', onClickOutside);
    return () => document.removeEventListener('mousedown', onClickOutside);
  }, []);

  useEffect(() => {
    const trimmed = searchQuery.trim();
    if (trimmed.length < 2) {
      setSearchResults([]);
      setSearching(false);
      return;
    }
    let active = true;
    const timer = window.setTimeout(async () => {
      setSearching(true);
      try {
        const res = await fetchStudents({
          query: trimmed,
          scope: isAdmin ? 'ALL' : 'ASSIGNED',
          page: 0,
          size: 6,
        });
        if (active) {
          setSearchResults(res.items);
          setSearchOpen(true);
        }
      } catch {
        if (active) setSearchResults([]);
      } finally {
        if (active) setSearching(false);
      }
    }, 220);
    return () => {
      active = false;
      window.clearTimeout(timer);
    };
  }, [searchQuery, isAdmin]);

  const navigateTo = (id: NavSectionId) => {
    onSelectSection(id);
    setMobileMoreOpen(false);
    setQuickActionsOpen(false);
    setNotifOpen(false);
  };

  const quickActions = useMemo(() => {
    const actions: Array<{ label: string; section: NavSectionId }> = [];
    if (navItems.some((i) => i.id === 'students')) {
      actions.push({ label: 'Manage / Add Student', section: 'students' });
    }
    if (navItems.some((i) => i.id === 'attendance')) {
      actions.push({ label: 'Mark Attendance', section: 'attendance' });
    }
    if (navItems.some((i) => i.id === 'session-updates')) {
      actions.push({ label: 'Enter Daily Study / Scan Sheet', section: 'session-updates' });
    }
    if (navItems.some((i) => i.id === 'fees')) {
      actions.push({ label: 'Record Fee Payment', section: 'fees' });
    }
    if (navItems.some((i) => i.id === 'academics')) {
      actions.push({ label: 'Schedule Test / Announcement', section: 'academics' });
    }
    return actions;
  }, [navItems]);

  return (
    <div className="min-h-screen flex bg-[#F8FAFC]">
      {/* Collapsible Grouped Desktop Sidebar */}
      <aside
        aria-label="Primary navigation"
        className={`hidden lg:flex flex-col shrink-0 border-r border-[#E2E8F0] bg-white transition-all duration-200 ${
          collapsed ? 'w-[76px]' : 'w-64'
        }`}
      >
        <div className="flex items-center justify-between gap-2 px-4 py-4 border-b border-[#E2E8F0]">
          {!collapsed && (
            <div className="min-w-0">
              <div className="flex items-center gap-2">
                <span className="inline-flex h-7 w-7 items-center justify-center rounded-lg bg-[#4F46E5] text-xs font-bold text-white shrink-0">
                  TF
                </span>
                <span className="text-base font-bold tracking-tight text-[#0F172A] truncate">
                  TutorFlow
                </span>
              </div>
              <div className="mt-0.5 text-[11px] font-medium text-[#64748B] truncate">
                {isAdmin ? 'Admin Control' : 'Tutor Workspace'}
              </div>
            </div>
          )}
          <button
            type="button"
            onClick={toggleSidebar}
            aria-label={collapsed ? 'Expand sidebar' : 'Collapse sidebar'}
            title={collapsed ? 'Expand sidebar' : 'Collapse sidebar'}
            className="rounded-lg p-1.5 text-[#64748B] hover:bg-[#F1F5F9] hover:text-[#0F172A] mx-auto"
          >
            {collapsed ? (
              <PanelLeftOpen className="h-4 w-4" aria-hidden="true" />
            ) : (
              <PanelLeftClose className="h-4 w-4" aria-hidden="true" />
            )}
          </button>
        </div>

        <nav className="flex-1 overflow-y-auto p-3 space-y-5">
          {groupedNav.map((grp) => (
            <div key={grp.group} className="space-y-1">
              {!collapsed && (
                <div className="px-3 text-[11px] font-semibold uppercase tracking-wider text-[#64748B]">
                  {grp.group}
                </div>
              )}
              <div className="space-y-0.5">
                {grp.items.map((item) => {
                  const Icon = item.icon;
                  const active = item.id === activeSection;
                  return (
                    <button
                      key={item.id}
                      type="button"
                      title={collapsed ? item.label : undefined}
                      onClick={() => navigateTo(item.id)}
                      className={`w-full flex items-center gap-3 rounded-lg px-3 py-2 text-sm font-medium transition-colors ${
                        collapsed ? 'justify-center' : 'justify-start'
                      } ${
                        active
                          ? 'bg-[#EEF2FF] text-[#4F46E5] font-semibold'
                          : 'text-[#475569] hover:bg-[#F8FAFC] hover:text-[#0F172A]'
                      }`}
                    >
                      <Icon className="h-4 w-4 shrink-0" aria-hidden="true" />
                      {!collapsed && <span className="truncate">{item.label}</span>}
                    </button>
                  );
                })}
              </div>
            </div>
          ))}
        </nav>

        {!collapsed && centre && (
          <div className="border-t border-[#E2E8F0] p-3 text-xs">
            <div className="rounded-lg bg-[#F8FAFC] border border-[#E2E8F0] px-3 py-2">
              <div className="font-semibold text-[#0F172A] truncate">{centre.name}</div>
              <div className="text-[11px] text-[#64748B] truncate">{centre.timezone}</div>
            </div>
          </div>
        )}
      </aside>

      {/* Main Content Shell */}
      <div className="flex-1 flex flex-col min-w-0">
        {/* Top Navigation Bar */}
        <header className="sticky top-0 z-20 border-b border-[#E2E8F0] bg-white/95 backdrop-blur-xs px-4 sm:px-6 py-3">
          <div className="flex flex-wrap items-center justify-between gap-3">
            {/* Left: Page Title & Centre Summary */}
            <div className="flex items-center gap-3 min-w-0">
              <button
                type="button"
                onClick={() => setMobileMoreOpen(true)}
                aria-label="Open navigation menu"
                className="lg:hidden rounded-lg border border-[#E2E8F0] p-2 text-[#475569] hover:bg-[#F8FAFC]"
              >
                <Menu className="h-4 w-4" aria-hidden="true" />
              </button>
              <div className="min-w-0">
                <div className="flex flex-wrap items-center gap-2">
                  <span className="text-base sm:text-lg font-bold text-[#0F172A] truncate">
                    {currentPageTitle}
                  </span>
                  <span
                    className={`inline-flex items-center rounded-full px-2.5 py-0.5 text-[11px] font-semibold ${
                      isAdmin
                        ? 'bg-[#0F172A] text-white'
                        : 'bg-[#EEF2FF] text-[#4F46E5] border border-[#C7D2FE]'
                    }`}
                  >
                    {isAdmin ? 'ADMIN MODE • Centre-Wide' : 'TUTOR MODE • Assigned Only'}
                  </span>
                </div>
                {centre && (
                  <div className="flex flex-wrap items-center gap-1.5 text-xs text-[#64748B]">
                    <span>
                      {centre.name} • {centre.timezone}
                    </span>
                    <span className="hidden sm:inline">• {formattedDate}</span>
                  </div>
                )}
              </div>
            </div>

            {/* Right: Search, Quick Actions, Notification Centre, Mode & Profile */}
            <div className="flex flex-wrap items-center gap-2 sm:gap-3">
              {/* Global Student Search */}
              <div ref={searchBoxRef} className="relative hidden sm:block w-56 md:w-64">
                <Search
                  className="pointer-events-none absolute left-3 top-2.5 h-3.5 w-3.5 text-[#64748B]"
                  aria-hidden="true"
                />
                <input
                  ref={searchInputRef}
                  type="search"
                  value={searchQuery}
                  onFocus={() => {
                    if (searchResults.length > 0) setSearchOpen(true);
                  }}
                  onChange={(e) => setSearchQuery(e.target.value)}
                  placeholder="Search students (⌘K)…"
                  aria-label="Global student search"
                  className="w-full min-h-[36px] rounded-lg border border-[#E2E8F0] bg-[#F8FAFC] pl-8 pr-3 py-1.5 text-xs text-[#0F172A] placeholder:text-[#94A3B8] focus:border-[#4F46E5] focus:bg-white focus:outline-none"
                />
                {searchOpen && (
                  <div className="absolute right-0 mt-1.5 w-72 rounded-xl border border-[#E2E8F0] bg-white shadow-xl z-40 overflow-hidden">
                    <div className="px-3 py-2 border-b border-[#E2E8F0] text-[11px] font-semibold text-[#64748B]">
                      {searching ? 'Searching students…' : `Matching Students (${searchResults.length})`}
                    </div>
                    {searchResults.length === 0 ? (
                      <div className="px-3 py-4 text-center text-xs text-[#64748B]">
                        No students matched &ldquo;{searchQuery}&rdquo;.
                      </div>
                    ) : (
                      <ul className="max-h-60 overflow-y-auto divide-y divide-[#E2E8F0]">
                        {searchResults.map((stu) => (
                          <li key={stu.id}>
                            <button
                              type="button"
                              onClick={() => {
                                setSearchOpen(false);
                                setSearchQuery('');
                                if (onOpenStudentProfile) {
                                  onOpenStudentProfile(stu.id);
                                } else {
                                  navigateTo('students');
                                }
                              }}
                              className="w-full px-3 py-2.5 text-left hover:bg-[#F8FAFC] flex items-center justify-between gap-2"
                            >
                              <div className="min-w-0">
                                <div className="text-xs font-semibold text-[#0F172A] truncate">
                                  {stu.fullName}
                                </div>
                                <div className="text-[11px] text-[#64748B] truncate">
                                  {stu.admissionNumber} • {stu.grade}
                                </div>
                              </div>
                              <span className="text-[10px] font-semibold text-[#4F46E5]">Open</span>
                            </button>
                          </li>
                        ))}
                      </ul>
                    )}
                  </div>
                )}
              </div>

              {/* Quick Actions Menu */}
              {quickActions.length > 0 && (
                <div className="relative">
                  <button
                    type="button"
                    onClick={() => {
                      setQuickActionsOpen((v) => !v);
                      setNotifOpen(false);
                    }}
                    className="inline-flex items-center gap-1 rounded-lg bg-[#4F46E5] px-3 py-1.5 text-xs font-semibold text-white hover:bg-[#4338CA]"
                  >
                    <Plus className="h-3.5 w-3.5" aria-hidden="true" />
                    <span className="hidden sm:inline">Quick Action</span>
                    <ChevronDown className="h-3 w-3" aria-hidden="true" />
                  </button>
                  {quickActionsOpen && (
                    <div className="absolute right-0 mt-1.5 w-56 rounded-xl border border-[#E2E8F0] bg-white shadow-xl z-40 p-1.5">
                      {quickActions.map((qa) => (
                        <button
                          key={qa.section}
                          type="button"
                          onClick={() => navigateTo(qa.section)}
                          className="w-full text-left rounded-lg px-3 py-2 text-xs font-medium text-[#0F172A] hover:bg-[#EEF2FF] hover:text-[#4F46E5]"
                        >
                          {qa.label}
                        </button>
                      ))}
                    </div>
                  )}
                </div>
              )}

              {/* Notification Centre Trigger */}
              <div className="relative">
                <button
                  type="button"
                  aria-label="Notification centre"
                  onClick={() => {
                    setNotifOpen((v) => !v);
                    setQuickActionsOpen(false);
                  }}
                  className="rounded-lg border border-[#E2E8F0] bg-white p-2 text-[#475569] hover:bg-[#F8FAFC] hover:text-[#0F172A]"
                >
                  <Bell className="h-4 w-4" aria-hidden="true" />
                </button>
                {notifOpen && (
                  <div className="absolute right-0 mt-1.5 w-64 rounded-xl border border-[#E2E8F0] bg-white shadow-xl z-40 p-3 space-y-2">
                    <div className="text-xs font-semibold text-[#0F172A]">Notification Centre</div>
                    <p className="text-[11px] text-[#64748B]">
                      View WhatsApp delivery queues, parent updates, and system alerts.
                    </p>
                    <div className="flex flex-col gap-1.5 pt-1">
                      {navItems.some((i) => i.id === 'whatsapp') && (
                        <button
                          type="button"
                          onClick={() => navigateTo('whatsapp')}
                          className="w-full rounded-lg bg-[#EEF2FF] px-3 py-1.5 text-left text-xs font-semibold text-[#4F46E5] hover:bg-[#E0E7FF]"
                        >
                          Open WhatsApp Logs
                        </button>
                      )}
                      {navItems.some((i) => i.id === 'attendance') && (
                        <button
                          type="button"
                          onClick={() => navigateTo('attendance')}
                          className="w-full rounded-lg bg-[#F8FAFC] px-3 py-1.5 text-left text-xs font-medium text-[#0F172A] hover:bg-[#F1F5F9]"
                        >
                          Check Pending Attendance
                        </button>
                      )}
                    </div>
                  </div>
                )}
              </div>

              <OfflineSyncBar />

              <ModeSwitcher />

              {user && (
                <div className="flex items-center gap-2">
                  <span
                    className="hidden md:inline-flex items-center rounded-lg border border-[#E2E8F0] bg-[#F8FAFC] px-2.5 py-1.5 text-xs font-semibold text-[#0F172A]"
                    title={user.email}
                  >
                    {user.fullName}
                  </span>
                  <button
                    type="button"
                    onClick={() => void signOut()}
                    className="inline-flex items-center gap-1.5 rounded-lg border border-[#E2E8F0] bg-white px-3 py-1.5 text-xs font-semibold text-[#0F172A] hover:bg-[#F8FAFC]"
                  >
                    <LogOut className="h-3.5 w-3.5" aria-hidden="true" />
                    <span className="hidden sm:inline">Sign Out</span>
                    <span className="sr-only sm:hidden">Sign Out</span>
                  </button>
                </div>
              )}
            </div>
          </div>
        </header>

        <main className="flex-1 p-4 sm:p-6 pb-24 lg:pb-8 max-w-6xl w-full mx-auto">
          {children}
        </main>
      </div>

      {/* Mobile 5-Tab Bottom Navigation (< lg) */}
      <nav
        aria-label="Mobile bottom navigation"
        className="lg:hidden fixed bottom-0 inset-x-0 z-30 border-t border-[#E2E8F0] bg-white/95 backdrop-blur-xs grid grid-cols-5"
      >
        <button
          type="button"
          aria-label="Bottom nav: Home"
          onClick={() => navigateTo('overview')}
          className={`flex flex-col items-center justify-center py-2 min-h-[56px] text-[11px] font-medium ${
            activeSection === 'overview' ? 'text-[#4F46E5] font-semibold' : 'text-[#64748B]'
          }`}
        >
          <Home className="h-5 w-5 mb-0.5" aria-hidden="true" />
          <span aria-hidden="true">Home</span>
        </button>

        <button
          type="button"
          aria-label="Bottom nav: Students"
          onClick={() => navigateTo('students')}
          className={`flex flex-col items-center justify-center py-2 min-h-[56px] text-[11px] font-medium ${
            activeSection === 'students' ? 'text-[#4F46E5] font-semibold' : 'text-[#64748B]'
          }`}
        >
          <Users className="h-5 w-5 mb-0.5" aria-hidden="true" />
          <span aria-hidden="true">Students</span>
        </button>

        <button
          type="button"
          aria-label="Bottom nav: Attendance"
          onClick={() => navigateTo('attendance')}
          className={`flex flex-col items-center justify-center py-2 min-h-[56px] text-[11px] font-medium ${
            activeSection === 'attendance' ? 'text-[#4F46E5] font-semibold' : 'text-[#64748B]'
          }`}
        >
          <CheckSquare className="h-5 w-5 mb-0.5" aria-hidden="true" />
          <span aria-hidden="true">Attendance</span>
        </button>

        <button
          type="button"
          aria-label="Bottom nav: Daily Study"
          onClick={() => navigateTo('session-updates')}
          className={`flex flex-col items-center justify-center py-2 min-h-[56px] text-[11px] font-medium ${
            activeSection === 'session-updates' ? 'text-[#4F46E5] font-semibold' : 'text-[#64748B]'
          }`}
        >
          <ClipboardList className="h-5 w-5 mb-0.5" aria-hidden="true" />
          <span aria-hidden="true">Daily Study</span>
        </button>

        <button
          type="button"
          aria-label="Bottom nav: More"
          onClick={() => setMobileMoreOpen(true)}
          className={`flex flex-col items-center justify-center py-2 min-h-[56px] text-[11px] font-medium ${
            mobileMoreOpen ? 'text-[#4F46E5] font-semibold' : 'text-[#64748B]'
          }`}
        >
          <Menu className="h-5 w-5 mb-0.5" aria-hidden="true" />
          <span aria-hidden="true">More</span>
        </button>
      </nav>

      {/* Mobile More Navigation Sheet */}
      {mobileMoreOpen && (
        <div
          className="lg:hidden fixed inset-0 z-50 flex items-end bg-slate-900/40"
          role="dialog"
          aria-modal="true"
          aria-label="More navigation"
          onClick={() => setMobileMoreOpen(false)}
        >
          <div
            className="w-full max-h-[82vh] overflow-y-auto rounded-t-2xl bg-white p-5 space-y-5 shadow-2xl"
            onClick={(e) => e.stopPropagation()}
          >
            <div className="flex items-center justify-between border-b border-[#E2E8F0] pb-3">
              <div>
                <div className="text-sm font-bold text-[#0F172A]">All Modules</div>
                {centre && <div className="text-xs text-[#64748B]">{centre.name}</div>}
              </div>
              <button
                type="button"
                aria-label="Close mobile menu"
                onClick={() => setMobileMoreOpen(false)}
                className="rounded-lg p-1.5 text-[#64748B] hover:bg-[#F1F5F9]"
              >
                <X className="h-4 w-4" aria-hidden="true" />
              </button>
            </div>

            {groupedNav.map((grp) => (
              <div key={grp.group} className="space-y-1.5">
                <div className="text-[11px] font-semibold uppercase tracking-wider text-[#64748B]">
                  {grp.group}
                </div>
                <div className="grid grid-cols-2 gap-2">
                  {grp.items.map((item) => {
                    const Icon = item.icon;
                    const active = item.id === activeSection;
                    return (
                      <button
                        key={item.id}
                        type="button"
                        onClick={() => navigateTo(item.id)}
                        className={`flex items-center gap-2 rounded-xl border px-3 py-2.5 text-left text-xs font-semibold ${
                          active
                            ? 'border-[#4F46E5] bg-[#EEF2FF] text-[#4F46E5]'
                            : 'border-[#E2E8F0] bg-white text-[#0F172A]'
                        }`}
                      >
                        <Icon className="h-4 w-4 shrink-0" aria-hidden="true" />
                        <span className="truncate">{item.label}</span>
                      </button>
                    );
                  })}
                </div>
              </div>
            ))}
          </div>
        </div>
      )}
    </div>
  );
}
