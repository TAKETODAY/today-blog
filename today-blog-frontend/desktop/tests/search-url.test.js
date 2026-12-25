import { createSearchUrl } from '../src/utils/search';
import ArticleService from '../src/services/ArticleService';
import { http } from 'core';

vi.mock('core', () => ({
  getCacheable: vi.fn(),
  http: {
    get: vi.fn(),
  },
}));

const articleService = new ArticleService();

const queries = ['C++', '研发 & 测试', '版本#1'];

test.each(queries)('keeps the search query unchanged in the search URL: %s', query => {
  const url = new URL(createSearchUrl(query), 'https://blog.example.test');

  expect(url.searchParams.get('q')).toBe(query);
});

test.each(queries)('passes the search query to the suggestion request unchanged: %s', query => {
  articleService.search(query);

  expect(http.get).toHaveBeenCalledWith('/api/articles', {
    params: { q: query },
  });
  http.get.mockClear();
});

test.each(queries)('passes the search query and pagination to the result request unchanged: %s', query => {
  articleService.searchPageable(query, 2, 20);

  expect(http.get).toHaveBeenCalledWith('/api/articles', {
    params: { q: query, page: 2, size: 20 },
  });
  http.get.mockClear();
});
