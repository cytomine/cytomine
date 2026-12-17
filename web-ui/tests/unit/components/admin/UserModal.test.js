import { createLocalVue, shallowMount } from '@vue/test-utils';
import VeeValidate from 'vee-validate';
import Buefy from 'buefy';

import UserModal from '@/components/admin/UserModal';
import { flushPromises } from '../../../utils';

vi.mock('@/api', () => ({
  User: class {
    clone() {
      return this;
    }
  },
}));

const failingUser = (status) => ({
  save: vi.fn().mockRejectedValue({ response: { status } }),
  defineRole: vi.fn(),
  clone() {
    return this;
  },
});

describe('UserModal.vue', () => {
  const localVue = createLocalVue();
  localVue.use(VeeValidate);
  localVue.use(Buefy);

  let notify;

  const mountModal = (propsData) => shallowMount(UserModal, {
    localVue,
    propsData,
    mocks: {
      $t: (message) => message,
      $notify: notify,
    },
  });

  const save = async (wrapper, user) => {
    wrapper.vm.$validator.validateAll = vi.fn().mockResolvedValue(true);
    wrapper.setData({ internalUser: user });
    await wrapper.vm.save();
    await flushPromises();
  };

  beforeEach(() => {
    notify = vi.fn();
    vi.spyOn(console, 'log').mockImplementation(() => {});
  });

  it('explains that a username cannot be reused when creating a user conflicts', async () => {
    const wrapper = mountModal({ active: true });

    await save(wrapper, failingUser(409));

    expect(notify).toHaveBeenCalledWith({ type: 'error', text: 'notif-error-user-username-not-reusable' });
  });

  it('shows the generic creation error for other failures', async () => {
    const wrapper = mountModal({ active: true });

    await save(wrapper, failingUser(500));

    expect(notify).toHaveBeenCalledWith({ type: 'error', text: 'notif-error-user-creation' });
  });

  it('shows the generic update error when updating a user conflicts', async () => {
    const user = failingUser(409);
    const wrapper = mountModal({ active: true, user });

    await save(wrapper, user);

    expect(notify).toHaveBeenCalledWith({ type: 'error', text: 'notif-error-user-update' });
  });
});
