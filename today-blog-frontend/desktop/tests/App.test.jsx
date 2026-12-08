import React from 'react';
import { cleanup, fireEvent, render, screen } from '@testing-library/react';
import { Provider } from 'react-redux';
import { MemoryRouter } from 'react-router-dom';
import { createStore } from 'redux';
import App from '../src/App';
import { setDefaultSiteSettings } from '../../common/visitor-preferences';

vi.mock('../src/components/Footer', () => ({ default: () => <footer>footer</footer> }));
vi.mock('../src/components/Header', () => ({ default: () => <header>header</header> }));

vi.mock('../src/components/hooks', () => ({
  useUserSession: () => [null],
}));

vi.mock('../src/layouts', () => ({
  ArticleLayout: ({ children }) => <section data-testid="article-layout">{children}</section>,
  SearchLayout: ({ children }) => <section data-testid="search-layout">{children}</section>,
}));

vi.mock('../src/pages', () => ({
  ArticleDetail: () => <div>article detail</div>,
  CategoriesDetail: () => <div>category detail</div>,
  ErrorPage: ({ status }) => <div>error {status}</div>,
  Home: () => <div>home</div>,
  LabelsDetail: () => <div>tag detail</div>,
  Login: () => <div>login</div>,
  Search: () => <div>search</div>,
}));

vi.mock('core', () => ({
  http: { post: vi.fn() },
}));

afterEach(() => {
  cleanup();
  localStorage.clear();
  setDefaultSiteSettings();
  vi.restoreAllMocks();
  document.documentElement.removeAttribute('lang');
});

function renderApp(path) {
  const store = createStore((state = {}) => state);
  return render(
    <Provider store={store}>
      <MemoryRouter future={{ v7_startTransition: true, v7_relativeSplatPath: true }} initialEntries={[path]}>
        <App />
      </MemoryRouter>
    </Provider>
  );
}

test.each([
  ['/', 'home'],
  ['/articles/123', 'article detail'],
  ['/categories/tech', 'category detail'],
  ['/tags/react', 'tag detail'],
  ['/search', 'search'],
  ['/login', 'login'],
])('renders the %s route', (path, text) => {
  renderApp(path);
  expect(screen.getByText(text)).toBeInTheDocument();
});

test('redirects an unknown route to not-found', () => {
  renderApp('/unknown');
  expect(screen.getByText('error 404')).toBeInTheDocument();
});

test('switches language directly from the menu without changing the saved time zone', async () => {
  vi.spyOn(navigator, 'languages', 'get').mockReturnValue(['zh-CN']);
  setDefaultSiteSettings({ 'site.locale': 'en-US' });
  localStorage.setItem('today-blog.timezone', 'America/New_York');
  renderApp('/');

  const trigger = screen.getByRole('button', { name: '切换语言' });
  expect(trigger).toHaveAttribute('aria-expanded', 'false');
  fireEvent.click(trigger);
  expect(await screen.findByRole('menuitemradio', { name: '跟随浏览器', checked: true })).toBeInTheDocument();
  fireEvent.click(screen.getByRole('menuitemradio', { name: '站点默认语言' }));

  expect(screen.getByRole('button', { name: 'Change language' })).toHaveAttribute('aria-expanded', 'false');
  expect(document.documentElement).toHaveAttribute('lang', 'en-US');
  expect(screen.queryByRole('dialog')).not.toBeInTheDocument();
  expect(localStorage.getItem('today-blog.locale')).toBe('site');
  expect(localStorage.getItem('today-blog.timezone')).toBe('America/New_York');

  fireEvent.click(trigger);
  expect(await screen.findByRole('menuitemradio', { name: 'Site language', checked: true })).toBeInTheDocument();
  fireEvent.click(screen.getByRole('menuitemradio', { name: 'Browser language' }));
  expect(screen.getByRole('button', { name: '切换语言' })).toBeInTheDocument();
  expect(localStorage.getItem('today-blog.locale')).toBeNull();
});

test('opens the independent time zone selector from the language menu', async () => {
  const getComputedStyle = window.getComputedStyle.bind(window);
  vi.spyOn(window, 'getComputedStyle').mockImplementation(element => getComputedStyle(element));
  localStorage.setItem('today-blog.locale', 'site');
  localStorage.setItem('today-blog.timezone', 'America/New_York');
  renderApp('/');

  expect(screen.queryByRole('combobox', { name: '显示时区' })).not.toBeInTheDocument();
  fireEvent.click(screen.getByRole('button', { name: '切换语言' }));
  fireEvent.click(await screen.findByRole('menuitem', { name: '显示时区' }));

  expect(await screen.findByRole('dialog', { name: '显示时区' })).toBeInTheDocument();
  expect(screen.getByText('America/New_York')).toBeInTheDocument();
  fireEvent.mouseDown(screen.getByRole('combobox', { name: '显示时区' }));
  fireEvent.click(await screen.findByText('站点默认时区'));
  expect(localStorage.getItem('today-blog.locale')).toBe('site');
  expect(localStorage.getItem('today-blog.timezone')).toBeNull();
});
