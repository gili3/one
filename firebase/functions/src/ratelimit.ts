/** Fixed-window rate limit state: the window opened at [start] (ms since epoch) and [count] calls were allowed in it. */
export interface RateState { start: number; count: number }

/** Pure decision for one more call: undefined state or an expired window opens a new window. */
export function applyRateLimit(state: RateState | undefined, now: number, max: number, windowMs: number): { allowed: boolean; next: RateState } {
  if (!state || !Number.isFinite(state.start) || !Number.isFinite(state.count) || now - state.start >= windowMs || now < state.start) {
    return { allowed: true, next: { start: now, count: 1 } };
  }
  if (state.count >= max) return { allowed: false, next: state };
  return { allowed: true, next: { start: state.start, count: state.count + 1 } };
}
