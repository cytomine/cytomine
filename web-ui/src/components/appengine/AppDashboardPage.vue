<template>
  <div class="content-wrapper">
    <div class="panel">
      <p class="panel-heading">{{ $t('app-dashboard') }}</p>

      <section class="panel-block">
        <b-table
          ref="table"
          :current.sync="currentPage"
          :data="taskRuns"
          :paginated="true"
          :per-page="perPage"
          pagination-size="is-small"
          detailed
          @details-open="onDetailsOpen"
        >
          <template #default="{ row: run }">
            <b-table-column :label="$t('app-name')">
              <router-link :to="`/apps/${run.task.namespace}/${run.task.version}`">
                {{ run.task.name }} ({{ run.task.version }})
              </router-link>
            </b-table-column>

            <b-table-column :label="$t('launched-by')" field="user.username" sortable>
              {{ run.user.username }}
            </b-table-column>

            <b-table-column :label="$t('execution-date')" field="createdAt" sortable>
              {{ formatDate(run.createdAt) }}
            </b-table-column>

            <b-table-column :label="$t('status')" field="state" centered sortable>
              <span class="tag" :class="stateClass(run.state)">
                {{ run.state }}
              </span>
              <p v-if="failureReason(run)" class="failure-reason">{{ failureReason(run) }}</p>
            </b-table-column>

            <b-table-column :label="$t('actions')" centered>
              <div class="buttons is-centered">
                <button class="button is-small is-info is-light" @click="handleViewLogs(run)">
                  {{ $t('view-logs') }}
                </button>
                <button v-if="currentUser.username == 'admin'" class="button is-small is-danger is-light" @click="handleDelete(run)">
                  <b-icon icon="trash" class="has-text-white" />
                </button>
              </div>
            </b-table-column>
          </template>

          <template #detail="{ row: run }">
            <b-tabs v-model="run._activeTab" type="is-boxed" size="is-small">

              <b-tab-item :label="`${$t('app-engine.inputs.title')} / ${$t('app-engine.outputs.title')}`">
                <div class="columns">
                  <div class="column">
                    <h2>{{ $t('app-engine.inputs.title') }}</h2>
                    <b-loading :is-full-page="false" :active="run.inputs === null" />
                    <task-run-parameters-table
                      v-if="run.inputs !== null"
                      :parameters="run.inputs"
                      :project-id="run.project"
                      type="input"
                    />
                  </div>
                  <div class="column">
                    <h2>{{ $t('app-engine.outputs.title') }}</h2>
                    <p v-if="run._outputsError" class="has-text-danger">
                      {{ $t('app-engine.outputs.import-failed') }}
                    </p>
                    <template v-else>
                      <b-loading :is-full-page="false" :active="run.outputs === null" />
                      <task-run-parameters-table
                        v-if="run.outputs !== null"
                        :parameters="run.outputs"
                        :project-id="run.project"
                        type="output"
                      />
                    </template>
                  </div>
                </div>
              </b-tab-item>

              <b-tab-item :label="$t('logs')">
                <task-run-activity :run="run" />
              </b-tab-item>
            </b-tabs>
          </template>
        </b-table>
      </section>
    </div>
  </div>
</template>

<script>
import Task from '@/utils/appengine/task';
import TaskRun from '@/utils/appengine/task-run';
import TaskRunActivity from '@/components/appengine/task-run/TaskRunActivity.vue';
import TaskRunParametersTable from '@/components/appengine/task-run/TaskRunParametersTable.vue';
import { formatEvent, lastError } from '@/utils/appengine/run-events';
import { get } from '@/utils/store-helpers';
import { formatDate } from '@/utils/date';

export default {
  name: 'AppDashboardPage',
  components: {
    TaskRunActivity,
    TaskRunParametersTable,
  },
  data() {
    return {
      taskRuns: [],
      currentPage: 1,
      perPage: 10,
    };
  },
  computed: {
    currentProject: get('currentProject/project'),
    currentUser: get('currentUser/user'),
  },
  methods: {
    async fetchTaskRuns() {
      let taskRuns = await TaskRun.fetchByProject(this.currentProject.id);
      taskRuns.sort((a, b) => new Date(b.createdAt) - new Date(a.createdAt));

      this.taskRuns = await Promise.all(
        taskRuns.map(async ({ project, taskRunId, user }) => {
          let taskRun = await Task.fetchTaskRunStatus(this.currentProject.id, taskRunId);
          return new TaskRun({ ...taskRun, project, user });
        })
      );

      await Promise.all(
        this.taskRuns
          .filter(run => run.state === TaskRun.STATES.FAILED)
          .map(run => run.fetchEvents())
      );
    },
    async onDetailsOpen(taskRun) {
      this.$set(taskRun, '_activeTab', taskRun._activeTab ?? 0);

      const loadInputs = async () => {
        if (!taskRun.inputs) {
          try {
            await taskRun.fetchInputs();
          } catch {
            this.$set(taskRun, 'inputs', []);
          }
        }
      };

      const loadOutputs = async () => {
        if (!taskRun.outputs) {
          try {
            this.$set(taskRun, '_outputsError', false);
            await taskRun.fetchOutputs();
          } catch {
            this.$set(taskRun, '_outputsError', true);
          }
        }
      };

      await Promise.all([loadInputs(), loadOutputs()]);
    },
    failureReason(run) {
      if (run.state !== TaskRun.STATES.FAILED) {
        return null;
      }
      const event = lastError(run.events);
      return event ? formatEvent(event, this.$t.bind(this), this.$te.bind(this)) : null;
    },
    formatDate(date) {
      return formatDate(date, this.$i18n.locale);
    },
    stateClass(state) {
      const map = {
        created: 'is-light',
        provisioned: 'is-info is-light',
        queuing: 'is-warning is-light',
        queued: 'is-warning',
        running: 'is-primary',
        pending: 'is-warning is-light',
        failed: 'is-danger',
        finished: 'is-success',
      };
      return map[state.toLowerCase()] ?? 'is-light';
    },
    async handleViewLogs(run) {
      this.$set(run, '_activeTab', 1);
      await this.onDetailsOpen(run);
      this.$refs.table.openDetailRow(run);
    },
    handleDelete(run) {
      this.$buefy.dialog.confirm({
        title: this.$t('confirm-deletion'),
        message: this.$t('confirm-deletion-run'),
        type: 'is-danger',
        confirmText: this.$t('button-confirm'),
        cancelText: this.$t('button-cancel'),
        onConfirm: () => {
          run.delete();
          this.taskRuns = this.taskRuns.filter(tr => tr.id !== run.id);
        },
      });
    },
  },
  async created() {
    await this.fetchTaskRuns();
  },
};
</script>

<style>
.failure-reason {
  font-size: 0.75rem;
  color: #cc0f35;
  margin-top: 0.25rem;
}

.logs {
  font-size: 0.75rem;
  padding: 1rem;
  border-radius: 4px;
  overflow-y: auto;
  white-space: pre-wrap;
  word-break: break-all;
}
</style>
