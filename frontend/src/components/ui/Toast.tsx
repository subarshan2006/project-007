import React, { createContext, useCallback, useContext, useState } from 'react';
import { AlertTriangle, CheckCircle2, Info, X, XCircle } from 'lucide-react';

export type ToastTone = 'success' | 'warning' | 'error' | 'info';

interface ToastItem {
  id: string;
  tone: ToastTone;
  title: string;
  description?: string;
}

interface ToastContextValue {
  pushToast: (toast: Omit<ToastItem, 'id'>) => void;
}

const ToastContext = createContext<ToastContextValue | undefined>(undefined);

const TONE_STYLES: Record<ToastTone, { border: string; icon: React.ComponentType<{ className?: string }>; iconColor: string }> = {
  success: { border: 'border-[#86EFAC] bg-[#F0FDF4] text-[#166534]', icon: CheckCircle2, iconColor: 'text-[#16A34A]' },
  warning: { border: 'border-[#FCD34D] bg-[#FFFBEB] text-[#92400E]', icon: AlertTriangle, iconColor: 'text-[#D97706]' },
  error: { border: 'border-[#FCA5A5] bg-[#FEF2F2] text-[#991B1B]', icon: XCircle, iconColor: 'text-[#DC2626]' },
  info: { border: 'border-[#C7D2FE] bg-[#EEF2FF] text-[#3730A3]', icon: Info, iconColor: 'text-[#4F46E5]' },
};

export function ToastProvider({ children }: { children: React.ReactNode }) {
  const [toasts, setToasts] = useState<ToastItem[]>([]);

  const dismiss = useCallback((id: string) => {
    setToasts((prev) => prev.filter((t) => t.id !== id));
  }, []);

  const pushToast = useCallback(
    (toast: Omit<ToastItem, 'id'>) => {
      const id = `${Date.now()}-${Math.random().toString(16).slice(2, 8)}`;
      setToasts((prev) => [...prev, { ...toast, id }]);
      window.setTimeout(() => dismiss(id), 4500);
    },
    [dismiss]
  );

  return (
    <ToastContext.Provider value={{ pushToast }}>
      {children}
      <div
        aria-live="polite"
        aria-label="Notifications"
        className="fixed bottom-4 right-4 z-50 flex flex-col gap-2 max-w-sm w-full pointer-events-none px-4 sm:px-0"
      >
        {toasts.map((t) => {
          const cfg = TONE_STYLES[t.tone];
          const Icon = cfg.icon;
          return (
            <div
              key={t.id}
              role="status"
              className={`pointer-events-auto flex items-start gap-2.5 rounded-xl border p-3.5 shadow-lg ${cfg.border}`}
            >
              <Icon className={`h-4 w-4 shrink-0 mt-0.5 ${cfg.iconColor}`} aria-hidden="true" />
              <div className="flex-1 min-w-0">
                <div className="text-xs font-semibold">{t.title}</div>
                {t.description && <div className="mt-0.5 text-xs opacity-90">{t.description}</div>}
              </div>
              <button
                type="button"
                onClick={() => dismiss(t.id)}
                aria-label="Dismiss notification"
                className="rounded p-0.5 opacity-70 hover:opacity-100"
              >
                <X className="h-3.5 w-3.5" aria-hidden="true" />
              </button>
            </div>
          );
        })}
      </div>
    </ToastContext.Provider>
  );
}

export function useToast(): ToastContextValue {
  const ctx = useContext(ToastContext);
  if (!ctx) {
    throw new Error('useToast must be used within ToastProvider');
  }
  return ctx;
}
