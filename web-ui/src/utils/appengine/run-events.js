const EVENT_KEY_PREFIX = 'app-engine.events.';
const REASON_KEY_PREFIX = 'app-engine.event-reasons.';

export const EVENT_LEVELS = Object.freeze({
  INFO: 'INFO',
  WARNING: 'WARNING',
  ERROR: 'ERROR',
});

export function formatDuration(value) {
  if (typeof value !== 'string') {
    return '';
  }

  const match = /^PT(?:(\d+)H)?(?:(\d+)M)?(?:(\d+(?:\.\d+)?)S)?$/.exec(value);
  if (!match) {
    return value;
  }

  const [, hours, minutes, seconds] = match;
  const parts = [];
  if (hours) {
    parts.push(`${hours} h`);
  }
  if (minutes) {
    parts.push(`${minutes} min`);
  }
  if (seconds) {
    parts.push(`${Math.round(Number(seconds))} s`);
  }
  return parts.length > 0 ? parts.join(' ') : '0 s';
}

export function formatEvent(event, t, te) {
  const params = { ...(event.params || {}) };
  if (params.timeout) {
    params.timeout = formatDuration(params.timeout);
  }

  const key = `${EVENT_KEY_PREFIX}${event.code}`;
  const message = te(key) ? t(key, params) : t(`${EVENT_KEY_PREFIX}UNKNOWN`);

  const reasonKey = `${REASON_KEY_PREFIX}${params.reason}`;
  if (params.reason && te(reasonKey)) {
    return `${message}: ${t(reasonKey)}`;
  }
  return message;
}

export function lastError(events) {
  if (!Array.isArray(events)) {
    return null;
  }

  return [...events].reverse().find(event => event.level === EVENT_LEVELS.ERROR) ?? null;
}

const STARTED_CODES = new Set(['STARTED', 'TASK_EXITED', 'TASK_FAILED', 'OUT_OF_MEMORY']);

export function hasStarted(events) {
  return Array.isArray(events) && events.some(event => STARTED_CODES.has(event.code));
}
