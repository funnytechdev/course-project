import { useEffect, useState } from 'react';

// Текущее время, которое обновляется раз в intervalMs, пока active.
// Нужно для текстов, меняющихся со временем (ожидание анализа, отсчёт до повторного входа).
export function useNow(active: boolean, intervalMs = 1000): number {
  const [now, setNow] = useState(() => Date.now());
  useEffect(() => {
    if (!active) return undefined;
    setNow(Date.now());
    const timer = setInterval(() => setNow(Date.now()), intervalMs);
    return () => clearInterval(timer);
  }, [active, intervalMs]);
  return now;
}
