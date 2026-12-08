import { useEffect, useState } from 'react';
import {
  Activity,
  AlertTriangle,
  Building2,
  CheckCircle2,
  Clock,
  RefreshCw,
  Shield,
} from 'lucide-react';
import { fetchSystemHealth, type SystemHealth } from '../../shared/api/apiClient';
import { useAuth } from '../../shared/auth/AuthContext';
import { useWorkspaceMode } from '../../shared/theme/ModeContext';
import { StatusBadge } from '../../shared/ui/StatusBadge';

export function CentreOverviewView({ onOpenSettings }: { onOpenSettings: () => void }) {
  const { user, centre, session } = useAuth();
  const { mode } = useWorkspaceMode();
  const [health, setHealth] = useState<SystemHealth | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [loading, setLoading] = useState<boolean>(true);

  const loadHealth = async () => {
    setLoading(true);
    setError(null);
    try {
      const data = await fetchSystemHealth();
      setHealth(data);
    } catch (err) {
      setHealth(null);
      setError(err instanceof Error ? err.message : 'Unable to reach TutorFlow backend API');
    } finally {
      setLoading(false);
    }
  };

  useEffect(() => {
    void loadHealth();
  }, []);

  if (!user || !centre) {
    return null;
  }

  return (
    <div className="space-y-6">
      <section className="rounded-xl border border-[var(--tf-border-subtle)] bg-white p-6 shadow-xs">
        <div className="flex flex-wrap items-start justify-between gap-4">
          <div>
            <div className="flex flex-wrap items-center gap-2">
              <StatusBadge tone={centre.status === 'ACTIVE' ? 'present' : 'late'}>
                <Building2 className="h-3.5 w-3.5" aria-hidden="true" />
                {centre.status}
              </StatusBadge>
              <StatusBadge tone="finalized">{centre.code}</StatusBadge>
            </div>
            <h1 className="mt-2 text-2xl font-bold text-[var(--tf-navy-900)]">{centre.name}</h1>
            <p className="mt-1 text-sm text-[var(--tf-text-secondary)]">
              Owner: <strong className="text-[var(--tf-text-primary)]">{centre.ownerName}</strong> •{' '}
              Timezone: <span className="font-mono">{centre.timezone}</span> • Currency:{' '}
              <span className="font-mono">{centre.currencyCode}</span>
            </p>
          </div>

          <div className="flex flex-wrap gap-2">
            <button
              type="button"
              onClick={onOpenSettings}
              className="rounded-lg border border-[var(--tf-border-input)] bg-white px-3.5 py-2 text-sm font-semibold text-[var(--tf-text-primary)] hover:bg-[var(--tf-bg-subtle)]"
            >
              Centre Settings & Sessions
            </button>
            <button
              type="button"
              onClick={() => void loadHealth()}
              className="inline-flex items-center gap-2 rounded-lg bg-[var(--tf-mode-primary)] px-4 py-2 text-sm font-semibold text-white transition-colors hover:bg-[var(--tf-mode-primary-hover)]"
            >
              <RefreshCw className="h-4 w-4" aria-hidden="true" />
              Check Backend Health
            </button>
          </div>
        </div>
      </section>

      <div className="grid gap-6 md:grid-cols-2">
        <section className="rounded-xl border border-[var(--tf-border-subtle)] bg-white p-5">
          <div className="flex items-center justify-between">
            <h2 className="flex items-center gap-2 text-base font-semibold text-[var(--tf-navy-800)]">
              <Activity className="h-4 w-4 text-[var(--tf-blue-600)]" aria-hidden="true" />
              Backend Connectivity
            </h2>
            {loading ? (
              <StatusBadge tone="neutral">Checking…</StatusBadge>
            ) : health ? (
              <StatusBadge tone="present">API {health.status}</StatusBadge>
            ) : (
              <StatusBadge tone="absent">Offline</StatusBadge>
            )}
          </div>

          <div className="mt-4 text-sm">
            {health && (
              <dl className="space-y-2 text-[var(--tf-text-secondary)]">
                <div className="flex justify-between">
                  <dt>Service</dt>
                  <dd className="font-mono text-xs text-[var(--tf-text-primary)]">{health.service}</dd>
                </div>
                <div className="flex justify-between">
                  <dt>Profile</dt>
                  <dd className="font-mono text-xs text-[var(--tf-text-primary)]">{health.profile}</dd>
                </div>
                <div className="flex justify-between">
                  <dt>UTC Clock</dt>
                  <dd className="font-mono text-xs text-[var(--tf-text-primary)]">{health.utcTimestamp}</dd>
                </div>
              </dl>
            )}
            {error && (
              <div className="mt-2 flex items-start gap-2 rounded-lg border border-[#FCA5A5] bg-[#FEE2E2] p-3 text-xs text-[#991B1B]">
                <AlertTriangle className="h-4 w-4 shrink-0 mt-0.5" aria-hidden="true" />
                <span>{error}</span>
              </div>
            )}
          </div>
        </section>

        <section className="rounded-xl border border-[var(--tf-border-subtle)] bg-white p-5">
          <h2 className="flex items-center gap-2 text-base font-semibold text-[var(--tf-navy-800)]">
            <Shield className="h-4 w-4 text-[var(--tf-blue-600)]" aria-hidden="true" />
            Authenticated Workspace Context
          </h2>
          <dl className="mt-3 space-y-2 text-sm text-[var(--tf-text-secondary)]">
            <div className="flex justify-between gap-2">
              <dt>Signed-in User</dt>
              <dd className="font-medium text-[var(--tf-text-primary)]">
                {user.fullName} ({user.email})
              </dd>
            </div>
            <div className="flex justify-between gap-2">
              <dt>Active Mode</dt>
              <dd className="font-medium text-[var(--tf-text-primary)]">
                {mode === 'admin' ? 'Admin Mode (Centre-Wide)' : 'Tutor Mode (Assigned Scope)'}
              </dd>
            </div>
            <div className="flex justify-between gap-2">
              <dt>Roles & Permissions</dt>
              <dd className="font-mono text-xs text-[var(--tf-text-primary)]">
                {user.roles.join(', ')} ({user.permissions.length} perms)
              </dd>
            </div>
            <div className="flex justify-between gap-2">
              <dt>Session ID</dt>
              <dd className="font-mono text-xs text-[var(--tf-text-primary)]">
                {session?.sessionId.slice(0, 8)}…
              </dd>
            </div>
          </dl>
          <div className="mt-4 flex flex-wrap gap-2">
            <StatusBadge tone="finalized">Tenant Isolated</StatusBadge>
            <StatusBadge tone="present">
              <CheckCircle2 className="h-3.5 w-3.5" aria-hidden="true" />
              {user.emailVerified ? 'Verified Account' : 'Unverified'}
            </StatusBadge>
            <StatusBadge tone="leave">
              <Clock className="h-3.5 w-3.5" aria-hidden="true" />
              {centre.timezone}
            </StatusBadge>
          </div>
        </section>
      </div>
    </div>
  );
}
