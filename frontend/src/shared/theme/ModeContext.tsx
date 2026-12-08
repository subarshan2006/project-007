import React, { createContext, useCallback, useContext, useEffect, useMemo, useRef, useState } from 'react';
import { configureWorkspaceModeProvider } from '../api/apiClient';
import { useAuth } from '../auth/AuthContext';
import { resolveAvailableWorkspaceModes } from '../auth/authApi';

export type WorkspaceMode = 'admin' | 'tutor';

interface ModeContextValue {
  mode: WorkspaceMode;
  availableModes: WorkspaceMode[];
  canSwitchMode: boolean;
  setMode: (mode: WorkspaceMode) => void;
}

const ModeContext = createContext<ModeContextValue | undefined>(undefined);

export function ModeProvider({ children }: { children: React.ReactNode }) {
  const { user } = useAuth();
  const availableModes = useMemo(() => resolveAvailableWorkspaceModes(user), [user]);
  const [requestedMode, setRequestedMode] = useState<WorkspaceMode>('admin');

  const effectiveMode: WorkspaceMode = availableModes.includes(requestedMode)
    ? requestedMode
    : (availableModes[0] ?? 'tutor');

  const modeRef = useRef<WorkspaceMode>(effectiveMode);
  modeRef.current = effectiveMode;

  useEffect(() => {
    document.documentElement.setAttribute('data-mode', effectiveMode);
  }, [effectiveMode]);

  useEffect(() => {
    configureWorkspaceModeProvider(() => modeRef.current);
    return () => configureWorkspaceModeProvider(null);
  }, []);

  const setMode = useCallback(
    (nextMode: WorkspaceMode) => {
      if (availableModes.includes(nextMode)) {
        setRequestedMode(nextMode);
      }
    },
    [availableModes]
  );

  return (
    <ModeContext.Provider
      value={{
        mode: effectiveMode,
        availableModes,
        canSwitchMode: availableModes.length > 1,
        setMode,
      }}
    >
      {children}
    </ModeContext.Provider>
  );
}

export function useWorkspaceMode(): ModeContextValue {
  const ctx = useContext(ModeContext);
  if (!ctx) {
    throw new Error('useWorkspaceMode must be used within ModeProvider');
  }
  return ctx;
}
