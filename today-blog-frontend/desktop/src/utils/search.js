export function createSearchUrl(query) {
  const params = new URLSearchParams({ q: query });
  return `/search?${params.toString()}`;
}
