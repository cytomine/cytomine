import Vue from 'vue';
import Model from './model';
import Task from './task';
import { Cytomine } from '@/api';

export default class TaskRun extends Model {
  static get STATES() {
    return {
      CREATED: 'CREATED',
      PROVISIONED: 'PROVISIONED',
      QUEUING: 'QUEUING',
      QUEUED: 'QUEUED',
      PENDING: 'PENDING',
      RUNNING: 'RUNNING',
      FAILED: 'FAILED',
      FINISHED: 'FINISHED',
    };
  }

  static get LOG_TAIL_LINES() {
    return 2000;
  }

  static get TERMINAL_STATES() {
    return new Set([
      this.STATES.FAILED,
      this.STATES.FINISHED,
    ]);
  }

  /** @inheritdoc */
  static get callbackIdentifier() {
    return '/app-engine/project/${project}/task-runs'; // not used
  }

  get uri() {
    if (!this.project) {
      throw new Error('TaskRun.project is required');
    }
    if (this.isNew()) {
      return `/app-engine/project/${this.project}/task-runs`;
      //   return `${this.callbackIdentifier}.json`;
    } else {
      //   return `${this.callbackIdentifier}/${this.id}.json`;
      return `/app-engine/project/${this.project}/task-runs/${this.id}`;
    }
  }

  _initProperties() {
    super._initProperties();
    this.project = null;
    this.user = null;
    this.task = new Task();
    this.state = null;
    this.createdAt = null;
    this.updatedAt = null;
  }

  static async fetchByProject(projectId) {
    let { data } = await Cytomine.instance.api.get(`project/${projectId}/task-runs`);
    return data;
  }

  isFinished() {
    return this.state === TaskRun.STATES.FINISHED;
  }

  isTerminalState() {
    return TaskRun.TERMINAL_STATES.has(this.state);
  }

  async delete() {
    await Cytomine.instance.api.delete(this.uri);
  }

  // Step-2: Provision task / user inputs
  async batchProvisionTask(params) {
    let { data } = await Cytomine.instance.api.put(`${this.uri}/input-provisions`, params);
    return data;
  }

  async singleProvisionTask(paramName, param) {
    let { data } = Cytomine.instance.api.put(`${this.uri}/input-provisions/${paramName}`, param);
    return data;
  }

  // Step-3 Run/Execute the Provisioned Task
  async start() {
    let { data } = await Cytomine.instance.api.post(`${this.uri}/state-actions`, { 'desired': 'RUNNING' });
    return data;
  }

  async fetchInputs() {
    if (this.state === TaskRun.STATES.CREATED) {
      return null;
    }

    const inputs = (await Cytomine.instance.api.get(`${this.uri}/inputs`)).data;
    Vue.set(this, 'inputs', inputs);

    return inputs;
  }

  async fetchOutputs() {
    if (this.state !== TaskRun.STATES.FINISHED) {
      return null;
    }

    const outputs = (await Cytomine.instance.api.get(`${this.uri}/outputs`)).data;
    Vue.set(this, 'outputs', outputs);

    return outputs;
  }

  async fetchSingleIO(parameterName, type) {
    let { data } = await Cytomine.instance.api.get(`${this.uri}/${type}/${parameterName}`, { responseType: 'arraybuffer' });
    return data;
  }

  async fetchLogs(tail = TaskRun.LOG_TAIL_LINES) {
    let logs;
    try {
      logs = (await Cytomine.instance.api.get(`${this.uri}/logs`, { params: { tail } })).data;
    } catch {
      logs = { available: false, content: '' };
    }
    Vue.set(this, 'logs', logs);

    return logs;
  }

  async fetchEvents() {
    let events;
    try {
      events = (await Cytomine.instance.api.get(`${this.uri}/events`)).data;
    } catch {
      events = this.events ?? [];
    }
    Vue.set(this, 'events', events);

    return events;
  }
}
