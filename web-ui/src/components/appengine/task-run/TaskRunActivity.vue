<template>
  <div class="task-run-activity">
    <h2>{{ $t('app-engine.logs.activity') }}</h2>
    <b-loading :is-full-page="false" :active="run.events === undefined" />
    <ul v-if="events.length > 0" class="activity-list">
      <li v-for="(event, index) in events" :key="index" class="activity-item" :class="levelClass(event.level)">
        <div class="activity-line">
          <b-icon :icon="levelIcon(event.level)" size="is-small" :type="levelType(event.level)" />
          <span class="activity-time">{{ formatTime(event.createdAt) }}</span>
          <span class="activity-message">{{ message(event) }}</span>
        </div>
        <dl v-if="hasDetails(event)" class="activity-details">
          <template v-for="(value, key) in event.details">
            <dt :key="`${index}-${key}-key`">{{ key }}</dt>
            <dd :key="`${index}-${key}-value`">{{ value }}</dd>
          </template>
        </dl>
      </li>
    </ul>
    <p v-else-if="run.events !== undefined" class="has-text-grey">{{ $t('app-engine.logs.no-history') }}</p>

    <h2>{{ $t('app-engine.logs.app-output') }}</h2>
    <b-loading :is-full-page="false" :active="run.logs === undefined" />
    <pre v-if="hasOutput" class="logs">{{ run.logs.content }}</pre>
    <p v-else-if="run.logs !== undefined" class="has-text-grey">{{ outputMessage }}</p>
  </div>
</template>

<script>
import Task from '@/utils/appengine/task';
import { formatEvent, hasStarted, EVENT_LEVELS } from '@/utils/appengine/run-events';

export const REFRESH_INTERVAL_MS = 3000;

export default {
  name: 'TaskRunActivity',
  props: {
    run: {
      type: Object,
      required: true,
    },
  },
  data() {
    return {
      timer: null,
    };
  },
  computed: {
    events() {
      return Array.isArray(this.run.events) ? this.run.events : [];
    },
    hasOutput() {
      return Boolean(this.run.logs && this.run.logs.available && this.run.logs.content);
    },
    outputMessage() {
      const started = hasStarted(this.events);
      if (!started && !this.run.isTerminalState()) {
        return this.$t('app-engine.logs.not-started');
      }
      if (!started && this.events.length > 0) {
        return this.$t('app-engine.logs.did-not-start');
      }
      if (!this.run.logs || !this.run.logs.available) {
        return this.$t('app-engine.logs.unavailable');
      }
      return this.$t('app-engine.logs.no-output');
    },
  },
  methods: {
    hasDetails(event) {
      return Boolean(event.details) && Object.keys(event.details).length > 0;
    },
    message(event) {
      return formatEvent(event, this.$t.bind(this), this.$te.bind(this));
    },
    formatTime(value) {
      const date = new Date(value);
      if (Number.isNaN(date.getTime())) {
        return '';
      }
      return date.toLocaleTimeString(this.$i18n ? this.$i18n.locale : undefined);
    },
    levelIcon(level) {
      if (level === EVENT_LEVELS.ERROR) {
        return 'times-circle';
      }
      if (level === EVENT_LEVELS.WARNING) {
        return 'exclamation-triangle';
      }
      return 'check-circle';
    },
    levelType(level) {
      if (level === EVENT_LEVELS.ERROR) {
        return 'is-danger';
      }
      if (level === EVENT_LEVELS.WARNING) {
        return 'is-warning';
      }
      return 'is-success';
    },
    levelClass(level) {
      return `level-${String(level).toLowerCase()}`;
    },
    async refreshState() {
      try {
        const status = await Task.fetchTaskRunStatus(this.run.project, this.run.id);
        if (status && status.state) {
          this.$set(this.run, 'state', status.state);
        }
      } catch {
        return;
      }
    },
    async refresh() {
      await this.refreshState();
      await Promise.all([this.run.fetchEvents(), this.run.fetchLogs()]);
      if (this.run.isTerminalState()) {
        this.stopRefreshing();
      }
    },
    stopRefreshing() {
      if (this.timer) {
        clearInterval(this.timer);
        this.timer = null;
      }
    },
  },
  async mounted() {
    await Promise.all([this.run.fetchEvents(), this.run.fetchLogs()]);
    if (!this.run.isTerminalState()) {
      this.timer = setInterval(this.refresh, REFRESH_INTERVAL_MS);
    }
  },
  beforeDestroy() {
    this.stopRefreshing();
  },
};
</script>

<style scoped>
.task-run-activity h2 {
  margin-top: 0.75rem;
}

.activity-list {
  list-style: none;
  margin: 0 0 1rem;
  padding: 0;
}

.activity-item {
  padding: 0.2rem 0;
  font-size: 0.85rem;
}

.activity-line {
  display: flex;
  align-items: center;
  gap: 0.5rem;
}

.activity-details {
  display: grid;
  grid-template-columns: max-content 1fr;
  gap: 0 0.75rem;
  margin: 0.15rem 0 0.25rem 1.75rem;
  font-family: monospace;
  font-size: 0.75rem;
  color: #7a7a7a;
}

.activity-details dt {
  font-weight: 600;
}

.activity-details dd {
  margin: 0;
  word-break: break-word;
}

.activity-time {
  color: #7a7a7a;
  font-variant-numeric: tabular-nums;
  white-space: nowrap;
}

.activity-message {
  word-break: break-word;
}

.level-error .activity-message {
  color: #cc0f35;
}
</style>
