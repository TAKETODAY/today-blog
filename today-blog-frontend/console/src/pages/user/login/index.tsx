/*
 * Copyright 2017 - 2025 the original author or authors.
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program. If not, see [https://www.gnu.org/licenses/]
 */

import { useSiteTranslation } from '@/utils/use-site-translation';
import { KeyOutlined, LockOutlined, UserOutlined } from '@ant-design/icons';
import { Alert, Button, message, Popconfirm } from 'antd';
import React, { useEffect, useState } from 'react';
import { LoginForm, ProFormCheckbox, ProFormText } from '@ant-design/pro-form';
import { FormattedMessage, history, useIntl, useModel } from '@umijs/max';
import Footer from '@/components/Footer';
import { login } from '@/services/ant-design-pro/login';
import { isBloggerSession } from '@/services/ant-design-pro/blogger-session';
import { passkeyStatus, signInWithPasskey, supportsPasskeys } from '@/services/passkeys';

import styles from './index.less';
import logo from '@/assets/logo.svg';

import { getStorage, removeStorage, saveStorage } from "@/utils";
import { getLocalHttpErrorPresentation } from '@/utils/error-handler';

function getInitialValue() {
  return {
    email: getStorage("lastLogin"),
    remember: true
  }
}

/** 此方法会跳转到 redirect 参数所在的位置 */
const goto = () => {
  if (!history) return;
  setTimeout(() => {
    const redirect = new URLSearchParams(history.location.search).get('redirect');
    history.push(redirect?.startsWith('/') && !redirect.startsWith('//') ? redirect : '/');
  }, 10);
};

const Login: React.FC = () => {
  const [submitting, setSubmitting] = useState(false);
  const [passkeyAvailable, setPasskeyAvailable] = useState(false);
  const [passkeyPending, setPasskeyPending] = useState(false);
  const [errorMessage, setErrorMessage] = useState<ReturnType<typeof getLocalHttpErrorPresentation>>();
  const { setInitialState } = useModel('@@initialState');

  const intl = useIntl();
  const t = useSiteTranslation();

  useEffect(() => {
    let mounted = true;
    passkeyStatus().then(({ enabled, loginAvailable }) => {
      if (mounted) {
        setPasskeyAvailable(enabled && loginAvailable);
      }
    }).catch(() => {
      // The password form is available even when the status request fails.
    });
    return () => {
      mounted = false;
    };
  }, []);

  const handleSubmit = async (values: API.LoginParams) => {
    if (passkeyPending) {
      return;
    }
    setSubmitting(true);
    setErrorMessage(undefined);
    try {
      const { remember, ...credentials } = values;
      const { data: user } = await login(credentials);
      if (!isBloggerSession(user)) {
        setErrorMessage({ message: t('login.unknownError'), description: undefined });
        return;
      }
      if (remember) {
        saveStorage('lastLogin', values.email);
      }
      else {
        removeStorage('lastLogin');
      }
      await completeSignIn(user);
    }
    catch (error) {
      setErrorMessage(getLocalHttpErrorPresentation(error, t('login.unknownError')));
    }
    finally {
      setSubmitting(false)
    }
  };

  const completeSignIn = async (user: API.CurrentUser) => {
    await setInitialState(state => ({ ...state, currentUser: user }));
    message.success(t('login.signedIn'));
    goto();
  };

  const handlePasskey = async () => {
    setErrorMessage(undefined);
    setPasskeyPending(true);
    try {
      const user = await signInWithPasskey();
      if (isBloggerSession(user)) {
        await completeSignIn(user);
      }
      else if (user === null) {
        setPasskeyAvailable(false);
      }
      else {
        setErrorMessage({ message: t('passkey.signInFailed'), description: undefined });
      }
    }
    catch (error) {
      setErrorMessage(getLocalHttpErrorPresentation(error, t('passkey.signInFailed')));
    }
    finally {
      setPasskeyPending(false);
    }
  };

  return (
      <div className={styles.container}>
        <div className={styles.content}>

          <LoginForm
              logo={logo}
              title={t('login.todayBLOGAdmin')}
              subTitle={intl.formatMessage({ id: 'pages.layouts.userLayout.title' })}
              initialValues={getInitialValue()}
              onFinish={async (values) => {
                await handleSubmit(values as API.LoginParams);
              }}
              message={errorMessage && (
                  <Alert type="error" showIcon style={{ marginBottom: 24 }} {...errorMessage}/>
              )}
              submitter={{ submitButtonProps: { disabled: passkeyPending } }}
          >

            {/*输入框*/}
            <>
              <ProFormText
                  name="email"
                  fieldProps={{
                    size: 'large',
                    autoComplete: 'username',
                    prefix: <UserOutlined className={styles.prefixIcon}/>,
                  }}
                  placeholder={intl.formatMessage({
                    id: 'pages.login.username.placeholder',
                    defaultMessage: '请输入用户名',
                  })}
                  rules={[
                    {
                      required: true,
                      message: (
                          <FormattedMessage
                              id="pages.login.username.required"
                              defaultMessage="请输入用户名!"
                          />
                      ),
                    },
                  ]}
              />
              <ProFormText.Password
                  name="password"
                  fieldProps={{
                    size: 'large',
                    prefix: <LockOutlined className={styles.prefixIcon}/>,
                    autoComplete: 'current-password',
                  }}
                  placeholder={intl.formatMessage({
                    id: 'pages.login.password.placeholder',
                    defaultMessage: '请输入密码',
                  })}
                  rules={[
                    {
                      required: true,
                      message: (
                          <FormattedMessage
                              id="pages.login.password.required"
                              defaultMessage="请输入密码！"
                          />
                      ),
                    },
                  ]}
              />
            </>
            {/*登录选项*/}
            <div style={{ marginBottom: 24 }}>
              <ProFormCheckbox noStyle name="remember">
                <FormattedMessage id="pages.login.rememberMe" defaultMessage="记住邮箱"/>
              </ProFormCheckbox>
              <Popconfirm title={t('login.passwordResetIsNotAvailable')}>
                <a style={{ float: 'right' }}>
                  <FormattedMessage id="pages.login.forgotPassword" defaultMessage="忘记密码"/>
                </a>
              </Popconfirm>
            </div>

            {passkeyAvailable && (
                <div style={{ marginBottom: 16 }}>
                  {supportsPasskeys() ? (
                      <Button block size="large" htmlType="button" icon={<KeyOutlined />}
                              loading={passkeyPending} disabled={submitting} onClick={handlePasskey}>
                        {t('passkey.signIn')}
                      </Button>
                  ) : (
                      <Alert showIcon type="info" message={t('passkey.unsupportedLogin')}/>
                  )}
                </div>
            )}

          </LoginForm>

        </div>
        <Footer/>
      </div>
  );
};

export default Login;
