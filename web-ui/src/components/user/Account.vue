<template>
<div class="content-wrapper">
  <b-loading :is-full-page="false" :model-value="loading" />
  <template v-if="!loading">
  <div class="panel">
    <p class="panel-heading">
      <i class="fas fa-user" aria-hidden="true"></i>
      {{ $t('profile') }}
    </p>
    <div class="panel-block">
      <form @submit.prevent="editDetails()">
        <b-field :label="$t('id')" horizontal v-if="currentAccount.isDeveloper">
          {{currentUser.id}}
        </b-field>

        <b-field :label="$t('username')" horizontal>
          <b-input :model-value="updatedAccount.username" disabled />
        </b-field>

        <b-field :label="$t('role')" horizontal>
          <span class="tag" :class="role.class">{{$t(role.label)}}</span>
        </b-field>

        <field :form="form" name="lastName" :validators="requiredRule" v-slot="{field, state}">
          <b-field
            :label="$t('lastname')"
            horizontal
            :type="{'is-danger': !!state.meta.errors.length}"
            :message="state.meta.errors[0]"
          >
            <b-input :model-value="state.value" @update:model-value="field.handleChange" />
          </b-field>
        </field>

        <field :form="form" name="firstName" :validators="requiredRule" v-slot="{field, state}">
          <b-field
            :label="$t('firstname')"
            horizontal
            :type="{'is-danger': !!state.meta.errors.length}"
            :message="state.meta.errors[0]"
          >
            <b-input :model-value="state.value" @update:model-value="field.handleChange" />
          </b-field>
        </field>

        <field :form="form" name="email" :validators="emailRules" v-slot="{field, state}">
          <b-field
            :label="$t('email')"
            horizontal
            :type="{'is-danger': !!state.meta.errors.length}"
            :message="state.meta.errors[0]"
          >
            <b-input :model-value="state.value" @update:model-value="field.handleChange" />
          </b-field>
        </field>

        <b-field :label="$t('language')" horizontal>
          <b-select v-model="updatedAccount.locale">
            <option v-for="{value, name} in languages" :key="value" :value="value">
              {{name}}
            </option>
          </b-select>
        </b-field>

        <b-field :label="$t('developer-mode')" horizontal>
          <b-switch v-model="updatedAccount.isDeveloper" class="switch">
            <template v-if="updatedAccount.isDeveloper">{{$t('yes')}}</template>
            <template v-else>{{$t('no')}}</template>
          </b-switch>
        </b-field>

        <b-field grouped position="is-right">
          <div class="control">
            <button class="button is-link" :disabled="!isValid"> {{$t('button-save')}}</button>
          </div>
        </b-field>
      </form>
    </div>
  </div>

  <div class="panel">
    <p class="panel-heading">
      <i class="fas fa-briefcase" aria-hidden="true"></i>
      {{ $t('password') }}
    </p>
    <div class="panel-block">
        <b-message v-if="credentialsError || this.passwordCredentials === null" type="is-danger" has-icon icon-size="is-small">
          {{$t('failed-to-retrieve-credentials')}}
        </b-message>
        <template v-else>
          <b-field
            :label="$t('password-current')"
            horizontal
          >
            <template v-if="currentPasswordInfo">
              {{ $t('last-updated-on') }} {{formatMomentDate(Number(currentPasswordInfo.createdDate), 'll LT')}}.
            </template>
            <em v-else>{{ $t('no-password') }}</em>
          </b-field>
          <b-field grouped position="is-right" v-if="passwordCredentials.updateAction">
            <div class="control">
              <button class="button is-link" @click="updatePassword()">
                {{$t('button-change-password')}}
              </button>
            </div>
          </b-field>
        </template>
    </div>
  </div>

  <div class="panel">
    <p class="panel-heading">
      <i class="fas fa-exchange-alt" aria-hidden="true"></i>
      {{ $t('api-keys') }}
    </p>
    <div class="panel-block">
      <b-message v-if="apiKeysError" type="is-danger" has-icon icon-size="is-small">
        {{$t('failed-to-retrieve-api-keys')}}
      </b-message>
      <template v-else>
        <b-field :label="$t('public-key')" horizontal>
          <b-field>
            <b-input :model-value="apiKeys.primaryKey" readonly expanded />
            <p class="control">
              <button class="button" @click="copy(apiKeys.primaryKey)">
                <span class="icon"><i class="far fa-clipboard"></i></span>
                <span>{{$t('button-copy')}}</span>
              </button>
            </p>
          </b-field>
        </b-field>

        <b-field :label="$t('private-key')" horizontal>
          <b-field>
            <b-input :model-value="apiKeys.secondaryKey" readonly expanded />
            <p class="control">
              <button class="button" @click="copy(apiKeys.secondaryKey)">
                <span class="icon"><i class="far fa-clipboard"></i></span>
                <span>{{$t('button-copy')}}</span>
              </button>
            </p>
          </b-field>
        </b-field>

        <b-field grouped position="is-right">
          <div class="control">
            <button class="button is-link" @click="regenerateKeys()">{{$t('regenerate-api-keys')}}</button>
          </div>
        </b-field>
      </template>
    </div>
  </div>
  </template>
</div>
</template>

<script>
import { Field, useForm } from '@tanstack/vue-form';

import { get } from '@/utils/store-helpers';
import { changeLanguageMixin } from '@/lang.js';
import { MyAccount, User } from '@/api';
import { email, required, rules, validateForm } from '@/utils/form.js';
import { rolesMapping } from '@/utils/role-utils';
import { getKeycloak } from '@/keycloak.js';
import { KeycloakRole, UserRole } from '@/constants/UserRole.js';
import { tokenHasResourceRole } from '@/utils/token-utils';
import { useClipboard } from '@vueuse/core';
import { formatMomentDate } from '@/utils/date';

export default {
  // eslint-disable-next-line
  name: 'Account',
  components: { Field },
  mixins: [changeLanguageMixin],
  setup() {
    // Seeded from the account in `created()`: the store is not reachable here.
    const form = useForm({ defaultValues: { lastName: '', firstName: '', email: '' } });
    const { copy } = useClipboard({ legacy: true });
    return {
      form,
      isValid: form.useStore(state => state.isValid),
      requiredRule: { onChange: rules(required) },
      emailRules: { onChange: rules(required, email) },
      copyToClipboard: copy
    };
  },
  data() {
    return {
      updatedAccount: this.$store.state.currentUser.account.clone(),
      credentials: null,
      credentialsError: false,
      apiKeys: null,
      apiKeysError: null,
      loading: true,
      languages: [
        { value: 'en', name:'English' },
        { value: 'fr', name:'Français' },
        { value: 'es', name:'Español' },
        { value: 'nl', name:'Nederlands' },
      ],
    };
  },
  computed: {
    currentUser: get('currentUser/user'),
    currentAccount: get('currentUser/account'),
    role() {
      if (this.$store.getters['currentUser/isActing']) {
        const token = this.$store.state.currentUser.actingAs && this.$store.state.currentUser.actingAs.token;
        let key = tokenHasResourceRole(token, KeycloakRole.ADMIN) ? UserRole.ADMIN
          : tokenHasResourceRole(token, KeycloakRole.USER) ? UserRole.USER : UserRole.GUEST;
        return rolesMapping[key];
      }
      let key = getKeycloak().hasResourceRole(KeycloakRole.ADMIN) ? UserRole.ADMIN
        : getKeycloak().hasResourceRole(KeycloakRole.USER) ? UserRole.USER : UserRole.GUEST;
      return rolesMapping[key];
    },

    passwordCredentials() {
      return this.credentials.find(c => c.type === 'password');
    },
    currentPasswordInfo() {
      if (this.passwordCredentials
        && this.passwordCredentials.userCredentialMetadatas
        && this.passwordCredentials.userCredentialMetadatas.length === 1) {
        return this.passwordCredentials.userCredentialMetadatas[0].credential;
      }
      return null;
    }
  },
  watch: {
  },
  methods: {
    formatMomentDate,
    async editDetails() {
      if (!await validateForm(this.form)) {
        return;
      }

      Object.assign(this.updatedAccount, this.form.state.values);
      try {
        await this.$store.dispatch('currentUser/updateAccount', this.updatedAccount);
        this.changeLanguage(this.currentAccount.locale);
        this.$notify({ type: 'success', text: this.$t('notif-success-user-details-saved') });
      } catch (error) {
        console.log(error);
        this.$notify({ type: 'error', text: this.$t('notif-error-user-details-not-saved') });
      }
    },

    updatePassword() {
      getKeycloak().login({ action: this.passwordCredentials.updateAction });
    },


    copy(value) {
      this.copyToClipboard(value);
      this.$notify({ type: 'success', text: this.$t('notif-success-key-copied') });
    },

    async regenerateKeys() {
      try {
        this.apiKeys = await User.regenerateKeys();
        this.$notify({ type: 'success', text: this.$t('notif-success-keys-regenerated') });
      } catch (err) {
        this.$notify({ type: 'error', text: this.$t('notif-error-keys-not-regenerated') });
      }
    }
  },
  async created() {
    this.form.reset({
      lastName: this.updatedAccount.lastName,
      firstName: this.updatedAccount.firstName,
      email: this.updatedAccount.email
    });
    try {
      this.credentials = await MyAccount.fetchCredentials();
    } catch (error) {
      this.credentialsError = true;
    }
    try {
      this.apiKeys = await User.fetchCurrentUserKeys();
    } catch (error) {
      this.apiKeysError = true;
    }
    this.loading = false;
  }
};
</script>

<style scoped>
.panel {
  max-width: 80em;
  margin-left: auto;
  margin-right: auto;
}

.fas {
  margin-right: 0.3em;
}

input.hidden {
  display: none;
}
</style>
