import { ShieldCheck, GraduationCap, Lock } from 'lucide-react';
import { useWorkspaceMode } from '../theme/ModeContext';

export function ModeSwitcher() {
  const { mode, canSwitchMode, setMode } = useWorkspaceMode();

  if (!canSwitchMode) {
    return (
      <div
        role="status"
        aria-label="Locked workspace mode"
        className="inline-flex items-center gap-1.5 rounded-lg border border-[#BAE6FD] bg-white px-3 py-1.5 text-xs font-semibold text-[var(--tf-sky-800)]"
      >
        <Lock className="h-3.5 w-3.5 text-[var(--tf-sky-700)]" aria-hidden="true" />
        Tutor Mode Locked
      </div>
    );
  }

  return (
    <div
      role="group"
      aria-label="Workspace mode switcher"
      className="inline-flex rounded-lg border border-[var(--tf-border-input)] bg-[var(--tf-bg-subtle)] p-1"
    >
      <button
        type="button"
        onClick={() => setMode('admin')}
        aria-pressed={mode === 'admin'}
        className={`inline-flex items-center gap-1.5 rounded-md px-3 py-1.5 text-xs font-semibold transition-colors ${
          mode === 'admin'
            ? 'bg-[var(--tf-navy-900)] text-white shadow-sm'
            : 'text-[var(--tf-text-secondary)] hover:text-[var(--tf-text-primary)]'
        }`}
      >
        <ShieldCheck className="h-3.5 w-3.5" aria-hidden="true" />
        Admin Mode
      </button>
      <button
        type="button"
        onClick={() => setMode('tutor')}
        aria-pressed={mode === 'tutor'}
        className={`inline-flex items-center gap-1.5 rounded-md px-3 py-1.5 text-xs font-semibold transition-colors ${
          mode === 'tutor'
            ? 'bg-[var(--tf-sky-700)] text-white shadow-sm'
            : 'text-[var(--tf-text-secondary)] hover:text-[var(--tf-text-primary)]'
        }`}
      >
        <GraduationCap className="h-3.5 w-3.5" aria-hidden="true" />
        Tutor Mode
      </button>
    </div>
  );
}
