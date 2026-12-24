import React from 'react';
import { cleanup, fireEvent, render, waitFor } from '@testing-library/react';
import { Provider } from 'react-redux';
import { MemoryRouter } from 'react-router-dom';
import { createStore } from 'redux';
import Search from '../src/pages/Search';
import { articleService } from '../src/services';
import { updateNavigations } from '../src/redux/actions';
import { createSearchUrl } from '../src/utils/search';

vi.mock('../src/components/ArticleList', () => ({
  default: ({ title }) => <div>{title}</div>,
}));
vi.mock('../src/services', () => ({
  articleService: {
    searchPageable: vi.fn(),
  },
}));
vi.mock('../src/redux/actions', () => ({
  updateNavigations: vi.fn(navigations => ({ type: 'update-navigation', navigations })),
}));
vi.mock('../src/utils/common', () => ({ setTitle: vi.fn() }));
vi.mock('core', () => ({
  extractData: response => response.data,
  getQuery: (name, search) => new URLSearchParams(search || window.location.search).get(name),
  scrollTop: vi.fn(),
}));

function renderSearchPage(query) {
  const path = createSearchUrl(query);
  window.history.pushState({}, '', path);

  const store = createStore((state = { navigation: [] }, action) => {
    if (action.type === 'update-navigation') {
      return { ...state, navigation: action.navigations };
    }
    return state;
  });

  articleService.searchPageable.mockResolvedValue({
    data: { total: 30, current: 1, size: 10, data: [] },
  });

  return render(
    <Provider store={store}>
      <MemoryRouter initialEntries={[path]}>
        <Search />
      </MemoryRouter>
    </Provider>
  );
}

beforeEach(() => {
  vi.clearAllMocks();
  window.matchMedia = vi.fn().mockImplementation(media => ({
    matches: false,
    media,
    addListener: vi.fn(),
    removeListener: vi.fn(),
    addEventListener: vi.fn(),
    removeEventListener: vi.fn(),
  }));
});

afterEach(() => {
  cleanup();
  window.history.pushState({}, '', '/');
});

test.each(['C++', '研发 & 测试', '版本#1'])('keeps %s unchanged in search-page requests and navigation', async query => {
  renderSearchPage(query);

  await waitFor(() => expect(articleService.searchPageable).toHaveBeenCalledWith(query, 1, 10));
  expect(updateNavigations).toHaveBeenCalledWith([
    { labelKey: 'navigation.search', url: '/search' },
    { name: query, url: createSearchUrl(query) },
  ]);

  fireEvent.click(document.querySelector('.ant-pagination-next button'));

  await waitFor(() => expect(articleService.searchPageable).toHaveBeenLastCalledWith(query, 2, 10));
});
