export const appEnv = {
  apiBaseUrl: (import.meta.env.VITE_API_BASE_URL ?? '').replace(/\/$/, ''),
  appName: import.meta.env.VITE_APP_NAME ?? 'TutorFlow',
};
