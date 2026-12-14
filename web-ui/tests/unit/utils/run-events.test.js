import { formatDuration, formatEvent, hasStarted, lastError } from '@/utils/appengine/run-events';

const messages = {
  'app-engine.events.TASK_FAILED': 'App failed (exit code {exitCode})',
  'app-engine.events.QUEUE_TIMEOUT': 'No machine became available in time ({timeout})',
  'app-engine.events.INPUT_PREPARATION_FAILED': 'Input \'{name}\' could not be prepared',
  'app-engine.events.UNKNOWN': 'Unknown event',
  'app-engine.event-reasons.ANNOTATION_NOT_FOUND': 'the annotation no longer exists',
};

const te = key => key in messages;
const t = (key, params = {}) => messages[key].replace(/\{(\w+)\}/g, (_, name) => params[name]);

describe('run-events', () => {
  it('formats ISO durations', () => {
    expect(formatDuration('PT5M')).toBe('5 min');
    expect(formatDuration('PT1H30M')).toBe('1 h 30 min');
    expect(formatDuration('PT45S')).toBe('45 s');
    expect(formatDuration('5m')).toBe('5m');
  });

  it('formats an event with its parameters', () => {
    expect(formatEvent({ code: 'TASK_FAILED', params: { exitCode: 3 } }, t, te)).toBe('App failed (exit code 3)');
  });

  it('formats timeouts as readable durations', () => {
    expect(formatEvent({ code: 'QUEUE_TIMEOUT', params: { timeout: 'PT5M' } }, t, te))
      .toBe('No machine became available in time (5 min)');
  });

  it('appends a known reason', () => {
    const event = { code: 'INPUT_PREPARATION_FAILED', params: { name: 'input', reason: 'ANNOTATION_NOT_FOUND' } };
    expect(formatEvent(event, t, te)).toBe('Input \'input\' could not be prepared: the annotation no longer exists');
  });

  it('falls back to a generic message for unknown codes', () => {
    expect(formatEvent({ code: 'SOMETHING_NEW', params: {} }, t, te)).toBe('Unknown event');
  });

  it('finds the last error and whether the app started', () => {
    const events = [
      { code: 'RUN_CREATED', level: 'INFO' },
      { code: 'INPUT_INVALID', level: 'ERROR' },
      { code: 'STARTED', level: 'INFO' },
      { code: 'TASK_FAILED', level: 'ERROR' },
    ];
    expect(lastError(events).code).toBe('TASK_FAILED');
    expect(hasStarted(events)).toBe(true);
    expect(hasStarted([{ code: 'QUEUED' }])).toBe(false);
    expect(hasStarted([{ code: 'TASK_EXITED' }])).toBe(true);
    expect(lastError(undefined)).toBeNull();
  });
});
