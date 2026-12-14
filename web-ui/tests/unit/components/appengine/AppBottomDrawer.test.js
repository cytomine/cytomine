import { shallowMount } from '@vue/test-utils';

import AppBottomDrawer from '@/components/appengine/AppBottomDrawer.vue';
import eventBus from '@/utils/event-bus';
import Task from '@/utils/appengine/task';
import TaskRun from '@/utils/appengine/task-run';

vi.mock('@/utils/event-bus', () => ({
  default: {
    on: vi.fn(),
    off: vi.fn(),
    emit: vi.fn(),
  }
}));

vi.mock('@/utils/appengine/task', () => ({
  default: {
    fetchAll: vi.fn(),
    fetchTaskRunStatus: vi.fn(),
    createTaskRun: vi.fn(),
    batchProvisionTask: vi.fn(),
    singleProvisionTask: vi.fn(),
    runTask: vi.fn(),
    cancelTaskRun: vi.fn(),
  }
}));

vi.mock('@/utils/appengine/task-run', () => {
  const mockConstructor = vi.fn().mockImplementation(function (resource) {
    return {
      ...resource,
      fetch: vi.fn(),
      isTerminalState: vi.fn(() => false),
      project: null,
    };
  });

  mockConstructor.fetchByProject = vi.fn();

  return { default: mockConstructor };
});

vi.mock('@/utils/app', () => ({
  formatTaskName: vi.fn(() => 'Mocked Task Run'),
}));

describe('AppBottomDrawer.vue', () => {
  const mockTasks = [
    {
      namespace: 'segmentation',
      version: '1.0.0',
      name: 'Segmentation Task',
      description: 'Mock task description',
    },
  ];

  const mockTaskRuns = [
    {
      taskRunId: 1,
      createdAt: '2024-01-01T10:00:00Z',
      project: { id: 99 },
    },
  ];

  const createWrapper = ({ data = {}, storeOverrides = {} } = {}) => {
    const mockStore = {
      getters: {
        'currentProject/project': {
          id: 99,
        },
        'currentProject/currentViewer': {
          activeImage: 0,
          images: [{ imageInstance: { id: 777 } }],
        },
        ...storeOverrides,
      },
    };

    return shallowMount(AppBottomDrawer, {
      mocks: {
        $buefy: {
          toast: {
            open: vi.fn(),
          },
        },
        $router: {
          push: vi.fn(),
        },
        $store: mockStore,
        $t: (key) => key,
      },
      stubs: {
        'b-button': {
          template: '<button @click="$emit(\'click\')"><slot /></button>',
        },
        'b-select': {
          props: ['value'],
          template: '<select><slot /></select>',
        },
        TaskInputForm: true,
        TaskRunStateIcon: true,
      },
      computed: {
        currentProject() {
          return mockStore.getters['currentProject/project'];
        },
      },
      data() {
        return {
          isCollapsed: true,
          selectedTask: null,
          tasks: [],
          inputs: {},
          isRunning: false,
          allTaskRuns: [],
          trackedTaskRuns: [],
          ...data,
        };
      },
    });
  };

  beforeEach(() => {
    vi.clearAllMocks();
    Task.fetchAll.mockResolvedValue(mockTasks);
    TaskRun.fetchByProject.mockResolvedValue(mockTaskRuns);
  });

  it('should fetch tasks on created', async () => {
    const wrapper = createWrapper();

    await wrapper.vm.$nextTick();
    await wrapper.vm.$nextTick();

    expect(Task.fetchAll).toHaveBeenCalled();
    expect(wrapper.vm.tasks).toEqual(mockTasks);
  });

  it('should toggle collapse state and emit collapse event', async () => {
    const wrapper = createWrapper();

    expect(wrapper.vm.isCollapsed).toBe(true);

    wrapper.vm.toggleCollapse();
    await wrapper.vm.$nextTick();

    expect(wrapper.vm.isCollapsed).toBe(false);
    expect(wrapper.emitted().collapse).toEqual([[false]]);
    expect(eventBus.emit).toHaveBeenCalledWith('updateMapSize');
  });

  it('should reset inputs', () => {
    const wrapper = createWrapper({
      data: {
        inputs: {
          threshold: {
            type: 'number',
            value: 0.5,
          },
        },
      },
    });

    wrapper.vm.resetInputs();

    expect(wrapper.vm.inputs).toEqual({});
  });

  it('should build input provisions correctly', () => {
    const wrapper = createWrapper({
      data: {
        inputs: {
          threshold: { type: 'number', value: 0.8 },
          label: { type: 'string', value: 'tumour' },
        },
      },
    });

    expect(wrapper.vm.getInputProvisions()).toEqual([
      { parameterName: 'threshold', type: 'number', value: 0.8 },
      { parameterName: 'label', type: 'string', value: 'tumour' },
    ]);
  });

  it('should run task with batch provisions when there is no binary data', async () => {
    Task.createTaskRun.mockResolvedValue({ id: 123 });
    Task.runTask.mockResolvedValue({ resource: { id: 123, state: 'RUNNING' } });

    const wrapper = createWrapper({
      data: {
        selectedTask: mockTasks[0],
        inputs: {
          threshold: { type: 'number', value: 0.8 },
        },
      },
    });

    Object.defineProperty(wrapper.vm, 'hasBinaryData', { value: false, writable: true });

    await wrapper.vm.runTask();

    expect(Task.createTaskRun).toHaveBeenCalledWith(
      99,
      'segmentation',
      '1.0.0',
      777,
    );

    expect(Task.batchProvisionTask).toHaveBeenCalledWith(
      99,
      123,
      [
        { parameterName: 'threshold', type: 'number', value: 0.8 },
      ],
    );

    expect(Task.runTask).toHaveBeenCalledWith(99, 123);
    expect(wrapper.vm.trackedTaskRuns.length).toBeTruthy();
    expect(wrapper.vm.inputs).toEqual({});
  });

  it('should uns task with file provisions when binary data is present', async () => {
    const file = new File(['content'], 'input.txt', { type: 'text/plain' });

    Task.createTaskRun.mockResolvedValue({ id: 456 });
    Task.singleProvisionTask.mockResolvedValue();
    Task.runTask.mockResolvedValue({ resource: { id: 456, state: 'RUNNING' } });

    const wrapper = createWrapper({
      data: {
        selectedTask: mockTasks[0],
        inputs: {
          upload: {
            type: 'file',
            value: file,
          },
        },
      },
    });

    Object.defineProperty(wrapper.vm, 'hasBinaryData', { value: true, writable: true });

    await wrapper.vm.runTask();

    expect(Task.singleProvisionTask).toHaveBeenCalledTimes(1);
    expect(Task.singleProvisionTask.mock.calls[0][0]).toBe(99);
    expect(Task.singleProvisionTask.mock.calls[0][1]).toBe(456);
    expect(Task.singleProvisionTask.mock.calls[0][2]).toBe('upload');

    expect(Task.runTask).toHaveBeenCalledWith(99, 456);
  });

  it('should show an error toast when task execution fails', async () => {
    Task.createTaskRun.mockRejectedValue({
      response: {
        data: {
          message: 'Server exploded',
        },
      },
    });

    const wrapper = createWrapper({
      data: {
        selectedTask: mockTasks[0],
      },
    });

    await wrapper.vm.runTask();

    expect(wrapper.vm.$buefy.toast.open).toHaveBeenCalledWith(
      expect.objectContaining({
        message: 'Error : Server exploded',
        type: 'is-danger',
      }),
    );

    expect(wrapper.vm.isRunning).toBe(false);
  });

  it('should cancel the created run when providing the inputs fails', async () => {
    Task.createTaskRun.mockResolvedValue({ id: 321 });
    Task.batchProvisionTask.mockRejectedValue({ response: { data: { message: 'invalid input' } } });
    Task.cancelTaskRun.mockResolvedValue({});

    const wrapper = createWrapper({
      data: {
        selectedTask: { namespace: 'segmentation', version: '1.0.0', name: 'Segmentation Task' },
        inputs: { input: { type: 'integer', value: 1 } },
      },
    });

    await wrapper.vm.runTask();

    expect(Task.cancelTaskRun).toHaveBeenCalledWith(99, 321, 'LAUNCH_FAILED');
    expect(Task.runTask).not.toHaveBeenCalled();
  });

  it('should not cancel a run that was started', async () => {
    Task.createTaskRun.mockResolvedValue({ id: 654 });
    Task.batchProvisionTask.mockResolvedValue([]);
    Task.runTask.mockResolvedValue({ resource: { id: 654, state: 'QUEUING' } });

    const wrapper = createWrapper({
      data: {
        selectedTask: { namespace: 'segmentation', version: '1.0.0', name: 'Segmentation Task' },
        inputs: { input: { type: 'integer', value: 1 } },
      },
    });

    await wrapper.vm.runTask();

    expect(Task.cancelTaskRun).not.toHaveBeenCalled();
  });
});
