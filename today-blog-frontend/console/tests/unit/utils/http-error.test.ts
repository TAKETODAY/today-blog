import { AxiosError, CanceledError } from 'axios';
import { message, Modal, notification } from 'antd';
import { describeHttpError } from '../../../../common/http-error';
import { getLocalHttpErrorPresentation, showHttpErrorMessage } from '@/utils/error-handler';
import { http } from '@/utils/http';
import { login } from '@/services/ant-design-pro/login';
import { getPath } from '@/utils/common';

jest.mock('antd', () => ({
  message: { error: jest.fn() },
  Modal: { confirm: jest.fn() },
  notification: { error: jest.fn(), warn: jest.fn() },
}));
jest.mock('@/utils/common', () => ({
  getPath: jest.fn(),
  goToLogin: jest.fn(),
  isNotLoginPage: jest.fn(),
}));
jest.mock('@/utils/site-i18n', () => ({ siteText: key => key }));
jest.mock('nprogress', () => ({ configure: jest.fn(), isStarted: jest.fn(), start: jest.fn(), done: jest.fn() }));

const translate = (key: string) => key;

describe('HTTP error description', () => {
  it('uses the localized field error and keeps the problem code and field metadata', () => {
    const error = { response: { status: 400, data: {
      code: 'request.validation_failed', title: 'Validation failed', detail: 'Invalid input',
      errors: [null, { field: 'email', code: 'NotBlank', detail: 'Enter your email' }],
    } } };
    expect(describeHttpError(error, translate)).toEqual({
      status: 400,
      code: 'request.validation_failed',
      title: 'Validation failed',
      detail: 'Invalid input',
      canceled: false,
      validation: [{ field: 'email', code: 'NotBlank', detail: 'Enter your email' }],
      message: 'Enter your email',
    });
  });

  it.each([
    [{ validation: [{ message: 'Legacy error' }] }, 'Legacy error'],
    [{ validation: { email: 'Missing email' } }, 'Missing email'],
    [{ errors: [], detail: '', message: 'Legacy message' }, 'Legacy message'],
    [{ detail: 123, message: ' ', title: 'Bad input' }, 'Bad input'],
    ['<html>Server response</html>', 'badRequest'],
  ])('handles legacy or malformed response data (%j)', (data, expected) => {
    expect(describeHttpError({ response: { status: 400, data } }, translate).message).toBe(expected);
  });

  it('distinguishes timeouts from other connection failures', () => {
    expect(describeHttpError({ code: 'ETIMEDOUT' }, translate).message).toBe('theRequestTimedOut');
    expect(describeHttpError(undefined, translate).message).toBe('couldNotReachTheServer');
  });
});

describe('Console request failure presentation', () => {
  const defaultAdapter = http.defaults.adapter;

  beforeEach(() => {
    jest.clearAllMocks();
    jest.mocked(getPath).mockReturnValue('/blog/articles');
  });

  afterEach(() => {
    http.defaults.adapter = defaultAdapter;
  });

  function rejectWith(status: number, data: object) {
    http.defaults.adapter = async config => {
      throw new AxiosError('Original Axios message', 'ERR_BAD_REQUEST', config, undefined, {
        data, status, statusText: '', headers: {}, config,
      });
    };
  }

  async function requestError() {
    return http.get('/api/console/articles').catch(error => error);
  }

  it('shows the default notification once and preserves the rejected Axios error', async () => {
    rejectWith(429, { code: 'request.rate_limit_exceeded' });
    const error = await requestError();

    showHttpErrorMessage(error);

    expect(error).toBeInstanceOf(AxiosError);
    expect(error.response.status).toBe(429);
    expect(error.message).toBe('errors.tooManyRequests');
    expect(notification.warn).toHaveBeenCalledTimes(1);
    expect(notification.warn).toHaveBeenCalledWith({ message: 'errors.notice', description: error.message });
    expect(notification.error).not.toHaveBeenCalled();
    expect(message.error).not.toHaveBeenCalled();
  });

  it('uses the problem title and detail in the notification, even with field errors', async () => {
    rejectWith(400, {
      title: 'Invalid settings', detail: 'Check the submitted settings.',
      errors: [{ field: 'site.timezone', detail: 'Enter a valid time zone.' }],
    });

    await expect(http.put('/api/console/settings', {})).rejects.toMatchObject({ message: 'Enter a valid time zone.' });

    expect(notification.warn).toHaveBeenCalledWith({ message: 'Invalid settings', description: 'Check the submitted settings.' });
  });

  it.each([
    [{ title: 'Invalid settings', detail: ' ' }, { message: 'Invalid settings', description: undefined }],
    [{ title: 400, detail: 'Check the settings.' }, { message: 'errors.notice', description: 'Check the settings.' }],
  ])('falls back when a problem field is missing or invalid (%j)', async (data, presentation) => {
    rejectWith(400, data);

    await requestError();

    expect(notification.warn).toHaveBeenCalledWith(presentation);
  });

  it('lets a page show the problem notification without a duplicate global warning', async () => {
    rejectWith(400, { title: 'Invalid setting', detail: 'Check the new value.' });
    const error = await http.put('/api/console/settings/secret', {}, { errorPresentation: 'local' }).catch(failure => failure);

    showHttpErrorMessage(error);
    showHttpErrorMessage(error);

    expect(notification.error).toHaveBeenCalledTimes(1);
    expect(notification.error).toHaveBeenCalledWith({ message: 'Invalid setting', description: 'Check the new value.' });
    expect(notification.warn).not.toHaveBeenCalled();
  });

  it('lets the sign-in form show invalid credentials as an inline error', async () => {
    jest.mocked(getPath).mockReturnValue('/user/login');
    rejectWith(401, { code: 'auth.invalid_credentials', title: 'Sign-in failed', detail: 'Check your email or password' });
    const error = await login({ email: 'editor@example.test', password: 'test password' }).catch(failure => failure);

    expect(getLocalHttpErrorPresentation(error)).toEqual({ message: 'Sign-in failed', description: 'Check your email or password' });
    expect(Modal.confirm).not.toHaveBeenCalled();
    expect(notification.warn).not.toHaveBeenCalled();
  });

  it('shows one dialog for concurrent session failures, including page-owned requests', async () => {
    rejectWith(401, { code: 'auth.required', title: 'Sign in required', detail: 'Sign in to continue.' });
    const errors = await Promise.all([
      requestError(),
      http.get('/api/console/sessions', { errorPresentation: 'local' }).catch(error => error),
    ]);
    errors.forEach(error => showHttpErrorMessage(error));

    expect(Modal.confirm).toHaveBeenCalledTimes(1);
    expect(Modal.confirm).toHaveBeenCalledWith(expect.objectContaining({ title: 'Sign in required' }));
    expect(notification.warn).not.toHaveBeenCalled();
    expect(notification.error).not.toHaveBeenCalled();
    expect(message.error).not.toHaveBeenCalled();
    jest.mocked(Modal.confirm).mock.calls[0][0].onCancel();
  });

  it('keeps a canceled request silent and rejected', async () => {
    const error = new CanceledError();
    http.defaults.adapter = async () => {
      throw error;
    };

    await expect(http.get('/api/console/articles')).rejects.toBe(error);
    showHttpErrorMessage(error);

    expect(notification.warn).not.toHaveBeenCalled();
    expect(notification.error).not.toHaveBeenCalled();
    expect(message.error).not.toHaveBeenCalled();
  });
});
