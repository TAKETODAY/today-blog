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

import { KeyOutlined, LockOutlined, UserOutlined } from '@ant-design/icons';
import { Alert, Button, Checkbox, Form, Input, message, Popconfirm } from 'antd';
import 'antd/es/alert/style';
import 'antd/es/button/style';
import 'antd/es/checkbox/style';
import 'antd/es/form/style';
import 'antd/es/input/style';
import 'antd/es/message/style';
import 'antd/es/popconfirm/style';
import React from 'react';
import { userService } from '../services';
import { getStorage, http, removeStorage, saveStorage } from 'core';
import { passkeyStatus, signInWithPasskey, supportsPasskeys } from 'core/passkeys';
import { translate } from '../locales';
import Image from './Image'
import { userSessionMapStateToProps } from "../redux/action-types";
import { updateUserSession } from "../redux/actions";
import { connect } from "react-redux";
import { useDisplayPreferences } from './hooks/useDisplayPreferences';

function getInitialValue() {
  return {
    email: getStorage("lastLogin"),
    remember: true
  }
}

class Login extends React.PureComponent {

  state = { passkeyAvailable: null, pending: null, passkeyFailed: false };

  componentDidMount() {
    this.mounted = true;
    passkeyStatus(http).then(({ enabled, loginAvailable }) => {
      if (this.mounted && enabled) {
        this.setState({ passkeyAvailable: loginAvailable });
      }
    }).catch(() => {
      // A failed status check does not block password sign-in.
    });
  }

  componentWillUnmount() {
    this.mounted = false;
  }

  login = async ({ remember, ...credentials }) => {
    if (this.state.pending) {
      return;
    }
    this.setState({ pending: 'password', passkeyFailed: false });
    try {
      const { data } = await userService.login(credentials);
      if (remember) {
        saveStorage('lastLogin', credentials.email);
      }
      else {
        removeStorage('lastLogin');
      }
      this.props.updateUserSession(data);
    }
    catch (error) {
      message.error(error.message);
    }
    finally {
      if (this.mounted) {
        this.setState({ pending: null });
      }
    }
  };

  loginWithPasskey = async () => {
    if (this.state.pending) {
      return;
    }
    this.setState({ pending: 'passkey', passkeyFailed: false });
    try {
      const user = await signInWithPasskey(http);
      if (user) {
        this.props.updateUserSession(user);
      }
      else if (this.mounted) {
        this.setState({ passkeyAvailable: false });
      }
    }
    catch {
      if (this.mounted) {
        this.setState({ passkeyFailed: true });
      }
    }
    finally {
      if (this.mounted) {
        this.setState({ pending: null });
      }
    }
  };

  loginOther = () => {
    userService.logout().then(res => {
      message.info(translate('auth.signedOut'))
      this.props.updateUserSession(null)
    }).catch(resp => {
      message.error(translate('auth.couldNotSignOut'))
    })
  }

  render() {
    const { userSession, message } = this.props
    const { passkeyAvailable, pending, passkeyFailed } = this.state;
    return (<>
      {userSession ?
        <>
          <div className="login_avatar">
            <h2>{translate('auth.signedIn')}</h2>
            <Image alt={translate('auth.avatar')} className="img-responsive info_avatar" src={userSession.avatar}/>
          </div>
          <Popconfirm title={translate('auth.signOutToUseAnother')} onConfirm={this.loginOther}>
            <Button type="primary" block>{translate('auth.useAnotherAccount')}</Button>
          </Popconfirm>
        </> :
        <>
          <h2 style={{ margin: '10px 10px 25px 10px', textAlign: 'center' }}>{translate('auth.signInTitle')}</h2>
          {message && <Alert message={message} showIcon type="error" style={{ marginBottom: 10 }}/>}
          <Form name="login" initialValues={getInitialValue()} onFinish={this.login}>
            <Form.Item name="email" rules={[
              { required: true, message: translate('auth.enterYourEmailAddress') },
              { type: 'email', message: translate('auth.enterAValidEmailAddress') },
            ]}>
              <Input size="large" placeholder={translate('auth.email')} name="email" prefix={<UserOutlined/>}/>
            </Form.Item>
            <Form.Item name="password" rules={[{ required: true, message: translate('auth.enterYourPassword') }]}>
              <Input.Password size="large" placeholder={translate('auth.password')} name="passwd" prefix={<LockOutlined/>}/>
            </Form.Item>
            <Form.Item>
              <Form.Item name="remember" valuePropName="checked" noStyle>
                <Checkbox>{translate('auth.rememberEmail')}</Checkbox>
              </Form.Item>
              <Popconfirm title={translate('auth.passwordResetIsNotAvailable')}>
                <a style={{ float: 'right' }}>{translate('auth.forgotPassword')}</a>
              </Popconfirm>
            </Form.Item>
            <Button type="primary" htmlType="submit" block loading={pending === 'password'} disabled={pending === 'passkey'}>
              {translate('auth.signIn')}
            </Button>
          </Form>
          {passkeyAvailable === false && (
            <Alert showIcon type="info" message={translate('auth.noPasskeys')} style={{ marginTop: 12 }}/>
          )}
          {passkeyAvailable === true && (
            <div style={{ marginTop: 12 }}>
              {passkeyFailed && (
                <Alert showIcon type="error" message={translate('auth.passkeyFailed')} style={{ marginBottom: 12 }}/>
              )}
              {supportsPasskeys() ? (
                <Button block icon={<KeyOutlined/>} loading={pending === 'passkey'} disabled={pending === 'password'}
                        onClick={this.loginWithPasskey}>
                  {translate('auth.signInWithPasskey')}
                </Button>
              ) : (
                <Alert showIcon type="info" message={translate('auth.passkeyUnsupported')}/>
              )}
            </div>
          )}
        </>
      }
    </>)
  }

}

const ConnectedLogin = connect(userSessionMapStateToProps, {
  updateUserSession
})(Login)

export default function LocalizedLogin(props) {
  const displayPreferences = useDisplayPreferences();
  return <ConnectedLogin {...props} displayPreferences={displayPreferences}/>;
}
