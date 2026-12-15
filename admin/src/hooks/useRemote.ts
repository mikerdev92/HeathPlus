"use client";

import { useCallback, useEffect, useRef, useState } from "react";
import { ApiError } from "@/lib/api";

export type Remote<T> = {
  data: T | undefined;
  loading: boolean;
  error: ApiError | Error | null;
  reload: () => Promise<void>;
};

/**
 * Loads [load] whenever [deps] change. Keeps the previous data while reloading (no flicker), ignores answers
 * that arrive after a newer request started, and exposes the error for an error state with Retry.
 */
export function useRemote<T>(load: () => Promise<T>, deps: unknown[]): Remote<T> {
  const [data, setData] = useState<T>();
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState<ApiError | Error | null>(null);
  const seq = useRef(0);
  // eslint-disable-next-line react-hooks/exhaustive-deps
  const run = useCallback(load, deps);

  const reload = useCallback(async () => {
    const mine = ++seq.current;
    setLoading(true);
    try {
      const result = await run();
      if (mine === seq.current) {
        setData(result);
        setError(null);
      }
    } catch (e) {
      if (mine === seq.current) setError(e instanceof Error ? e : new Error(String(e)));
    } finally {
      if (mine === seq.current) setLoading(false);
    }
  }, [run]);

  useEffect(() => {
    reload();
  }, [reload]);

  return { data, loading, error, reload };
}

/** Page and size of a table, reset to page 1 when filters change. */
export function usePaging(initialSize = 20) {
  const [paging, setPaging] = useState({ page: 1, size: initialSize });
  const toFirst = useCallback(() => setPaging((p) => (p.page === 1 ? p : { ...p, page: 1 })), []);
  return { ...paging, setPaging, toFirst };
}
