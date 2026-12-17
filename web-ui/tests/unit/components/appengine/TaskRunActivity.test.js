import { shallowMount } from '@vue/test-utils';

import TaskRunActivity, { REFRESH_INTERVAL_MS } from '@/components/appengine/task-run/TaskRunActivity.vue';
import Task from '@/utils/appengine/task';
import { flushPromises } from '../../../utils';

vi.mock('@/utils/appengine/task', () => ({
  default: {
    fetchTaskRunStatus: vi.fn(),
  },
}));

function createRun({ state = 'FINISHED', events = [], logs = { available: true, content: '' } } = {}) {
  const run = {
    id: 'run-1',
    project: 7,
    state,
    events: undefined,
    logs: undefined,
    isTerminalState() {
      return ['FINISHED', 'FAILED'].includes(this.state);
    },
  };
  run.fetchEvents = vi.fn(async () => {
    run.events = events;
    return events;
  });
  run.fetchLogs = vi.fn(async () => {
    run.logs = logs;
    return logs;
  });
  return run;
}

function mountActivity(run) {
  return shallowMount(TaskRunActivity, {
    propsData: { run },
    mocks: {
      $t: (key, params) => (params && params.name ? `${key}:${params.name}` : key),
      $te: () => true,
      $i18n: { locale: 'en' },
    },
    stubs: { 'b-loading': true, 'b-icon': true },
  });
}

describe('TaskRunActivity.vue', () => {
  beforeEach(() => {
    vi.clearAllMocks();
    vi.useRealTimers();
  });

  it('shows the app output when there is one', async () => {
    const run = createRun({
      events: [{ code: 'STARTED', level: 'INFO', createdAt: '2026-12-14T10:00:00Z' }],
      logs: { available: true, content: 'hello world' },
    });
    const wrapper = mountActivity(run);
    await flushPromises();

    expect(wrapper.find('pre.logs').text()).toBe('hello world');
  });

  it('says the app produced no output when it printed nothing', async () => {
    const run = createRun({
      events: [{ code: 'STARTED', level: 'INFO', createdAt: '2026-12-14T10:00:00Z' }],
      logs: { available: true, content: '' },
    });
    const wrapper = mountActivity(run);
    await flushPromises();

    expect(wrapper.text()).toContain('app-engine.logs.no-output');
  });

  it('says the logs are unavailable when they cannot be read', async () => {
    const run = createRun({
      state: 'FAILED',
      events: [{ code: 'STARTED', level: 'INFO', createdAt: '2026-12-14T10:00:00Z' }],
      logs: { available: false, content: '' },
    });
    const wrapper = mountActivity(run);
    await flushPromises();

    expect(wrapper.text()).toContain('app-engine.logs.unavailable');
  });

  it('says the app did not start when the run failed before starting', async () => {
    const run = createRun({
      state: 'FAILED',
      events: [{ code: 'IMAGE_PULL_FAILED', level: 'ERROR', createdAt: '2026-12-14T10:00:00Z' }],
      logs: { available: false, content: '' },
    });
    const wrapper = mountActivity(run);
    await flushPromises();

    expect(wrapper.text()).toContain('app-engine.logs.did-not-start');
    expect(wrapper.text()).toContain('app-engine.events.IMAGE_PULL_FAILED');
  });

  it('says there is no history for runs without events', async () => {
    const run = createRun({ events: [] });
    const wrapper = mountActivity(run);
    await flushPromises();

    expect(wrapper.text()).toContain('app-engine.logs.no-history');
  });

  it('refreshes an active run until it ends', async () => {
    vi.useFakeTimers();
    const run = createRun({ state: 'RUNNING', events: [{ code: 'STARTED', level: 'INFO' }] });
    Task.fetchTaskRunStatus.mockResolvedValue({ state: 'FINISHED' });
    const wrapper = mountActivity(run);
    await vi.advanceTimersByTimeAsync(0);

    await vi.advanceTimersByTimeAsync(REFRESH_INTERVAL_MS);

    expect(Task.fetchTaskRunStatus).toHaveBeenCalledWith(7, 'run-1');
    expect(run.state).toBe('FINISHED');
    expect(run.fetchLogs).toHaveBeenCalledTimes(2);

    await vi.advanceTimersByTimeAsync(REFRESH_INTERVAL_MS * 2);
    expect(run.fetchLogs).toHaveBeenCalledTimes(2);
    wrapper.destroy();
  });

  it('does not refresh a run that already ended', async () => {
    vi.useFakeTimers();
    const run = createRun({ state: 'FINISHED' });
    mountActivity(run);
    await vi.advanceTimersByTimeAsync(REFRESH_INTERVAL_MS * 3);

    expect(Task.fetchTaskRunStatus).not.toHaveBeenCalled();
    expect(run.fetchLogs).toHaveBeenCalledTimes(1);
  });

  it('shows the internal details of an event when they are provided', async () => {
    const run = createRun({
      state: 'FAILED',
      events: [{
        code: 'IMAGE_PULL_FAILED',
        level: 'ERROR',
        createdAt: '2026-12-14T10:00:00Z',
        details: { container: 'task', reason: 'ImagePullBackOff' },
      }],
      logs: { available: false, content: '' },
    });
    const wrapper = mountActivity(run);
    await flushPromises();

    const details = wrapper.find('.activity-details');
    expect(details.exists()).toBe(true);
    expect(details.text()).toContain('ImagePullBackOff');
  });

  it('shows no details block for events without details', async () => {
    const run = createRun({
      events: [{ code: 'STARTED', level: 'INFO', createdAt: '2026-12-14T10:00:00Z' }],
    });
    const wrapper = mountActivity(run);
    await flushPromises();

    expect(wrapper.find('.activity-details').exists()).toBe(false);
  });
});
