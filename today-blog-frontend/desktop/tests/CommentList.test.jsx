import React from 'react';
import { act, render, screen } from '@testing-library/react';
import CommentList from '../src/components/comment/List';
import { setVisitorPreference } from '../../common/visitor-preferences';

vi.mock('../src/components/index', () => ({
  Image: props => <img {...props} />,
}));

afterEach(() => {
  vi.restoreAllMocks();
  setVisitorPreference('locale', null);
});

test('comment and reply times update when the display language changes', () => {
  vi.spyOn(Date, 'now').mockReturnValue(Date.parse('2026-12-08T12:00:00Z'));
  setVisitorPreference('locale', 'zh-CN');
  render(<CommentList data={[
    {
      id: 1, commenter: 'Alice', createAt: '2026-12-08T10:00:00Z',
      replies: [{ id: 2, commenter: 'Bob', createAt: '2026-12-08T11:55:00Z' }],
    },
  ]} />);

  expect(screen.getByText('2 小时前')).toBeInTheDocument();
  expect(screen.getByText('5 分钟前')).toBeInTheDocument();

  act(() => {
    setVisitorPreference('locale', 'en-US');
  });

  expect(screen.getByText('2 hours ago')).toBeInTheDocument();
  expect(screen.getByText('5 minutes ago')).toBeInTheDocument();

  act(() => {
    setVisitorPreference('locale', 'zh-CN');
  });

  expect(screen.getByText('2 小时前')).toBeInTheDocument();
  expect(screen.getByText('5 分钟前')).toBeInTheDocument();
});
