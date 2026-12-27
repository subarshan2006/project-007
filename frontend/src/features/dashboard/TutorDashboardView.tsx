import { useCallback, useEffect, useState } from 'react';
import {
  AlertTriangle,
  BookOpen,
  CalendarDays,
  CheckSquare,
  ClipboardList,
  GraduationCap,
  RefreshCw,
  ShieldCheck,
  Users,
} from 'lucide-react';
import type { NavSectionId } from '../../app/AppShell';
import { Button, Card, CardContent, CardGridSkeleton, CardHeader, CardTitle, EmptyState } from '../../components/ui';
import { ApiError } from '../../shared/api/apiClient';
import { useAuth } from '../../shared/auth/AuthContext';
import { StatusBadge } from '../../shared/ui/StatusBadge';
import { type TutorDashboardDto, enableSelfAsTutor, fetchTutorDashboard } from './dashboardApi';

const DELEGATED_ADMIN_CAPABILITIES: { code: string; label: string }[] = [
  { code: 'STUDENT_REGISTER', label: 'Register Students' },
  { code: 'STUDENT_ARCHIVE', label: 'Archive Students' },
  { code: 'ATTENDANCE_CORRECT', label: 'Correct Attendance' },
  { code: 'PAYMENT_RECORD', label: 'Record Payments' },
  { code: 'BATCH_MANAGE', label: 'Manage Batches' },
];

export function TutorDashboardView({
  onNavigate,
  onOpenAttendance,
}: {
  onNavigate: (section: NavSectionId) => void;
  onOpenAttendance?: (sessionId: string) => void;
}) {
  const { user, refreshUser } = useAuth();
  const [dashboard, setDashboard] = useState<TutorDashboardDto | null>(null);
  const [loading, setLoading] = useState(true);
  const [enablingSelf, setEnablingSelf] = useState(false);
  const [error, setError] = useState<string | null>(null);

  const loadTutorDashboard = useCallback(async () => {
    setLoading(true);
    setError(null);
    try {
      const data = await fetchTutorDashboard();
      setDashboard(data);
    } catch (err) {
      setError(err instanceof Error ? err.message : 'Unable to load Tutor Mode dashboard.');
    } finally {
      setLoading(false);
    }
  }, []);

  useEffect(() => {
    void loadTutorDashboard();
  }, [loadTutorDashboard]);

  const handleEnableSelfAsTutor = async () => {
    setEnablingSelf(true);
    setError(null);
    try {
      await enableSelfAsTutor([]);
      await refreshUser();
      await loadTutorDashboard();
    } catch (err) {
      setError(err instanceof ApiError ? err.message : 'Failed to enable tutor profile.');
    } finally {
      setEnablingSelf(false);
    }
  };

  if (!user) {
    return null;
  }

  const delegatedBadges = DELEGATED_ADMIN_CAPABILITIES.filter(
    (item) => user.permissions.includes(item.code) && !user.roles.includes('CENTRE_ADMIN')
  );

  return (
    <div className="space-y-6">
      {/* Indigo Tutor Workspace Header */}
      <Card className="border-l-4 border-l-[#4F46E5]">
        <CardContent className="p-5 sm:p-6">
          <div className="flex flex-wrap items-start justify-between gap-4">
            <div>
              <div className="flex flex-wrap items-center gap-2">
                <span className="inline-flex items-center gap-1.5 rounded-full bg-[#EEF2FF] px-3 py-1 text-xs font-bold text-[#4F46E5]">
                  <GraduationCap className="h-3.5 w-3.5" aria-hidden="true" />
                  Tutor Workspace • Assigned Scope Only
                </span>
                {dashboard?.hasTutorProfile && dashboard.tutorProfile && (
                  <StatusBadge tone="present">{dashboard.tutorProfile.status}</StatusBadge>
                )}
              </div>
              <h1 className="mt-2.5 text-xl sm:text-2xl font-bold text-[#0F172A] tracking-tight">
                Welcome, {user.fullName}
              </h1>
              <p className="mt-1 text-xs sm:text-sm text-[#64748B]">
                Focused teaching dashboard for your assigned batches, attendance, and daily study updates.
              </p>
            </div>

            <div className="flex flex-wrap gap-2">
              <Button
                variant="primary"
                size="sm"
                onClick={() => onNavigate('batches')}
                leftIcon={<CalendarDays className="h-4 w-4" aria-hidden="true" />}
              >
                View Assigned Batches
              </Button>
              <Button
                variant="secondary"
                size="sm"
                onClick={() => onNavigate('session-updates')}
                leftIcon={<ClipboardList className="h-4 w-4" aria-hidden="true" />}
              >
                Enter Daily Study
              </Button>
              <Button
                variant="secondary"
                size="sm"
                loading={loading}
                onClick={() => void loadTutorDashboard()}
                leftIcon={<RefreshCw className="h-4 w-4" aria-hidden="true" />}
              >
                Refresh
              </Button>
            </div>
          </div>

          {delegatedBadges.length > 0 && (
            <div className="mt-4 flex flex-wrap items-center gap-2 border-t border-[#E2E8F0] pt-3">
              <span className="inline-flex items-center gap-1 text-xs font-semibold text-[#4F46E5]">
                <ShieldCheck className="h-3.5 w-3.5" aria-hidden="true" />
                Delegated Centre Permissions:
              </span>
              {delegatedBadges.map((b) => (
                <span
                  key={b.code}
                  className="rounded-md bg-[#EEF2FF] border border-[#C7D2FE] px-2 py-0.5 text-xs font-medium text-[#3730A3]"
                >
                  {b.label}
                </span>
              ))}
            </div>
          )}
        </CardContent>
      </Card>

      {error && (
        <div
          role="alert"
          className="flex items-start gap-2 rounded-xl border border-[#FCA5A5] bg-[#FEF2F2] p-3.5 text-sm text-[#DC2626]"
        >
          <AlertTriangle className="h-4 w-4 shrink-0 mt-0.5" aria-hidden="true" />
          <span>{error}</span>
        </div>
      )}

      {dashboard && !dashboard.hasTutorProfile && (
        <div className="rounded-xl border border-[#C7D2FE] bg-[#EEF2FF] p-5 flex flex-wrap items-center justify-between gap-4">
          <div>
            <h2 className="text-base font-bold text-[#3730A3]">
              Enable Your Tutor Profile for Dual-Mode Teaching
            </h2>
            <p className="mt-1 text-sm text-[#475569]">
              Enable a linked tutor profile on this account to assign batches to yourself and mark attendance in Tutor Mode.
            </p>
          </div>
          <Button
            variant="primary"
            size="sm"
            loading={enablingSelf}
            onClick={() => void handleEnableSelfAsTutor()}
          >
            Enable Myself as Tutor
          </Button>
        </div>
      )}

      {loading && !dashboard ? (
        <CardGridSkeleton count={4} />
      ) : (
        <>
          {/* Clickable Summary Cards */}
          <div className="grid gap-4 sm:grid-cols-2 xl:grid-cols-4">
            <button
              type="button"
              onClick={() => onNavigate('batches')}
              className="text-left rounded-xl border border-[#E2E8F0] bg-white p-5 hover:border-[#4F46E5] transition-colors"
            >
              <div className="flex items-center justify-between text-xs font-semibold uppercase tracking-wide text-[#64748B]">
                <span>Assigned Batches</span>
                <GraduationCap className="h-4 w-4 text-[#4F46E5]" aria-hidden="true" />
              </div>
              <div className="mt-2 text-3xl font-bold text-[#0F172A]">
                {dashboard?.summary.assignedBatchCount ?? 0}
              </div>
              <p className="mt-1 text-xs text-[#64748B]">Scoped exclusively to your teaching roster</p>
            </button>

            <button
              type="button"
              onClick={() => onNavigate('students')}
              className="text-left rounded-xl border border-[#E2E8F0] bg-white p-5 hover:border-[#4F46E5] transition-colors"
            >
              <div className="flex items-center justify-between text-xs font-semibold uppercase tracking-wide text-[#64748B]">
                <span>My Assigned Students</span>
                <Users className="h-4 w-4 text-[#4F46E5]" aria-hidden="true" />
              </div>
              <div className="mt-2 text-3xl font-bold text-[#0F172A]">
                {dashboard?.summary.assignedStudentCount ?? 0}
              </div>
              <p className="mt-1 text-xs text-[#64748B]">Active students in your assigned batches</p>
            </button>

            <button
              type="button"
              onClick={() => onNavigate('batches')}
              className="text-left rounded-xl border border-[#E2E8F0] bg-white p-5 hover:border-[#4F46E5] transition-colors"
            >
              <div className="flex items-center justify-between text-xs font-semibold uppercase tracking-wide text-[#64748B]">
                <span>My Classes Today</span>
                <CalendarDays className="h-4 w-4 text-[#4F46E5]" aria-hidden="true" />
              </div>
              <div className="mt-2 text-3xl font-bold text-[#0F172A]">
                {dashboard?.summary.todayClassesCount ?? 0}
              </div>
              <p className="mt-1 text-xs text-[#64748B]">
                {dashboard?.summary.upcomingClassesCount ?? 0} upcoming sessions over next 7 days
              </p>
            </button>

            <button
              type="button"
              onClick={() => onNavigate('attendance')}
              className="text-left rounded-xl border border-[#E2E8F0] bg-white p-5 hover:border-[#4F46E5] transition-colors"
            >
              <div className="flex items-center justify-between text-xs font-semibold uppercase tracking-wide text-[#64748B]">
                <span>Pending Attendance</span>
                <CheckSquare className="h-4 w-4 text-[#D97706]" aria-hidden="true" />
              </div>
              <div className="mt-2 text-3xl font-bold text-[#D97706]">
                {dashboard?.summary.pendingAttendanceCount ?? 0}
              </div>
              <p className="mt-1 text-xs text-[#64748B]">Unmarked sessions needing attendance</p>
            </button>
          </div>

          {/* Pending Attendance & Assigned Batches */}
          <div className="grid gap-6 lg:grid-cols-2">
            <Card>
              <CardHeader>
                <CardTitle>Pending Attendance & Today&apos;s Classes</CardTitle>
              </CardHeader>
              <CardContent>
                {dashboard && dashboard.pendingAttendanceSessions.length > 0 ? (
                  <div className="space-y-2.5">
                    {dashboard.pendingAttendanceSessions.map((s) => (
                      <div
                        key={s.id}
                        className="flex flex-wrap items-center justify-between gap-2 rounded-lg border border-[#C7D2FE] bg-[#EEF2FF]/60 p-3 text-sm"
                      >
                        <div>
                          <div className="font-semibold text-[#0F172A]">{s.batchName}</div>
                          <div className="text-xs text-[#64748B]">
                            {s.sessionDate} • {s.room ? `Room ${s.room}` : 'Assigned Session'}
                          </div>
                        </div>
                        <div className="flex items-center gap-2">
                          <StatusBadge tone="late">
                            {s.hasAttendance ? 'DRAFT SAVED' : 'ATTENDANCE PENDING'}
                          </StatusBadge>
                          {onOpenAttendance && (
                            <Button
                              variant="primary"
                              size="sm"
                              onClick={() => onOpenAttendance(s.id)}
                            >
                              Mark Now
                            </Button>
                          )}
                        </div>
                      </div>
                    ))}
                  </div>
                ) : (
                  <EmptyState
                    title="No pending attendance right now"
                    description={`Upcoming scheduled classes: ${dashboard?.upcomingClasses.length ?? 0}.`}
                  />
                )}
              </CardContent>
            </Card>

            <Card>
              <CardHeader>
                <CardTitle>Assigned Batches</CardTitle>
                <button
                  type="button"
                  onClick={() => onNavigate('students')}
                  className="text-xs font-semibold text-[#4F46E5] hover:underline"
                >
                  View My Students
                </button>
              </CardHeader>
              <CardContent className="space-y-3">
                {dashboard && dashboard.assignedBatches.length > 0 ? (
                  <div className="space-y-2">
                    {dashboard.assignedBatches.map((b) => (
                      <div
                        key={b.id}
                        className="flex items-center justify-between rounded-lg border border-[#E2E8F0] p-3 text-sm"
                      >
                        <div>
                          <div className="font-semibold text-[#0F172A]">{b.name}</div>
                          <div className="text-xs text-[#64748B]">
                            {b.grade} • {b.subjects.join(', ') || 'General'}
                          </div>
                        </div>
                        <span className="rounded-md bg-[#EEF2FF] px-2.5 py-0.5 text-xs font-semibold text-[#4F46E5]">
                          {b.activeEnrollmentCount} students
                        </span>
                      </div>
                    ))}
                  </div>
                ) : (
                  <EmptyState title="No active batches assigned yet" />
                )}

                <div className="rounded-lg border border-[#E2E8F0] bg-[#F8FAFC] p-3 flex items-center justify-between">
                  <div>
                    <div className="flex items-center gap-1.5 text-xs font-semibold text-[#0F172A]">
                      <BookOpen className="h-3.5 w-3.5 text-[#4F46E5]" aria-hidden="true" />
                      Tests, Marks & Student Remarks
                    </div>
                    <p className="text-[11px] text-[#64748B]">
                      Recent tests: {dashboard?.hooks.academics.recentTestsCount ?? 0} • Remarks:{' '}
                      {dashboard?.hooks.academics.pendingRemarksCount ?? 0}
                    </p>
                  </div>
                  <button
                    type="button"
                    onClick={() => onNavigate('academics')}
                    className="text-xs font-semibold text-[#4F46E5] hover:underline"
                  >
                    Open Tests
                  </button>
                </div>
              </CardContent>
            </Card>
          </div>
        </>
      )}
    </div>
  );
}
