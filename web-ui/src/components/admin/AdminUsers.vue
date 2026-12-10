<template>
<div>
  <b-loading :is-full-page="false" :model-value="loading" />
  <template v-if="!loading">
    <b-message v-if="error" type="is-danger" has-icon icon-size="is-small">
      <h2> {{ $t('error') }} </h2>
      <p> {{ $t('unexpected-error-info-message') }} </p>
    </b-message>
    <template v-else>
      <div class="columns">
        <div class="column is-one-quarter">
          <b-input v-model="searchString" :placeholder="$t('search-placeholder')" type="search" icon="search" />
        </div>

        <div class="column is-one-half has-text-right-desktop">
          <button class="button is-link" @click="startUserCreation()">
            {{$t('button-new-user')}}
          </button>
        </div>
      </div>

      <cytomine-table
        :collection="userCollection"
        v-model:currentPage="currentPage"
        v-model:perPage="perPage"
        v-model:sort="sortField"
        v-model:order="sortOrder"
        :detailed=true
        :revision="revision"
      >

        <b-table-column v-slot="{row: user}" field="username" :label="$t('username')" sortable width="100">
          {{user.username}}
        </b-table-column>

        <b-table-column v-slot="{row: user}" field="fullName" :label="$t('name')" sortable width="150">
          {{user.fullName}}
        </b-table-column>

        <b-table-column v-slot="{row: user}" field="role" :label="$t('role')" width="50">
          <span class="tag" :class="getRoleData(user).class">{{$t(getRoleData(user).label)}}</span>
        </b-table-column>

        <b-table-column v-slot="{row: user}" field="email" :label="$t('email')" sortable width="150">
          <a :href="`mailto:${user.email}`">{{ user.email }}</a>
        </b-table-column>

        <b-table-column v-slot="{row: user}" field="origin" :label="$t('source')" centered sortable width="50">
          <span :class="['tag', 'is-grey']">
            {{displayMemberOrigin(user)}}
          </span>
        </b-table-column>

        <b-table-column v-slot="{row: user}" field="created" :label="$t('created')" sortable width="150">
          {{formatMomentDate(Number(user.created), 'll LT')}}
        </b-table-column>

        <b-table-column v-slot="{row: user}" field="updated" :label="$t('updated')" sortable width="150">
          <template v-if="user.updated">{{formatMomentDate(Number(user.updated), 'll LT')}}</template>
          <template v-else>-</template>
        </b-table-column>

        <b-table-column v-slot="{row: user}" label="" width="180">
          <div class="buttons">
            <button class="button is-link is-small" @click="startUserEdition(user)">
              {{$t('button-edit')}}
            </button>
            <button
              class="button is-link is-small"
              :data-testid="'connect-as-' + user.username"
              @click="connectAs(user)"
              v-if="canConnectAs(user)">
              {{$t('button-connect-as')}}
            </button>
            <button class="button is-link is-danger is-small" @click="deleteUser(user)" v-if="canDelete(user)">
              {{$t('button-delete')}}
            </button>
          </div>
        </b-table-column>

        <template #detail="{row: user}">
          <user-details :user="user" />
        </template>

        <template #empty>
          <div class="content has-text-grey has-text-centered">
            <p>{{$t('no-user-fitting-criteria')}}</p>
          </div>
        </template>
      </cytomine-table>

      <user-modal v-model:active="modal" :user="editedUser" @addUser="refreshUsers" @updateUser="updateUser" />
    </template>
  </template>
</div>
</template>

<script>

import CytomineTable from '@/components/utils/CytomineTable.vue';
import { UserCollection } from '@/api';
import UserModal from './UserModal.vue';
import UserDetails from './UserDetails.vue';
import { rolesMapping } from '@/utils/role-utils';
import { formatMomentDate } from '@/utils/date';

export default {
  name: 'admin-users',
  components: {
    CytomineTable,
    UserModal,
    UserDetails
  },
  data() {
    return {
      loading: true,
      error: false,
      addUserModal: false,
      searchString: '',
      currentPage: 1,
      perPage: 25,
      sortField: 'username',
      sortOrder: '',
      revision: 0,
      modal: false,
      editedUser: null
    };
  },
  computed: {
    roles() {
      return rolesMapping;
    },
    userCollection() {
      let collection = new UserCollection({
        withRoles: true
      });
      if (this.searchString) {
        collection['fullName'] = {
          ilike: this.searchString
        };
      }

      return collection;
    }
  },
  methods: {
    formatMomentDate,
    canDelete(user) {
      const protectedUsers = ['admin', 'ImageServer1'];
      return !protectedUsers.includes(user.username);
    },
    canConnectAs(user) {
      const currentUser = this.$store.state.currentUser.user;
      return user.username !== 'ImageServer1'
        && (!currentUser || String(user.id) !== String(currentUser.id));
    },
    connectAs(user) {
      this.$buefy.dialog.confirm({
        title: this.$t('button-connect-as'),
        message: this.$t('connect-as-confirmation', { username: user.username }),
        confirmText: this.$t('button-connect-as'),
        type: 'is-warning',
        hasIcon: true,
        onConfirm: async () => {
          try {
            await this.$store.dispatch('currentUser/connectAs', user.id);
            window.location.assign('/');
          } catch (error) {
            console.log(error);
            this.$notify({ type: 'error', text: this.$t('notif-error-connect-as') });
          }
        }
      });
    },
    displayMemberOrigin(member) {
      let key;
      if (member.origin === 'BOOTSTRAP') {
        key = 'system';
      } else {
        key = 'manual';
      }

      return this.$t(key);
    },
    getRoleData(user) {
      return this.roles[user.role];
    },
    startUserCreation() {
      this.editedUser = null;
      this.modal = true;
    },
    refreshUsers() {
      this.revision++;
    },
    startUserEdition(user) {
      this.editedUser = user;
      this.modal = true;
    },
    updateUser(user) {
      this.revision++;
      this.editedUser.populate(user);
    },
    async deleteUser(user) {
      this.$buefy.dialog.confirm({
        title: this.$t('delete-user'),
        message: this.$t('delete-user-confirmation', { username: user.username }),
        confirmText: this.$t('button-delete'),
        type: 'is-danger',
        hasIcon: true,
        onConfirm: async () => {
          try {
            await user.delete();
            this.$notify({ type: 'success', text: this.$t('notif-success-user-deletion') });
            this.refreshUsers();
          } catch (error) {
            console.log(error);
            this.$notify({ type: 'error', text: this.$t('notif-error-user-deletion') });
          }
        }
      });
    }
  },
  async created() {
    this.revision++;
    this.loading = false;
  }
};
</script>
