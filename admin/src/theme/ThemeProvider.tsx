"use client";

import { createContext, useCallback, useContext, useEffect, useMemo, useState } from "react";

/**
 * Light / Dark / System for the admin panel. The choice is kept in localStorage; "system" follows the browser's
 * prefers-color-scheme and updates live. The resolved theme is written to <html data-theme> (the CSS variables in
 * globals.css) and drives Ant Design's dark algorithm (see I18nProvider). THEME_BOOT sets data-theme before the page
 * paints, so a dark page never flashes white on load.
 */
export type ThemeMode = "system" | "light" | "dark";
type Theme = { mode: ThemeMode; setMode: (m: ThemeMode) => void; dark: boolean };

const ThemeContext = createContext<Theme | null>(null);
export const THEME_STORAGE_KEY = "hp.theme";

export const THEME_BOOT = `try{var m=localStorage.getItem("${THEME_STORAGE_KEY}")||"system";var d=m==="dark"||(m==="system"&&window.matchMedia("(prefers-color-scheme: dark)").matches);document.documentElement.dataset.theme=d?"dark":"light";document.documentElement.style.colorScheme=d?"dark":"light"}catch(e){}`;

function readMode(): ThemeMode {
  try {
    const saved = localStorage.getItem(THEME_STORAGE_KEY);
    return saved === "light" || saved === "dark" ? saved : "system";
  } catch {
    return "system";
  }
}

export function ThemeProvider({ children }: { children: React.ReactNode }) {
  const [mode, setModeState] = useState<ThemeMode>("system");
  const [systemDark, setSystemDark] = useState(false);

  useEffect(() => {
    setModeState(readMode());
    const query = window.matchMedia("(prefers-color-scheme: dark)");
    setSystemDark(query.matches);
    const onChange = (e: MediaQueryListEvent) => setSystemDark(e.matches);
    query.addEventListener("change", onChange);
    // Another tab changed the theme.
    const onStorage = (e: StorageEvent) => e.key === THEME_STORAGE_KEY && setModeState(readMode());
    window.addEventListener("storage", onStorage);
    return () => {
      query.removeEventListener("change", onChange);
      window.removeEventListener("storage", onStorage);
    };
  }, []);

  const dark = mode === "dark" || (mode === "system" && systemDark);

  useEffect(() => {
    document.documentElement.dataset.theme = dark ? "dark" : "light";
    document.documentElement.style.colorScheme = dark ? "dark" : "light";
  }, [dark]);

  const setMode = useCallback((m: ThemeMode) => {
    try {
      localStorage.setItem(THEME_STORAGE_KEY, m);
    } catch {
      // Private mode: the choice lasts for this page only.
    }
    setModeState(m);
  }, []);

  const value = useMemo(() => ({ mode, setMode, dark }), [mode, setMode, dark]);
  return <ThemeContext.Provider value={value}>{children}</ThemeContext.Provider>;
}

export function useTheme(): Theme {
  const ctx = useContext(ThemeContext);
  if (!ctx) throw new Error("useTheme must be used inside ThemeProvider");
  return ctx;
}
