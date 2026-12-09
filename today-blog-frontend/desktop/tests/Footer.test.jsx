import React from 'react';
import { cleanup, render, screen } from '@testing-library/react';
import { Provider } from 'react-redux';
import { createStore } from 'redux';
import Footer from '../src/components/Footer';

afterEach(cleanup);

function renderFooter(settings) {
  const store = createStore((state = { settings }) => state);
  return render(<Provider store={store}><Footer/></Provider>);
}

test('uses the configured police filing label and number in the official link', () => {
  renderFooter({ 'site.policeFiling': ' 沪公网安备31010102000001号 ' });

  const link = screen.getByRole('link', { name: '沪公网安备31010102000001号' });
  expect(link).toHaveAttribute('href', 'https://beian.mps.gov.cn/#/query/webSearch?code=31010102000001');
});

test.each([undefined, '', '  '])('hides the police filing link when the option is blank (%s)', value => {
  renderFooter({ 'site.policeFiling': value, 'site.icp': 'ICP备案' });

  expect(screen.getAllByRole('link')).toEqual([screen.getByRole('link', { name: 'ICP备案' })]);
});

test.each([undefined, '', '  '])('hides the ICP filing row when the option is blank (%s)', value => {
  const { container } = renderFooter({ 'site.icp': value, 'site.policeFiling': '沪公网安备31010102000001号' });

  expect(screen.getAllByRole('link')).toEqual([screen.getByRole('link', { name: '沪公网安备31010102000001号' })]);
  expect(container.querySelectorAll('.footer-p')).toHaveLength(3);
});
