import React from 'react';
import ReactDOM from 'react-dom';
import { cleanup, render, screen, fireEvent, waitFor } from '@testing-library/react';
import { Provider } from 'react-redux';
import { MemoryRouter } from 'react-router-dom';
import { createStore } from 'redux';
import { Modal } from 'antd';
import Header from '../src/components/Header';

vi.mock('../src/components/Search', () => ({ default: () => <input aria-label="搜索文章"/> }));

beforeEach(() => {
  vi.spyOn(navigator, 'languages', 'get').mockReturnValue(['zh-CN']);
});

afterEach(() => {
  cleanup();
  vi.restoreAllMocks();
});

function renderHeader(session = null) {
  const store = createStore((state = {
     user: { session }, settings: {},
    article: { categories: [{ name: '后端', articleCount: 3 }], labels: [{ name: 'Java' }] },
  }) => state);
  return render(<Provider store={store}><MemoryRouter future={{ v7_startTransition: true, v7_relativeSplatPath: true }}><Header/></MemoryRouter></Provider>);
}

test('renders navigation without the deprecated Menu children API', async () => {
  const error = vi.spyOn(console, 'error').mockImplementation(() => {});
  try {
    renderHeader();
    expect(screen.getByRole('link', { name: /首页/ })).toHaveAttribute('href', '/');
    expect(screen.getByRole('link', { name: /登录/ })).toHaveAttribute('href', '/login');
    expect(screen.getByRole('link', { name: /订阅/ })).toHaveAttribute('href', expect.stringMatching(/\/feed\.atom$/));
    expect(screen.getByText('分类')).toBeInTheDocument();
    expect(screen.getByText('标签')).toBeInTheDocument();
    await waitFor(() => expect(error.mock.calls.flat().join(' ')).not.toMatch(/\[antd: Menu\].*children/));
  }
  finally { error.mockRestore(); }
});

test('shows the blogger menu and logout for an authenticated session', async () => {
  const confirm = vi.spyOn(Modal, 'confirm').mockImplementation(() => ({}));
  const findDOMNode = vi.spyOn(ReactDOM, 'findDOMNode');
  try {
    renderHeader({ id: 42, avatar: '/avatar.png' });
    fireEvent.click(screen.getByAltText('pic'));
    await waitFor(() => expect(screen.getByText('安全退出')).toBeInTheDocument());
    expect(screen.getByText('写文章')).toBeInTheDocument();
    expect(screen.getByText('后台管理')).toBeInTheDocument();
    fireEvent.click(screen.getByText('安全退出'));
    expect(confirm).toHaveBeenCalledWith(expect.objectContaining({ title: '安全退出' }));
    expect(findDOMNode).not.toHaveBeenCalled();
  }
  finally {
    confirm.mockRestore();
    findDOMNode.mockRestore();
  }
});
